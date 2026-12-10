#include "runtime/systems.hpp"
#include <algorithm>
#include <cmath>
namespace runtime {
namespace { Vec3 sample(const std::vector<VectorKey>&keys,float t,Vec3 fallback){if(keys.empty())return fallback;if(t<=keys.front().timeSeconds)return keys.front().value;if(t>=keys.back().timeSeconds)return keys.back().value;for(std::size_t i=1;i<keys.size();++i)if(t<=keys[i].timeSeconds){const auto&a=keys[i-1];const auto&b=keys[i];const float span=b.timeSeconds-a.timeSeconds;const float u=span>0?(t-a.timeSeconds)/span:0;return a.value*(1-u)+b.value*u;}return keys.back().value;} }
void AnimationSystem::update(World&w,const FrameContext&c){for(Entity e:w.with<Animator>()){auto*a=w.tryGet<Animator>(e);auto*t=w.tryGet<Transform3D>(e);if(!a||!t||!a->playing)continue;auto&clip=a->clip;if(clip.durationSeconds<=0)continue;a->timeSeconds+=std::max(0.0f,c.deltaSeconds);if(clip.looping)a->timeSeconds=std::fmod(a->timeSeconds,clip.durationSeconds);else if(a->timeSeconds>=clip.durationSeconds){a->timeSeconds=clip.durationSeconds;a->playing=false;}t->position=sample(clip.position,a->timeSeconds,t->position);t->rotationRadians=sample(clip.rotationRadians,a->timeSeconds,t->rotationRadians);t->scale=sample(clip.scale,a->timeSeconds,t->scale);}}
}
