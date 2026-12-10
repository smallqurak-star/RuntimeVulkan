#pragma once
#include "runtime/scheduler.hpp"
namespace runtime {
class AnimationSystem final:public ISystem { public: void update(World&,const FrameContext&) override; };
class PhysicsSystem final:public ISystem {
    float gravityY{980.0f}; bool enabled_{true}; bool collisionsEnabled_{true};
public:
    std::uint64_t collisionCount{};
    explicit PhysicsSystem(float gravity=980.0f):gravityY(gravity){}
    void update(World&,const FrameContext&) override;
    void setEnabled(bool e) noexcept {enabled_=e;}
    bool enabled() const noexcept {return enabled_;}
    void setCollisionsEnabled(bool e) noexcept {collisionsEnabled_=e;}
    bool collisionsEnabled() const noexcept {return collisionsEnabled_;}
};
} // namespace runtime
