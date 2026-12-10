#pragma once
#include "runtime/assets.hpp"
#include "runtime/diagnostics.hpp"
#include "runtime/input.hpp"
#include "runtime/scene.hpp"
#include "runtime/systems.hpp"
#include "runtime/render.hpp"
#include <functional>
#include <string>
namespace runtime {
class Runtime {
    std::filesystem::path assetRoot_; World world_;AssetStore assets_;Scheduler scheduler_;DiagnosticLog log_;PhysicsSystem* physics_{};AnimationSystem* animation_{};bool running_{true};bool grid_{true};bool collisionDisplay_{true};Entity selected_{};
public:
    explicit Runtime(std::filesystem::path assetRoot);
    SceneLoadResult resetScene();
    void tick(float dt);
    void step(float dt=1.0f/60.0f);
    void toggleRunning() noexcept{running_=!running_;}
    void setRunning(bool running)noexcept{running_=running;}
    bool running()const noexcept{return running_;}
    void toggleGrid()noexcept{grid_=!grid_;} bool gridVisible()const noexcept{return grid_;}
    void toggleCollisions()noexcept{collisionDisplay_=!collisionDisplay_;}bool collisionsVisible()const noexcept{return collisionDisplay_;}
    bool physicsEnabled()const noexcept{return physics_&&physics_->enabled();}
    void togglePhysics()noexcept{if(physics_)physics_->setEnabled(!physics_->enabled());}
    World& world() noexcept{return world_;}const World& world()const noexcept{return world_;}
    AssetStore& assets()noexcept{return assets_;}const AssetStore& assets()const noexcept{return assets_;}
    Scheduler& scheduler()noexcept{return scheduler_;}const Scheduler& scheduler()const noexcept{return scheduler_;}
    DiagnosticLog& log()noexcept{return log_;}const DiagnosticLog& log()const noexcept{return log_;}
    PhysicsSystem& physics()noexcept{return *physics_;}
    Entity selected()const noexcept{return selected_;}
    void select(Entity e)noexcept{selected_=world_.isAlive(e)?e:Entity{};}
};
} // namespace runtime
