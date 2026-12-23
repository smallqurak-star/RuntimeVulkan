#pragma once

#include "runtime/diagnostics.hpp"
#include "runtime/scripting.hpp"
#include <cstdint>

namespace runtime {

// The host is selected by the platform layer. This contract intentionally does
// not embed a CLR/Mono dependency in runtime_core.
enum class ScriptRuntimeKind : std::uint8_t {
    None = 0,
    ManagedAdapter = 1,
};

struct ScriptHostDescriptor final {
    std::uint32_t abiVersion{kScriptAbiVersion};
    ScriptRuntimeKind runtime{ScriptRuntimeKind::None};
};

class IScriptHost {
public:
    virtual ~IScriptHost() = default;
    virtual bool initialize(ScriptHostDescriptor descriptor, DiagnosticLog& diagnostics) = 0;
    virtual void shutdown() noexcept = 0;
    [[nodiscard]] virtual bool ready() const noexcept = 0;
};

// Used until a platform selects and ships a managed runtime. It still enforces
// ABI negotiation so a future host cannot silently bind an incompatible assembly.
class NullScriptHost final : public IScriptHost {
public:
    bool initialize(ScriptHostDescriptor descriptor, DiagnosticLog& diagnostics) override {
        if (descriptor.abiVersion != kScriptAbiVersion) {
            diagnostics.write(LogLevel::Error, "script", "script ABI version mismatch");
            ready_ = false;
            return false;
        }
        if (descriptor.runtime != ScriptRuntimeKind::None) {
            diagnostics.write(LogLevel::Error, "script", "requested managed runtime is not installed");
            ready_ = false;
            return false;
        }
        ready_ = true;
        diagnostics.write(LogLevel::Info, "script", "no managed script runtime selected");
        return true;
    }

    void shutdown() noexcept override { ready_ = false; }
    [[nodiscard]] bool ready() const noexcept override { return ready_; }

private:
    bool ready_{};
};

} // namespace runtime
