#pragma once
#include "runtime/assets.hpp"
#include <cstdint>
#include <string_view>
namespace runtime {
class IAudioDevice {
public:
    virtual ~IAudioDevice()=default;
    virtual bool start(std::string& error)=0;
    virtual void stop() noexcept=0;
    virtual bool playTone(float frequencyHz,float durationSeconds,float gain=0.45f) noexcept=0;
    virtual bool setAmbient(bool enabled) noexcept=0;
    virtual bool ready() const noexcept=0;
    virtual std::string_view backendName() const noexcept=0;
};
} // namespace runtime
