#pragma once
#include "runtime/scheduler.hpp"
namespace runtime {
class AnimationSystem final:public ISystem { public:void update(World&,const FrameContext&)override; };
class PhysicsSystem final:public ISystem {
 Vec3 gravity_;bool enabled_{true};bool collisionsEnabled_{true};
public:
 std::uint64_t collisionCount{};explicit PhysicsSystem(Vec3 gravity={0,-9.81f,0}):gravity_(gravity){}
 void update(World&,const FrameContext&)override;void setEnabled(bool x)noexcept{enabled_=x;}bool enabled()const noexcept{return enabled_;}void setCollisionsEnabled(bool x)noexcept{collisionsEnabled_=x;}bool collisionsEnabled()const noexcept{return collisionsEnabled_;}
};
}
