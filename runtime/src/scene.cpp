#include "runtime/scene.hpp"

#include <atomic>
#include <cerrno>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <iomanip>
#include <limits>
#include <locale>
#include <sstream>
#include <string_view>
#include <system_error>
#include <thread>

namespace runtime {
namespace {

constexpr std::uint32_t maxComponentsPerObject = 64;
constexpr std::uint32_t maxAnimationKeysPerTrack = 65536;
constexpr float pi = 3.14159265358979323846f;

bool finite(float value) noexcept { return std::isfinite(value); }

bool finite(Vec3 value) noexcept {
    return finite(value.x) && finite(value.y) && finite(value.z);
}

bool valid(const Transform3D& value) noexcept {
    return finite(value.position) && finite(value.rotationRadians) && finite(value.scale);
}

bool valid(const Camera& value) noexcept {
    return finite(value.verticalFovRadians) && value.verticalFovRadians > 0.0f &&
           value.verticalFovRadians < pi && finite(value.aspectRatio) && value.aspectRatio > 0.0f &&
           finite(value.nearPlane) && value.nearPlane > 0.0f && finite(value.farPlane) &&
           value.farPlane > value.nearPlane;
}

bool valid(const BoxCollider3D& value) noexcept {
    return finite(value.size) && value.size.x >= 0.0f && value.size.y >= 0.0f && value.size.z >= 0.0f;
}

bool valid(const SphereCollider3D& value) noexcept {
    return finite(value.radius) && value.radius >= 0.0f;
}

bool valid(const Rigidbody3D& value) noexcept {
    return finite(value.velocity) && finite(value.mass) && value.mass > 0.0f;
}

bool validTrack(const std::vector<VectorKey>& keys, float duration) noexcept {
    if (keys.size() > maxAnimationKeysPerTrack) return false;
    float previousTime = -1.0f;
    for (const VectorKey& key : keys) {
        if (!finite(key.timeSeconds) || key.timeSeconds < 0.0f || key.timeSeconds > duration ||
            key.timeSeconds <= previousTime || !finite(key.value)) {
            return false;
        }
        previousTime = key.timeSeconds;
    }
    return true;
}

bool valid(const Animator& value) noexcept {
    const float duration = value.clip.durationSeconds;
    return finite(duration) && duration > 0.0f && finite(value.timeSeconds) && value.timeSeconds >= 0.0f &&
           validTrack(value.clip.position, duration) && validTrack(value.clip.rotationRadians, duration) &&
           validTrack(value.clip.scale, duration);
}

bool validObjectName(const std::string& value) noexcept {
    return value.find('\n') == std::string::npos && value.find('\r') == std::string::npos;
}

bool validPersistentId(const std::string& value) noexcept {
    if (value.size() != 36) return false;
    for (std::size_t index = 0; index < value.size(); ++index) {
        if (index == 8 || index == 13 || index == 18 || index == 23) {
            if (value[index] != '-') return false;
        } else {
            const char c = value[index];
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
    }
    return true;
}

bool readBoolean(std::istream& input, bool& value) {
    unsigned raw{};
    if (!(input >> raw) || raw > 1) return false;
    value = raw != 0;
    return true;
}

bool hasOnlyWhitespace(std::istream& input) {
    input >> std::ws;
    return input.eof();
}

bool readVec3(std::istream& input, Vec3& value) {
    return static_cast<bool>(input >> value.x >> value.y >> value.z) && finite(value);
}

bool readTrack(std::istream& input, std::vector<VectorKey>& keys, float duration) {
    std::uint32_t count{};
    if (!(input >> count) || count > maxAnimationKeysPerTrack) return false;

    keys.clear();
    keys.reserve(count);
    for (std::uint32_t i = 0; i < count; ++i) {
        VectorKey key;
        if (!(input >> key.timeSeconds) || !readVec3(input, key.value) || !finite(key.timeSeconds) ||
            key.timeSeconds < 0.0f || key.timeSeconds > duration ||
            (!keys.empty() && key.timeSeconds <= keys.back().timeSeconds)) {
            return false;
        }
        keys.push_back(key);
    }
    return true;
}

std::string objectContext(const std::string& name, std::string_view detail) {
    std::ostringstream formattedName;
    formattedName.imbue(std::locale::classic());
    formattedName << std::quoted(name);
    return "object " + formattedName.str() + ": " + std::string(detail);
}

SceneResult loadVersion1(std::istream& input, World& destination) {
    World candidate;
    std::string tag;
    std::size_t count = 0;
    while (input >> tag) {
        if (tag != "OBJECT") return {false, "unexpected scene record", 0};

        std::string name;
        unsigned hasTransform{};
        if (!(input >> std::quoted(name) >> hasTransform) || hasTransform > 1) {
            return {false, "invalid object record", 0};
        }

        const Entity entity = candidate.create(std::move(name));
        if (hasTransform != 0) {
            Transform3D transform;
            if (!(input >> transform.position.x >> transform.position.y >> transform.position.z >>
                  transform.rotationRadians.x >> transform.rotationRadians.y >> transform.rotationRadians.z >>
                  transform.scale.x >> transform.scale.y >> transform.scale.z) || !valid(transform)) {
                return {false, "invalid transform", 0};
            }
            candidate.emplace<Transform3D>(entity, transform);
        }

        unsigned hasMesh{};
        if (!(input >> hasMesh) || hasMesh > 1) return {false, "invalid mesh record", 0};
        if (hasMesh != 0) {
            unsigned primitive{};
            bool visible{};
            if (!(input >> primitive) || !readBoolean(input, visible) ||
                primitive > static_cast<unsigned>(MeshPrimitive::Custom)) {
                return {false, "invalid mesh renderer", 0};
            }
            candidate.emplace<MeshRenderer>(entity,
                MeshRenderer{static_cast<MeshPrimitive>(primitive), {}, visible});
        }
        ++count;
    }

    if (!input.eof()) return {false, "scene read error", 0};
    destination = std::move(candidate);
    return {true, {}, count};
}

bool readComponent(std::istream& record, const std::string& tag, const std::string& name,
                   World& world, Entity entity, std::string& error) {
    if (tag == "TRANSFORM") {
        Transform3D value;
        if (world.tryGet<Transform3D>(entity) || !readVec3(record, value.position) ||
            !readVec3(record, value.rotationRadians) || !readVec3(record, value.scale) || !hasOnlyWhitespace(record)) {
            error = objectContext(name, "invalid or duplicate transform component");
            return false;
        }
        world.emplace<Transform3D>(entity, value);
        return true;
    }

    if (tag == "CAMERA") {
        Camera value;
        if (world.tryGet<Camera>(entity) ||
            !(record >> value.verticalFovRadians >> value.aspectRatio >> value.nearPlane >> value.farPlane) ||
            !valid(value) || !hasOnlyWhitespace(record)) {
            error = objectContext(name, "invalid or duplicate camera component");
            return false;
        }
        world.emplace<Camera>(entity, value);
        return true;
    }

    if (tag == "MESH") {
        unsigned primitive{};
        bool visible{};
        if (world.tryGet<MeshRenderer>(entity) || !(record >> primitive) || !readBoolean(record, visible) ||
            primitive > static_cast<unsigned>(MeshPrimitive::Custom) || !hasOnlyWhitespace(record)) {
            error = objectContext(name, "invalid or duplicate mesh renderer component");
            return false;
        }
        world.emplace<MeshRenderer>(entity,
            MeshRenderer{static_cast<MeshPrimitive>(primitive), {}, visible});
        return true;
    }

    if (tag == "BOX_COLLIDER") {
        BoxCollider3D value;
        if (world.tryGet<BoxCollider3D>(entity) || !readVec3(record, value.size) ||
            !readBoolean(record, value.enabled) || !readBoolean(record, value.trigger) ||
            !valid(value) || !hasOnlyWhitespace(record)) {
            error = objectContext(name, "invalid or duplicate box collider component");
            return false;
        }
        world.emplace<BoxCollider3D>(entity, value);
        return true;
    }

    if (tag == "SPHERE_COLLIDER") {
        SphereCollider3D value;
        if (world.tryGet<SphereCollider3D>(entity) || !(record >> value.radius) ||
            !readBoolean(record, value.enabled) || !readBoolean(record, value.trigger) ||
            !valid(value) || !hasOnlyWhitespace(record)) {
            error = objectContext(name, "invalid or duplicate sphere collider component");
            return false;
        }
        world.emplace<SphereCollider3D>(entity, value);
        return true;
    }

    if (tag == "RIGIDBODY") {
        Rigidbody3D value;
        if (world.tryGet<Rigidbody3D>(entity) || !readVec3(record, value.velocity) || !(record >> value.mass) ||
            !readBoolean(record, value.isStatic) || !valid(value) || !hasOnlyWhitespace(record)) {
            error = objectContext(name, "invalid or duplicate rigidbody component");
            return false;
        }
        world.emplace<Rigidbody3D>(entity, value);
        return true;
    }

    if (tag == "ANIMATOR") {
        Animator value;
        if (world.tryGet<Animator>(entity) || !(record >> value.timeSeconds >> value.clip.durationSeconds) ||
            !readBoolean(record, value.playing) || !readBoolean(record, value.clip.looping) ||
            !readTrack(record, value.clip.position, value.clip.durationSeconds) ||
            !readTrack(record, value.clip.rotationRadians, value.clip.durationSeconds) ||
            !readTrack(record, value.clip.scale, value.clip.durationSeconds) || !valid(value) ||
            !hasOnlyWhitespace(record)) {
            error = objectContext(name, "invalid or duplicate animator component");
            return false;
        }
        world.emplace<Animator>(entity, std::move(value));
        return true;
    }

    if (tag == "AUDIO") {
        AudioEmitter value;
        if (world.tryGet<AudioEmitter>(entity) || !(record >> value.gain) || !finite(value.gain) || value.gain < 0.0f ||
            !readBoolean(record, value.playOnCreate) || !hasOnlyWhitespace(record)) {
            error = objectContext(name, "invalid or duplicate audio emitter component");
            return false;
        }
        world.emplace<AudioEmitter>(entity, value);
        return true;
    }

    error = objectContext(name, "unknown component " + tag);
    return false;
}

SceneResult loadVersionRecords(std::istream& input, World& destination, bool hasPersistentIds) {
    World candidate;
    std::string line;
    std::size_t lineNumber = 1;
    std::size_t objectCount = 0;

    while (std::getline(input, line)) {
        ++lineNumber;
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (line.find_first_not_of(" \t") == std::string::npos) continue;

        std::istringstream objectRecord(line);
        objectRecord.imbue(std::locale::classic());
        std::string tag;
        std::string name;
        std::string persistentId;
        std::uint32_t componentCount{};
        const bool parsedHeader = (objectRecord >> tag) && tag == "OBJECT" &&
            (objectRecord >> std::quoted(name)) &&
            (!hasPersistentIds || (objectRecord >> std::quoted(persistentId))) &&
            static_cast<bool>(objectRecord >> componentCount);
        if (!parsedHeader || componentCount > maxComponentsPerObject || !hasOnlyWhitespace(objectRecord)) {
            return {false, "invalid object record at line " + std::to_string(lineNumber), 0};
        }
        if (hasPersistentIds && !validPersistentId(persistentId)) {
            return {false, objectContext(name, "invalid persistent ID at line " + std::to_string(lineNumber)), 0};
        }
        const Entity entity = candidate.create(name);
        if (hasPersistentIds && !candidate.setPersistentId(entity, persistentId)) {
            return {false, objectContext(name, "duplicate persistent ID at line " + std::to_string(lineNumber)), 0};
        }
        for (std::uint32_t index = 0; index < componentCount; ++index) {
            if (!std::getline(input, line)) {
                return {false, objectContext(name, "missing component record"), 0};
            }
            ++lineNumber;
            if (!line.empty() && line.back() == '\r') line.pop_back();

            std::istringstream componentRecord(line);
            componentRecord.imbue(std::locale::classic());
            if (!(componentRecord >> tag)) {
                return {false, objectContext(name, "empty component record at line " + std::to_string(lineNumber)), 0};
            }
            std::string error;
            if (!readComponent(componentRecord, tag, name, candidate, entity, error)) {
                return {false, std::move(error) + " at line " + std::to_string(lineNumber), 0};
            }
        }
        ++objectCount;
    }

    if (!input.eof()) return {false, "scene read error", 0};
    destination = std::move(candidate);
    return {true, {}, objectCount};
}

void writeTrack(std::ostream& output, const std::vector<VectorKey>& keys) {
    output << ' ' << keys.size();
    for (const VectorKey& key : keys) {
        output << ' ' << key.timeSeconds << ' ' << key.value.x << ' ' << key.value.y << ' ' << key.value.z;
    }
}

std::uint32_t knownComponentCount(const World& world, Entity entity) {
    return static_cast<std::uint32_t>(world.tryGet<Transform3D>(entity) != nullptr) +
           static_cast<std::uint32_t>(world.tryGet<Camera>(entity) != nullptr) +
           static_cast<std::uint32_t>(world.tryGet<MeshRenderer>(entity) != nullptr) +
           static_cast<std::uint32_t>(world.tryGet<BoxCollider3D>(entity) != nullptr) +
           static_cast<std::uint32_t>(world.tryGet<SphereCollider3D>(entity) != nullptr) +
           static_cast<std::uint32_t>(world.tryGet<Rigidbody3D>(entity) != nullptr) +
           static_cast<std::uint32_t>(world.tryGet<Animator>(entity) != nullptr) +
           static_cast<std::uint32_t>(world.tryGet<AudioEmitter>(entity) != nullptr);
}

bool writeWorld(std::ostream& output, const World& world, std::string& error) {
    output << "RUNTIME_SCENE " << SceneSerializer::schemaVersion << '\n' << std::setprecision(std::numeric_limits<float>::max_digits10);
    for (Entity entity : world.entities()) {
        const std::string* name = world.name(entity);
        const std::string emptyName;
        const std::string& objectName = name ? *name : emptyName;
        const std::string* persistentId = world.persistentId(entity);
        if (!validObjectName(objectName)) {
            error = objectContext(objectName, "object names cannot contain line breaks in scene format v3");
            return false;
        }
        if (!persistentId || !validPersistentId(*persistentId)) {
            error = objectContext(objectName, "has an invalid persistent ID");
            return false;
        }
        if (world.componentCount(entity) != knownComponentCount(world, entity)) {
            error = objectContext(objectName, "contains a component not supported by scene serialization");
            return false;
        }
        output << "OBJECT " << std::quoted(objectName) << ' ' << std::quoted(*persistentId) << ' '
               << knownComponentCount(world, entity) << '\n';

        if (const auto* value = world.tryGet<Transform3D>(entity)) {
            if (!valid(*value)) { error = objectContext(objectName, "transform contains invalid values"); return false; }
            output << "TRANSFORM " << value->position.x << ' ' << value->position.y << ' ' << value->position.z
                   << ' ' << value->rotationRadians.x << ' ' << value->rotationRadians.y << ' ' << value->rotationRadians.z
                   << ' ' << value->scale.x << ' ' << value->scale.y << ' ' << value->scale.z << '\n';
        }
        if (const auto* value = world.tryGet<Camera>(entity)) {
            if (!valid(*value)) { error = objectContext(objectName, "camera contains invalid values"); return false; }
            output << "CAMERA " << value->verticalFovRadians << ' ' << value->aspectRatio << ' '
                   << value->nearPlane << ' ' << value->farPlane << '\n';
        }
        if (const auto* value = world.tryGet<MeshRenderer>(entity)) {
            if (static_cast<unsigned>(value->primitive) > static_cast<unsigned>(MeshPrimitive::Custom)) {
                error = objectContext(objectName, "mesh renderer has an invalid primitive");
                return false;
            }
            if (value->mesh) {
                error = objectContext(objectName, "mesh uses a runtime asset handle without a persistent asset identity");
                return false;
            }
            output << "MESH " << static_cast<unsigned>(value->primitive) << ' ' << value->visible << '\n';
        }
        if (const auto* value = world.tryGet<BoxCollider3D>(entity)) {
            if (!valid(*value)) { error = objectContext(objectName, "box collider contains invalid values"); return false; }
            output << "BOX_COLLIDER " << value->size.x << ' ' << value->size.y << ' ' << value->size.z
                   << ' ' << value->enabled << ' ' << value->trigger << '\n';
        }
        if (const auto* value = world.tryGet<SphereCollider3D>(entity)) {
            if (!valid(*value)) { error = objectContext(objectName, "sphere collider contains invalid values"); return false; }
            output << "SPHERE_COLLIDER " << value->radius << ' ' << value->enabled << ' ' << value->trigger << '\n';
        }
        if (const auto* value = world.tryGet<Rigidbody3D>(entity)) {
            if (!valid(*value)) { error = objectContext(objectName, "rigidbody contains invalid values"); return false; }
            output << "RIGIDBODY " << value->velocity.x << ' ' << value->velocity.y << ' ' << value->velocity.z
                   << ' ' << value->mass << ' ' << value->isStatic << '\n';
        }
        if (const auto* value = world.tryGet<Animator>(entity)) {
            if (!valid(*value)) { error = objectContext(objectName, "animator contains invalid values or key tracks"); return false; }
            output << "ANIMATOR " << value->timeSeconds << ' ' << value->clip.durationSeconds << ' '
                   << value->playing << ' ' << value->clip.looping;
            writeTrack(output, value->clip.position);
            writeTrack(output, value->clip.rotationRadians);
            writeTrack(output, value->clip.scale);
            output << '\n';
        }
        if (const auto* value = world.tryGet<AudioEmitter>(entity)) {
            if (!finite(value->gain) || value->gain < 0.0f) {
                error = objectContext(objectName, "audio emitter has an invalid gain");
                return false;
            }
            if (value->sound) {
                error = objectContext(objectName, "audio emitter uses a runtime asset handle without a persistent asset identity");
                return false;
            }
            output << "AUDIO " << value->gain << ' ' << value->playOnCreate << '\n';
        }

        if (!output) {
            error = objectContext(objectName, "failed while serializing");
            return false;
        }
    }
    return true;
}

std::FILE* openExclusiveTemporaryFile(const std::filesystem::path& path, std::filesystem::path& temporary) {
    static std::atomic<std::uint64_t> sequence{};
    const auto timestamp = std::chrono::steady_clock::now().time_since_epoch().count();
    for (unsigned attempt = 0; attempt < 128; ++attempt) {
        std::filesystem::path candidate = path;
        candidate += ".tmp." + std::to_string(timestamp) + "." + std::to_string(sequence.fetch_add(1));
#ifdef _WIN32
        std::FILE* file = nullptr;
        const int openError = _wfopen_s(&file, candidate.c_str(), L"wbx");
        if (openError != 0) errno = openError;
#else
        std::FILE* file = std::fopen(candidate.c_str(), "wbx");
#endif
        if (file) {
            temporary = std::move(candidate);
            return file;
        }
        if (errno != EEXIST) return nullptr;
    }
    errno = EEXIST;
    return nullptr;
}

} // namespace

SceneResult SceneSerializer::save(const World& world, const std::filesystem::path& path) const {
    std::ostringstream serialized;
    serialized.imbue(std::locale::classic());
    std::string error;
    if (!writeWorld(serialized, world, error)) return {false, std::move(error), 0};
    const std::string contents = serialized.str();

    std::filesystem::path temporary;
    std::FILE* file = openExclusiveTemporaryFile(path, temporary);
    if (!file) return {false, "cannot create temporary scene file: " + std::error_code(errno, std::generic_category()).message(), 0};

    const bool wrote = std::fwrite(contents.data(), 1, contents.size(), file) == contents.size();
    const bool flushed = std::fflush(file) == 0;
    const bool closed = std::fclose(file) == 0;
    if (!wrote || !flushed || !closed) {
        std::error_code ignored;
        std::filesystem::remove(temporary, ignored);
        return {false, "failed while writing temporary scene file", 0};
    }

    std::error_code ec;
    for (unsigned attempt = 0; attempt < 20; ++attempt) {
        ec.clear();
        std::filesystem::rename(temporary, path, ec);
        if (!ec) break;
        if (ec != std::errc::permission_denied && ec != std::errc::device_or_resource_busy &&
            ec != std::errc::file_exists) {
            break;
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(1));
    }
    if (ec) {
        std::error_code ignored;
        std::filesystem::remove(temporary, ignored);
        return {false, "cannot replace scene file: " + ec.message(), 0};
    }
    return {true, {}, world.aliveCount()};
}

SceneResult SceneSerializer::load(World& world, const std::filesystem::path& path) const {
    std::ifstream input(path, std::ios::binary);
    if (!input) return {false, "cannot open scene", 0};
    input.imbue(std::locale::classic());

    std::string magic;
    unsigned version{};
    if (!(input >> magic >> version) || magic != "RUNTIME_SCENE") return {false, "invalid scene header", 0};
    std::string headerRemainder;
    std::getline(input, headerRemainder);
    if (headerRemainder.find_first_not_of(" \t\r") != std::string::npos) {
        return {false, "invalid scene header", 0};
    }

    if (version == 1) return loadVersion1(input, world);
    if (version == 2) return loadVersionRecords(input, world, false);
    if (version == schemaVersion) return loadVersionRecords(input, world, true);
    return {false, "unsupported scene format version " + std::to_string(version), 0};
}

} // namespace runtime
