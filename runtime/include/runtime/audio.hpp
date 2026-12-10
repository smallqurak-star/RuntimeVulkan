#pragma once
#include "runtime/identity.hpp"
namespace runtime {
class IAudioDevice { public:virtual ~IAudioDevice()=default;virtual bool initialize()=0;virtual bool play(AssetHandle,float gain)=0;virtual void stopAll()noexcept=0;virtual void shutdown()noexcept=0; };
class NullAudioDevice final:public IAudioDevice { bool ready_{};public:bool initialize()override{ready_=true;return true;}bool play(AssetHandle,float)override{return ready_;}void stopAll()noexcept override{}void shutdown()noexcept override{ready_=false;} };
}
