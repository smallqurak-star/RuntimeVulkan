#include "runtime/assets.hpp"
#include "runtime/audio.hpp"
#include "runtime/diagnostics.hpp"
#include "runtime/input.hpp"
#include "runtime/render.hpp"
#include "runtime/scene.hpp"
#include "runtime/script_host.hpp"
#include "runtime/script_runtime_package.h"
#include "runtime/scripting.hpp"
#include "runtime/systems.hpp"
#include <array>
#include <cmath>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <locale>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

using namespace runtime;
namespace {
int checks = 0;
#define CHECK(...) do { ++checks; if (!(__VA_ARGS__)) throw std::runtime_error(std::string("CHECK failed: ") + #__VA_ARGS__ + " at line " + std::to_string(__LINE__)); } while (false)
bool near(float a, float b, float eps = 1e-4f) { return std::abs(a - b) <= eps; }

struct Probe final : ISystem {
    std::vector<int>& order; int id;
    Probe(std::vector<int>& o, int i) : order(o), id(i) {}
    void update(World&, const FrameContext& c) override { CHECK(c.deltaSeconds >= 0.0f); order.push_back(id); }
};

struct UnserializedComponent { int value{}; };

struct CommaDecimalPoint final : std::numpunct<char> {
    char do_decimal_point() const override { return ','; }
};

class ScopedGlobalLocale final {
public:
    explicit ScopedGlobalLocale(std::locale replacement) : previous_(std::locale()) {
        std::locale::global(std::move(replacement));
    }
    ~ScopedGlobalLocale() { std::locale::global(previous_); }

private:
    std::locale previous_;
};

void mathAndCamera() {
    const Vec3 a{1, 2, 3}, b{3, 2, 1};
    CHECK(a + b == Vec3{4, 4, 4});
    CHECK(near(dot(a, b), 10));
    CHECK(near(length(Vec3{3, 4, 0}), 5));
    CHECK(normalized(Vec3{}) == Vec3{});
    Transform3D t; t.position = {2, 3, 4}; t.rotationRadians = {0, 0, 0}; t.scale = {2, 2, 2};
    const Vec4 p = t.matrix() * Vec4{1, 1, 1, 1};
    CHECK(p == Vec4{4, 5, 6, 1});
    Camera camera; camera.verticalFovRadians = 1.57079632679f; camera.aspectRatio = 2; camera.nearPlane = 1; camera.farPlane = 11;
    const Mat4 projection = camera.projectionMatrix();
    const Vec4 nearClip = projection * Vec4{0, 0, -1, 1};
    const Vec4 farClip = projection * Vec4{0, 0, -11, 1};
    CHECK(near(nearClip.z / nearClip.w, 0));
    CHECK(near(farClip.z / farClip.w, 1));
    CHECK(near(projection.at(1, 1) / projection.at(0, 0), 2));
    Transform3D turned; turned.rotationRadians.z = 1.57079632679f;
    const Vec4 rotated = turned.matrix() * Vec4{1, 0, 0, 1};
    CHECK(near(rotated.x, 0)); CHECK(near(rotated.y, 1));
    Transform3D cameraTransform; cameraTransform.position = {3, 4, 5};
    const Vec4 cameraOrigin = camera.viewMatrix(cameraTransform) * Vec4{3, 4, 5, 1};
    CHECK(near(cameraOrigin.x, 0) && near(cameraOrigin.y, 0) && near(cameraOrigin.z, 0));
}

void entityLifecycle() {
    World world; const Entity old = world.create("old");
    world.emplace<Transform3D>(old); CHECK(world.tryGet<Transform3D>(old) != nullptr);
    CHECK(world.destroy(old)); CHECK(world.tryGet<Transform3D>(old) == nullptr);
    const Entity replacement = world.create("replacement");
    CHECK(replacement.index == old.index); CHECK(replacement.generation != old.generation);
    CHECK(!world.destroy(old)); CHECK(world.name(old) == nullptr);
}

void scriptingHandleContract() {
    ScriptHandleTable table;
    const ScriptObjectHandle first = table.acquire();
    CHECK(first);
    CHECK(table.valid(first));
    CHECK(table.aliveCount() == 1);
    CHECK(table.release(first));
    CHECK(!table.valid(first));
    CHECK(table.aliveCount() == 0);

    const ScriptObjectHandle replacement = table.acquire();
    CHECK(replacement.index == first.index);
    CHECK(replacement.generation != first.generation);
    CHECK(!table.release(first));
    CHECK(table.valid(replacement));
    CHECK(kScriptAbiVersion == 1);

    const RuntimeScriptHandle abiHandle = toScriptAbi(replacement);
    CHECK(fromScriptAbi(abiHandle) == replacement);
    RuntimeScriptValue abiValue{};
    abiValue.type = RUNTIME_SCRIPT_VALUE_HANDLE;
    abiValue.data.handleValue = abiHandle;
    CHECK(abiValue.data.handleValue.index == replacement.index);
    CHECK(abiValue.data.handleValue.generation == replacement.generation);
    CHECK(sizeof(RuntimeScriptHandle) == sizeof(std::uint32_t) * 2);
    CHECK(sizeof(RuntimeScriptValue) == sizeof(std::uint32_t) * 4);

    ScriptValue value;
    value.type = ScriptValueType::Handle;
    value.data.handle = replacement;
    CHECK(value.data.handle == replacement);
}

void scriptHostNegotiation() {
    DiagnosticLog diagnostics;
    NullScriptHost host;
    CHECK(host.initialize({kScriptAbiVersion, ScriptRuntimeKind::None}, diagnostics));
    CHECK(host.ready());
    CHECK(diagnostics.entries().back().category == "script");
    host.shutdown();
    CHECK(!host.ready());

    CHECK(!host.initialize({kScriptAbiVersion + 1, ScriptRuntimeKind::ManagedAdapter}, diagnostics));
    CHECK(!host.ready());
    CHECK(diagnostics.errorCount() == 1);
    CHECK(!host.initialize({kScriptAbiVersion, ScriptRuntimeKind::ManagedAdapter}, diagnostics));
    CHECK(!host.ready());
    CHECK(diagnostics.errorCount() == 2);
}

void scriptRuntimePackageContract() {
    RuntimeScriptPackageDescriptor descriptor{};
    descriptor.packageAbiVersion = RUNTIME_SCRIPT_PACKAGE_ABI_VERSION;
    descriptor.scriptAbiVersion = kScriptAbiVersion;
    descriptor.available = 1;
    std::strcpy(descriptor.runtimeId, "managed-adapter");
    std::strcpy(descriptor.runtimeVersion, "0.1.0");
    std::strcpy(descriptor.compilerId, "pinned-compiler");
    std::strcpy(descriptor.compilerVersion, "0.1.0");
    std::strcpy(descriptor.artifactSha256, "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");
    std::strcpy(descriptor.licenseId, "MIT");
    std::strcpy(descriptor.artifactRelativePath, "runtime/managed-adapter.rvpackage");

    CHECK(runtimeScriptPackageValidate(&descriptor, kScriptAbiVersion) == RUNTIME_SCRIPT_PACKAGE_VALID);
    descriptor.packageAbiVersion += 1;
    CHECK(runtimeScriptPackageValidate(&descriptor, kScriptAbiVersion) == RUNTIME_SCRIPT_PACKAGE_ABI_MISMATCH);
    descriptor.packageAbiVersion = RUNTIME_SCRIPT_PACKAGE_ABI_VERSION;
    CHECK(runtimeScriptPackageValidate(&descriptor, kScriptAbiVersion + 1) == RUNTIME_SCRIPT_PACKAGE_SCRIPT_ABI_MISMATCH);
    descriptor.scriptAbiVersion = kScriptAbiVersion;
    descriptor.artifactSha256[0] = 'z';
    CHECK(runtimeScriptPackageValidate(&descriptor, kScriptAbiVersion) == RUNTIME_SCRIPT_PACKAGE_INVALID_SHA256);
    std::strcpy(descriptor.artifactSha256, "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");
    std::strcpy(descriptor.artifactRelativePath, "../outside.rvpackage");
    CHECK(runtimeScriptPackageValidate(&descriptor, kScriptAbiVersion) == RUNTIME_SCRIPT_PACKAGE_INVALID_PATH);
    std::strcpy(descriptor.artifactRelativePath, "runtime/managed-adapter.rvpackage");
    descriptor.available = 2;
    CHECK(runtimeScriptPackageValidate(&descriptor, kScriptAbiVersion) == RUNTIME_SCRIPT_PACKAGE_INVALID_AVAILABILITY);
    descriptor.available = 1;
    descriptor.licenseId[0] = '\0';
    CHECK(runtimeScriptPackageValidate(&descriptor, kScriptAbiVersion) == RUNTIME_SCRIPT_PACKAGE_MISSING_IDENTITY);
}

void schedulerContract() {
    World world; Scheduler scheduler; scheduler.fixedStep = 0.1f; scheduler.maxFrameDelta = 0.25f; scheduler.maxSubSteps = 2;
    std::vector<int> order;
    scheduler.add<Probe>(SystemPhase::Frame, 10, order, 2);
    scheduler.add<Probe>(SystemPhase::Frame, -5, order, 1);
    scheduler.add<Probe>(SystemPhase::Fixed, 0, order, 0);
    scheduler.advance(world, 0.25f);
    CHECK((order == std::vector<int>{0, 0, 1, 2}));
    CHECK(scheduler.stats().fixedStepsLastFrame == 2);
    scheduler.advance(world, 1.0f);
    CHECK(scheduler.stats().fixedStepsLastFrame == 2);
    CHECK(scheduler.stats().droppedFrames == 1);
}

void inputEdges() {
    InputState input; input.beginFrame(); input.keyEvent(Key::W, true);
    CHECK(input.down(Key::W)); CHECK(input.pressed(Key::W));
    input.beginFrame(); CHECK(input.down(Key::W)); CHECK(!input.pressed(Key::W));
    input.keyEvent(Key::W, false); CHECK(input.released(Key::W));
    input.focusLost(); CHECK(!input.down(Key::W));
}

void assets(const std::filesystem::path& root) {
    std::filesystem::create_directories(root / "assets");
    { std::ofstream f(root / "assets" / "mesh.bin", std::ios::binary); f << "mesh"; }
    AssetStore store(root); const AssetHandle old = store.load("assets/mesh.bin", AssetKind::Mesh);
    CHECK(old); CHECK(store.valid(old)); CHECK(store.retain(old)); CHECK(store.referenceCount(old) == 2);
    CHECK(store.release(old)); CHECK(store.unload(old)); CHECK(!store.valid(old));
    const AssetHandle fresh = store.load("assets/mesh.bin", AssetKind::Mesh);
    CHECK(fresh.id == old.id); CHECK(fresh.generation != old.generation);
    CHECK(!store.load("../outside.bin", AssetKind::Mesh));
    CHECK(!store.load("assets/mesh.bin", AssetKind::Texture));
}

void sceneRoundTrip(const std::filesystem::path& root) {
    std::filesystem::create_directories(root);
    const auto goldenFixture = std::filesystem::path(RUNTIME_TEST_SOURCE_DIR) / "tests/fixtures/scenes/v2-basic.scene";
    const auto stableIdFixture = std::filesystem::path(RUNTIME_TEST_SOURCE_DIR) / "tests/fixtures/scenes/v3-stable-ids.scene";
    SceneSerializer serializer;
    World stableIdWorld;
    const auto stableIdLoad = serializer.load(stableIdWorld, stableIdFixture);
    if (!stableIdLoad.success) throw std::runtime_error("shared v3 scene fixture failed to load: " + stableIdLoad.error);
    CHECK(stableIdLoad.objects == 1);
    const Entity stableIdEntity = stableIdWorld.entities().front();
    const std::string stableId = *stableIdWorld.persistentId(stableIdEntity);
    CHECK(stableId == "123e4567-e89b-42d3-a456-426614174000");
    const auto stableIdRoundTrip = root / "stable-id-v3-roundtrip.scene";
    CHECK(serializer.save(stableIdWorld, stableIdRoundTrip).success);
    World stableIdReopened;
    CHECK(serializer.load(stableIdReopened, stableIdRoundTrip).success);
    CHECK(*stableIdReopened.persistentId(stableIdReopened.entities().front()) == stableId);

    const auto duplicateIds = root / "duplicate-ids-v3.scene";
    { std::ofstream invalid(duplicateIds, std::ios::binary); invalid << "RUNTIME_SCENE 3\nOBJECT \"First\" \"123e4567-e89b-42d3-a456-426614174000\" 0\nOBJECT \"Second\" \"123e4567-e89b-42d3-a456-426614174000\" 0\n"; }
    World duplicateIdDestination;
    const Entity keptEntity = duplicateIdDestination.create("kept");
    CHECK(!serializer.load(duplicateIdDestination, duplicateIds).success);
    CHECK(duplicateIdDestination.aliveCount() == 1 && *duplicateIdDestination.name(keptEntity) == "kept");

    World v2World;
    const auto v2Result = serializer.load(v2World, goldenFixture);
    CHECK(v2Result.success && v2Result.objects == 1);
    CHECK(*v2World.name(v2World.entities().front()) == "Golden Cube");

    World goldenWorld;
    const auto goldenResult = serializer.load(goldenWorld, stableIdFixture);
    CHECK(goldenResult.success && goldenResult.objects == 1);
    CHECK(goldenWorld.aliveCount() == 1);
    const Entity goldenEntity = goldenWorld.entities().front();
    CHECK(*goldenWorld.name(goldenEntity) == "Persistent Cube");
    const auto* goldenTransform = goldenWorld.tryGet<Transform3D>(goldenEntity);
    CHECK(goldenTransform && goldenTransform->position == Vec3{1.5f, -2.0f, 3.0f});
    CHECK(goldenTransform->rotationRadians == Vec3{0.0f, 0.5f, 0.0f});
    CHECK(goldenTransform->scale == Vec3{2.0f, 1.0f, 0.5f});
    CHECK(goldenWorld.tryGet<Camera>(goldenEntity)->aspectRatio == 1.5f);
    CHECK(goldenWorld.tryGet<MeshRenderer>(goldenEntity)->primitive == MeshPrimitive::Cube);
    CHECK(goldenWorld.tryGet<BoxCollider3D>(goldenEntity)->size == Vec3{2.0f, 3.0f, 4.0f});
    const auto* goldenSphere = goldenWorld.tryGet<SphereCollider3D>(goldenEntity);
    if (!goldenSphere) throw std::runtime_error("shared v3 scene fixture is missing the sphere collider");
    if (!(goldenSphere->radius == 0.75f && !goldenSphere->enabled && goldenSphere->trigger)) {
        throw std::runtime_error("shared v3 scene fixture sphere collider mismatch: radius=" + std::to_string(goldenSphere->radius) + " enabled=" + std::to_string(goldenSphere->enabled) + " trigger=" + std::to_string(goldenSphere->trigger));
    }
    CHECK(goldenWorld.tryGet<Rigidbody3D>(goldenEntity)->mass == 2.0f);
    const auto* goldenAnimator = goldenWorld.tryGet<Animator>(goldenEntity);
    CHECK(goldenAnimator && goldenAnimator->timeSeconds == 0.25f && !goldenAnimator->playing && goldenAnimator->clip.looping);
    CHECK(goldenAnimator->clip.position.size() == 1 && goldenAnimator->clip.position.front().value == Vec3{1.0f, 2.0f, 3.0f});
    CHECK(goldenAnimator->clip.rotationRadians.front().value == Vec3{0.1f, 0.2f, 0.3f});
    const auto* goldenAudio = goldenWorld.tryGet<AudioEmitter>(goldenEntity);
    CHECK(goldenAudio && goldenAudio->gain == 0.4f && goldenAudio->playOnCreate);
    const auto goldenRoundTrip = root / "golden-v2-roundtrip.scene";
    CHECK(serializer.save(goldenWorld, goldenRoundTrip).success);
    World goldenReopened;
    CHECK(serializer.load(goldenReopened, goldenRoundTrip).success);
    CHECK(goldenReopened.aliveCount() == 1);
    CHECK(*goldenWorld.persistentId(goldenEntity) == *goldenReopened.persistentId(goldenReopened.entities().front()));

    const auto invalidId = root / "invalid-id-v3.scene";
    { std::ofstream invalid(invalidId, std::ios::binary); invalid << "RUNTIME_SCENE 3\nOBJECT \"Broken\" \"not-a-uuid\" 0\n"; }
    World invalidIdDestination;
    const Entity invalidIdKept = invalidIdDestination.create("kept after invalid ID");
    CHECK(!serializer.load(invalidIdDestination, invalidId).success);
    CHECK(invalidIdDestination.aliveCount() == 1 && *invalidIdDestination.name(invalidIdKept) == "kept after invalid ID");

    World source; const Entity entity = source.create("sculpture");
    Transform3D transform; transform.position = {1.25f, -2.0f, 3.5f}; transform.rotationRadians = {0.1f, 0.2f, 0.3f};
    transform.scale = {2, 1, 0.5f}; source.emplace<Transform3D>(entity, transform);
    source.emplace<MeshRenderer>(entity, MeshRenderer{MeshPrimitive::Sphere, {}, true});
    Camera camera; camera.verticalFovRadians = 0.9f; camera.aspectRatio = 1.5f; camera.nearPlane = 0.2f; camera.farPlane = 250.0f;
    source.emplace<Camera>(entity, camera);
    source.emplace<BoxCollider3D>(entity, BoxCollider3D{{2, 3, 4}, true, true});
    source.emplace<SphereCollider3D>(entity, SphereCollider3D{0.75f, false, false});
    source.emplace<Rigidbody3D>(entity, Rigidbody3D{{4, 5, 6}, 2.5f, false});
    AnimationClip clip; clip.durationSeconds = 2.0f; clip.looping = false;
    clip.position = {{0.0f, {1, 2, 3}}, {2.0f, {4, 5, 6}}};
    clip.rotationRadians = {{0.5f, {0.1f, 0.2f, 0.3f}}};
    clip.scale = {{0.0f, {1, 1, 1}}, {1.0f, {2, 2, 2}}};
    source.emplace<Animator>(entity, Animator{clip, 0.75f, false});
    source.emplace<AudioEmitter>(entity, AudioEmitter{{}, 0.4f, true});
    const auto file = root / "roundtrip.scene";
    CHECK(serializer.save(source, file).success);
    World restored; const auto result = serializer.load(restored, file);
    CHECK(result.success); CHECK(restored.aliveCount() == 1);
    CHECK(*restored.name(restored.entities().front()) == "sculpture");
    const auto* actual = restored.tryGet<Transform3D>(restored.entities().front());
    CHECK(actual && actual->position == transform.position && actual->rotationRadians == transform.rotationRadians && actual->scale == transform.scale);
    CHECK(restored.tryGet<MeshRenderer>(restored.entities().front()) != nullptr);
    const auto* actualMesh = restored.tryGet<MeshRenderer>(restored.entities().front());
    CHECK(actualMesh && actualMesh->primitive == MeshPrimitive::Sphere && actualMesh->visible);
    const auto* actualCamera = restored.tryGet<Camera>(restored.entities().front());
    CHECK(actualCamera && actualCamera->verticalFovRadians == camera.verticalFovRadians && actualCamera->farPlane == camera.farPlane);
    const auto* actualBox = restored.tryGet<BoxCollider3D>(restored.entities().front());
    CHECK(actualBox && actualBox->size == Vec3{2, 3, 4} && actualBox->trigger);
    const auto* actualSphere = restored.tryGet<SphereCollider3D>(restored.entities().front());
    CHECK(actualSphere && actualSphere->radius == 0.75f && !actualSphere->enabled);
    const auto* actualBody = restored.tryGet<Rigidbody3D>(restored.entities().front());
    CHECK(actualBody && actualBody->velocity == Vec3{4, 5, 6} && actualBody->mass == 2.5f);
    const auto* actualAnimator = restored.tryGet<Animator>(restored.entities().front());
    CHECK(actualAnimator && actualAnimator->timeSeconds == 0.75f && !actualAnimator->playing);
    CHECK(actualAnimator->clip.position.size() == 2 && actualAnimator->clip.position[0].timeSeconds == 0.0f);
    CHECK(actualAnimator->clip.position[1].value == Vec3{4, 5, 6});
    CHECK(actualAnimator->clip.rotationRadians.size() == 1 && actualAnimator->clip.rotationRadians[0].value == Vec3{0.1f, 0.2f, 0.3f});
    CHECK(actualAnimator->clip.scale.size() == 2 && actualAnimator->clip.scale[1].value == Vec3{2, 2, 2});
    CHECK(actualAnimator->clip.durationSeconds == 2.0f && !actualAnimator->clip.looping);
    const auto* actualAudio = restored.tryGet<AudioEmitter>(restored.entities().front());
    CHECK(actualAudio && actualAudio->gain == 0.4f && actualAudio->playOnCreate && !actualAudio->sound);
    CHECK(serializer.save(source, file).success);

    const auto localeFile = root / "locale.scene";
    {
        ScopedGlobalLocale commaLocale(std::locale(std::locale::classic(), new CommaDecimalPoint));
        CHECK(serializer.save(source, localeFile).success);
    }
    World localeRestored;
    CHECK(serializer.load(localeRestored, localeFile).success);
    const auto* localeTransform = localeRestored.tryGet<Transform3D>(localeRestored.entities().front());
    CHECK(localeTransform && localeTransform->position == transform.position);

    const auto legacy = root / "legacy-v1.scene";
    { std::ofstream old(legacy, std::ios::binary); old << R"(RUNTIME_SCENE 1
OBJECT "legacy" 1 1 2 3 0 0 0 1 1 1 0
)"; }
    World migrated; const auto legacyResult = serializer.load(migrated, legacy);
    CHECK(legacyResult.success && migrated.aliveCount() == 1);
    CHECK(*migrated.name(migrated.entities().front()) == "legacy");
    CHECK(migrated.tryGet<Transform3D>(migrated.entities().front())->position == Vec3{1, 2, 3});
    const std::string migratedId = *migrated.persistentId(migrated.entities().front());
    const auto migratedV3 = root / "legacy-v1-migrated-v3.scene";
    CHECK(serializer.save(migrated, migratedV3).success);
    World migratedAgain;
    CHECK(serializer.load(migratedAgain, migratedV3).success);
    CHECK(*migratedAgain.persistentId(migratedAgain.entities().front()) == migratedId);

    const auto preserved = file;
    const std::string originalContents = [&] { std::ifstream in(preserved, std::ios::binary); return std::string(std::istreambuf_iterator<char>(in), {}); }();
    World unsupportedAsset; const Entity unsupported = unsupportedAsset.create("custom");
    unsupportedAsset.emplace<MeshRenderer>(unsupported, MeshRenderer{MeshPrimitive::Custom, AssetHandle{2, 1, 1}, true});
    CHECK(!serializer.save(unsupportedAsset, preserved).success);
    const std::string afterRejectedSave = [&] { std::ifstream in(preserved, std::ios::binary); return std::string(std::istreambuf_iterator<char>(in), {}); }();
    CHECK(afterRejectedSave == originalContents);

    World unsupportedComponent; const Entity custom = unsupportedComponent.create("custom");
    unsupportedComponent.emplace<UnserializedComponent>(custom, UnserializedComponent{7});
    CHECK(!serializer.save(unsupportedComponent, preserved).success);
    const std::string afterUnknownComponent = [&] { std::ifstream in(preserved, std::ios::binary); return std::string(std::istreambuf_iterator<char>(in), {}); }();
    CHECK(afterUnknownComponent == originalContents);

    World invalidName; invalidName.create("line one\nline two");
    CHECK(!serializer.save(invalidName, preserved).success);
    const std::string afterInvalidName = [&] { std::ifstream in(preserved, std::ios::binary); return std::string(std::istreambuf_iterator<char>(in), {}); }();
    CHECK(afterInvalidName == originalContents);

    std::array<SceneResult, 4> concurrentSaveResults{};
    std::array<std::thread, 4> saveThreads;
    for (std::size_t i = 0; i < saveThreads.size(); ++i) {
        saveThreads[i] = std::thread([&, i] { concurrentSaveResults[i] = serializer.save(source, preserved); });
    }
    for (auto& thread : saveThreads) thread.join();
    for (const SceneResult& saveResult : concurrentSaveResults) {
        if (!saveResult.success) throw std::runtime_error("concurrent scene save failed: " + saveResult.error);
        CHECK(saveResult.success);
    }
    World concurrentRestore;
    CHECK(serializer.load(concurrentRestore, preserved).success);
    CHECK(concurrentRestore.aliveCount() == source.aliveCount());

    const auto malformed = root / "malformed-v2.scene";
    { std::ofstream invalid(malformed, std::ios::binary); invalid << "RUNTIME_SCENE 2\nOBJECT \"broken\" 1\nCAMERA nan 1 0.1 100\n"; }
    CHECK(!serializer.load(restored, malformed).success);
    CHECK(restored.aliveCount() == 1 && *restored.name(restored.entities().front()) == "sculpture");

    { std::ofstream unsupported(file, std::ios::binary | std::ios::trunc); unsupported << "RUNTIME_SCENE 99\n"; }
    CHECK(!serializer.load(restored, file).success);
    CHECK(restored.aliveCount() == 1 && *restored.name(restored.entities().front()) == "sculpture");
}

void animationPhysicsAndSnapshot() {
    World world; Entity moving = world.create("moving");
    world.emplace<Transform3D>(moving);
    AnimationClip clip; clip.durationSeconds = 1.0f;
    clip.position = {{0.0f, {0, 0, 0}}, {1.0f, {10, 0, 0}}};
    world.emplace<Animator>(moving, Animator{clip, 0, true});
    AnimationSystem animation; animation.update(world, FrameContext{0.5f, 0.5f});
    CHECK(near(world.tryGet<Transform3D>(moving)->position.x, 5));

    Entity floor = world.create("floor"); Transform3D ft; ft.position = {0, -1, 0}; world.emplace<Transform3D>(floor, ft);
    world.emplace<BoxCollider3D>(floor, BoxCollider3D{{10, 1, 10}, true, false});
    Entity box = world.create("box"); Transform3D bt; bt.position = {0, 0.19f, 0}; world.emplace<Transform3D>(box, bt);
    world.emplace<Rigidbody3D>(box, Rigidbody3D{{0, -1, 0}, 1, false});
    world.emplace<BoxCollider3D>(box, BoxCollider3D{{1, 1, 1}, true, false});
    world.emplace<MeshRenderer>(box, MeshRenderer{});
    PhysicsSystem physics({0, -9.81f, 0}); physics.update(world, FrameContext{0.1f, 0.1f});
    CHECK(world.tryGet<Transform3D>(box)->position.y >= -0.001f);
    CHECK(world.tryGet<Rigidbody3D>(box)->velocity.y >= 0);
    CHECK(physics.collisionCount > 0);

    World cornerWorld; const Entity cube = cornerWorld.create("cube");
    Transform3D cubeTransform; cornerWorld.emplace<Transform3D>(cube, cubeTransform);
    cornerWorld.emplace<BoxCollider3D>(cube, BoxCollider3D{{1, 1, 1}, true, false});
    const Entity ball = cornerWorld.create("ball"); Transform3D ballTransform; ballTransform.position = {0.9f, 0.9f, 0};
    cornerWorld.emplace<Transform3D>(ball, ballTransform); cornerWorld.emplace<Rigidbody3D>(ball, Rigidbody3D{{}, 1, false});
    cornerWorld.emplace<SphereCollider3D>(ball, SphereCollider3D{0.5f, true, false});
    PhysicsSystem noGravity({}); noGravity.update(cornerWorld, FrameContext{0.01f, 0.01f});
    CHECK(noGravity.collisionCount == 0);

    Entity cameraEntity = world.create("camera"); world.emplace<Transform3D>(cameraEntity);
    Camera camera; cameraEntity = cameraEntity;
    const RenderSnapshot snapshot = buildRenderSnapshot(world, cameraEntity, camera);
    CHECK(snapshot.camera.projection.at(2, 3) != 0.0f);
    CHECK(snapshot.objects.size() == 1);
    CHECK(snapshot.objects.front().entity == box);
}

void diagnosticsAndAudio() {
    DiagnosticLog log(2); log.write(LogLevel::Info, "core", "ready"); log.write(LogLevel::Error, "core", "failure");
    CHECK(log.errorCount() == 1); CHECK(log.entries().size() == 2);
    NullAudioDevice audio; CHECK(audio.initialize()); CHECK(audio.play({1, 1}, 0.5f)); audio.stopAll(); audio.shutdown();
}
}

int main() {
    try {
        mathAndCamera(); entityLifecycle(); scriptingHandleContract(); scriptHostNegotiation(); scriptRuntimePackageContract(); schedulerContract(); inputEdges(); diagnosticsAndAudio();
        const auto root = std::filesystem::temp_directory_path() / "runtimevulkan_core_contract";
        std::filesystem::remove_all(root); assets(root / "assets-root"); sceneRoundTrip(root / "scenes"); animationPhysicsAndSnapshot();
        std::filesystem::remove_all(root);
        std::cout << "runtime core contract: " << checks << " checks passed\n"; return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n'; return 1;
    }
}
