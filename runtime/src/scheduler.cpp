#include "runtime/scheduler.hpp"
#include <cmath>
namespace runtime {
void Scheduler::advance(World&w,float delta){stats_.fixedStepsLastFrame=0;bool dropped=false;if(!std::isfinite(delta)||delta<0)delta=0;const float frameDelta=std::min(delta,std::max(0.0f,maxFrameDelta));if(delta>maxFrameDelta)dropped=true;const float step=std::max(0.000001f,fixedStep);accumulator_+=frameDelta;while(accumulator_+1e-7f>=step&&stats_.fixedStepsLastFrame<maxSubSteps){++frame_;FrameContext c{step,step,frame_};for(auto&e:systems_)if(e.phase==SystemPhase::Fixed)e.system->update(w,c);accumulator_-=step;++stats_.fixedStepsLastFrame;}if(accumulator_>=step){accumulator_=std::fmod(accumulator_,step);dropped=true;}if(dropped)++stats_.droppedFrames;stats_.interpolationAlpha=accumulator_/step;++frame_;FrameContext c{frameDelta,step,frame_};for(auto&e:systems_)if(e.phase==SystemPhase::Frame)e.system->update(w,c);}
}
