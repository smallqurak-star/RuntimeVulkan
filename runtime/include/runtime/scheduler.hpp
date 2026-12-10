#pragma once
#include "runtime/world.hpp"
#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>
namespace runtime {
enum class SystemPhase : std::uint8_t { Fixed, Frame, LateFrame };
struct FrameContext { float deltaSeconds{}; float fixedDeltaSeconds{1.0f/60.0f}; float interpolationAlpha{}; std::uint64_t frameIndex{}; std::uint32_t fixedStepIndex{}; };
class ISystem { public: virtual ~ISystem()=default; virtual void update(World&,const FrameContext&)=0; };
struct SchedulerStats { std::uint64_t frameCount{}; std::uint32_t fixedStepsLastFrame{}; std::uint64_t totalFixedSteps{}; std::uint64_t droppedFrames{}; };
class Scheduler {
    struct Entry { SystemPhase phase{}; int order{}; std::uint64_t sequence{}; std::unique_ptr<ISystem> system; };
    std::vector<Entry> systems_; float accumulator_{}; std::uint64_t frame_{}; std::uint64_t sequence_{}; SchedulerStats stats_{};
public:
    float fixedStep{1.0f/60.0f}; float maxFrameDelta{0.25f}; std::uint32_t maxSubSteps{8};
    template<class T,class... A> T& add(SystemPhase phase,int order,A&&... args) {
        auto system=std::make_unique<T>(std::forward<A>(args)...);T& result=*system;
        systems_.push_back({phase,order,sequence_++,std::move(system)});
        std::stable_sort(systems_.begin(),systems_.end(),[](const Entry&a,const Entry&b){if(a.phase!=b.phase)return a.phase<b.phase;if(a.order!=b.order)return a.order<b.order;return a.sequence<b.sequence;});return result;
    }
    void advance(World&,float realDeltaSeconds);
    const SchedulerStats& stats() const noexcept {return stats_;}
};
} // namespace runtime
