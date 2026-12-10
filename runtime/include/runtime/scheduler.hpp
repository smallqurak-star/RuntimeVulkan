#pragma once
#include "runtime/world.hpp"
#include <algorithm>
#include <cstdint>
#include <memory>
#include <vector>
namespace runtime {
struct FrameContext { float deltaSeconds{}; float fixedDeltaSeconds{}; std::uint64_t frame{}; };
enum class SystemPhase : unsigned char { Fixed, Frame };
class ISystem { public: virtual ~ISystem()=default; virtual void update(World&,const FrameContext&)=0; };
struct SchedulerStats { std::uint32_t fixedStepsLastFrame{}; std::uint64_t droppedFrames{}; float interpolationAlpha{}; };
class Scheduler {
 struct Entry { SystemPhase phase{};int order{};std::uint64_t sequence{};std::unique_ptr<ISystem> system; };
 std::vector<Entry> systems_;float accumulator_{};std::uint64_t frame_{};std::uint64_t sequence_{};SchedulerStats stats_{};
public:
 float fixedStep{1.0f/60.0f};float maxFrameDelta{0.25f};std::uint32_t maxSubSteps{8};
 template<class T,class... A>T& add(SystemPhase phase,int order,A&&... a){auto p=std::make_unique<T>(std::forward<A>(a)...);T&r=*p;systems_.push_back({phase,order,sequence_++,std::move(p)});std::stable_sort(systems_.begin(),systems_.end(),[](auto&x,auto&y){if(x.phase!=y.phase)return x.phase<y.phase;if(x.order!=y.order)return x.order<y.order;return x.sequence<y.sequence;});return r;}
 void advance(World&,float realDeltaSeconds);const SchedulerStats& stats()const noexcept{return stats_;}
};
}
