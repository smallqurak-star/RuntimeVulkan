#include "runtime/systems.hpp"
#include <algorithm>
#include <cmath>
#include <vector>
#include <optional>
namespace runtime {
namespace {
Vec3 extents(const World&w,Entity e){const auto*t=w.tryGet<Transform3D>(e);const Vec3 s=t?Vec3{std::abs(t->scale.x),std::abs(t->scale.y),std::abs(t->scale.z)}:Vec3{1,1,1};if(auto*b=w.tryGet<BoxCollider3D>(e))return {std::abs(b->size.x)*s.x*.5f,std::abs(b->size.y)*s.y*.5f,std::abs(b->size.z)*s.z*.5f};if(auto*c=w.tryGet<SphereCollider3D>(e)){const float r=std::abs(c->radius)*std::max({s.x,s.y,s.z});return {r,r,r};}return{};}
bool collidable(const World&w,Entity e){if(auto*b=w.tryGet<BoxCollider3D>(e))return b->enabled;if(auto*s=w.tryGet<SphereCollider3D>(e))return s->enabled;return false;}
bool trigger(const World&w,Entity e){if(auto*b=w.tryGet<BoxCollider3D>(e))return b->trigger;if(auto*s=w.tryGet<SphereCollider3D>(e))return s->trigger;return false;}
Vec3 position(const World&w,Entity e){const auto*t=w.tryGet<Transform3D>(e);return t?t->position:Vec3{};}
struct Contact { Vec3 normal{};float depth{}; };
std::optional<Contact> contact(const World&w,Entity a,Entity b){const Vec3 pa=position(w,a),pb=position(w,b),delta=pa-pb,ea=extents(w,a),eb=extents(w,b);const auto*sa=w.tryGet<SphereCollider3D>(a);const auto*sb=w.tryGet<SphereCollider3D>(b);const bool sphereA=sa!=nullptr,sphereB=sb!=nullptr;
 if(sphereA&&sphereB){const float d=length(delta),depth=ea.x+eb.x-d;if(depth<=0)return{};return Contact{d>1e-7f?delta/d:Vec3{0,1,0},depth};}
 if(sphereA||sphereB){const bool aIsSphere=sphereA;const Vec3 spherePos=aIsSphere?pa:pb,boxPos=aIsSphere?pb:pa,boxHalf=aIsSphere?eb:ea;const Vec3 q{std::clamp(spherePos.x,boxPos.x-boxHalf.x,boxPos.x+boxHalf.x),std::clamp(spherePos.y,boxPos.y-boxHalf.y,boxPos.y+boxHalf.y),std::clamp(spherePos.z,boxPos.z-boxHalf.z,boxPos.z+boxHalf.z)};Vec3 d=spherePos-q;float distance=length(d),radius=aIsSphere?ea.x:eb.x,depth=radius-distance;Vec3 n{};if(distance>1e-7f)n=d/distance;else{const Vec3 face{boxHalf.x-std::abs(spherePos.x-boxPos.x),boxHalf.y-std::abs(spherePos.y-boxPos.y),boxHalf.z-std::abs(spherePos.z-boxPos.z)};std::size_t axis=face.x<face.y?0:1;if(face.z<face[axis])axis=2;depth=radius+face[axis];n[axis]=(spherePos[axis]>=boxPos[axis])?1.0f:-1.0f;}if(depth<=0)return{};return Contact{aIsSphere?n:n*-1.0f,depth};}
 const Vec3 overlap{ea.x+eb.x-std::abs(delta.x),ea.y+eb.y-std::abs(delta.y),ea.z+eb.z-std::abs(delta.z)};if(overlap.x<=0||overlap.y<=0||overlap.z<=0)return{};std::size_t axis=overlap.y<overlap.x?1:0;if(overlap.z<overlap[axis])axis=2;Vec3 n{};n[axis]=delta[axis]>=0?1.0f:-1.0f;return Contact{n,overlap[axis]};}
}
void PhysicsSystem::update(World&w,const FrameContext&c){if(!enabled_)return;const float dt=std::max(0.0f,c.fixedDeltaSeconds>0?c.fixedDeltaSeconds:c.deltaSeconds);if(dt<=0)return;for(Entity e:w.with<Rigidbody3D>()){auto*b=w.tryGet<Rigidbody3D>(e);auto*t=w.tryGet<Transform3D>(e);if(!b||!t||b->isStatic)continue;b->velocity+=gravity_*dt;t->position+=b->velocity*dt;}
 if(!collisionsEnabled_)return;auto colliders=w.entities();for(Entity a:colliders){auto*bodyA=w.tryGet<Rigidbody3D>(a);auto*ta=w.tryGet<Transform3D>(a);if(!ta||!collidable(w,a)||!bodyA||bodyA->isStatic||trigger(w,a))continue;for(Entity b:colliders){if(a==b||!collidable(w,b)||trigger(w,b))continue;auto*tb=w.tryGet<Transform3D>(b);if(!tb)continue;auto*bodyB=w.tryGet<Rigidbody3D>(b);if(bodyB&&!bodyB->isStatic&&b.index<a.index)continue;const auto hit=contact(w,a,b);if(!hit)continue;const bool dynamicB=bodyB&&!bodyB->isStatic;const float share=dynamicB?0.5f:1.0f;ta->position+=hit->normal*(hit->depth*share);if(dynamicB)tb->position-=hit->normal*(hit->depth*0.5f);const float into=dot(bodyA->velocity,hit->normal);if(into<0)bodyA->velocity-=hit->normal*into;if(dynamicB){const float otherInto=dot(bodyB->velocity,hit->normal);if(otherInto>0)bodyB->velocity-=hit->normal*otherInto;}++collisionCount;}}
}
}
