#include "runtime/assets.hpp"
#include "runtime/audio.hpp"
#include "runtime/diagnostics.hpp"
#include "runtime/input.hpp"
#include "runtime/render.hpp"
#include "runtime/scene.hpp"
#include "runtime/systems.hpp"
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>
#include <string>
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
    World source; const Entity entity = source.create("sculpture");
    Transform3D transform; transform.position = {1.25f, -2.0f, 3.5f}; transform.rotationRadians = {0.1f, 0.2f, 0.3f};
    transform.scale = {2, 1, 0.5f}; source.emplace<Transform3D>(entity, transform);
    source.emplace<MeshRenderer>(entity, MeshRenderer{MeshPrimitive::Sphere, {}, true});
    SceneSerializer serializer; const auto file = root / "roundtrip.scene";
    CHECK(serializer.save(source, file).success);
    World restored; const auto result = serializer.load(restored, file);
    CHECK(result.success); CHECK(restored.aliveCount() == 1);
    CHECK(*restored.name(restored.entities().front()) == "sculpture");
    const auto* actual = restored.tryGet<Transform3D>(restored.entities().front());
    CHECK(actual && actual->position == transform.position && actual->rotationRadians == transform.rotationRadians && actual->scale == transform.scale);
    CHECK(restored.tryGet<MeshRenderer>(restored.entities().front()) != nullptr);
    { std::ofstream malformed(file, std::ios::binary | std::ios::trunc); malformed << "RUNTIME_SCENE 99\n"; }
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
        mathAndCamera(); entityLifecycle(); schedulerContract(); inputEdges(); diagnosticsAndAudio();
        const auto root = std::filesystem::temp_directory_path() / "runtimevulkan_core_contract";
        std::filesystem::remove_all(root); assets(root / "assets-root"); sceneRoundTrip(root / "scenes"); animationPhysicsAndSnapshot();
        std::filesystem::remove_all(root);
        std::cout << "runtime core contract: " << checks << " checks passed\n"; return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n'; return 1;
    }
}
