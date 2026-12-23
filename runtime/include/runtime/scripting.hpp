#pragma once

#include "runtime/script_abi.h"
#include <cstdint>
#include <limits>
#include <vector>

namespace runtime {

// This POD is the only object identity that a managed script may retain.
// The generation prevents a handle from becoming valid again after slot reuse.
struct ScriptObjectHandle {
    std::uint32_t index{std::numeric_limits<std::uint32_t>::max()};
    std::uint32_t generation{};

    constexpr explicit operator bool() const noexcept {
        return index != std::numeric_limits<std::uint32_t>::max() && generation != 0;
    }
    friend constexpr bool operator==(ScriptObjectHandle, ScriptObjectHandle) = default;
};

// Native ownership for handles crossing the C#/native boundary. The managed
// side never owns a slot and must treat a failed lookup as a stale reference.
class ScriptHandleTable final {
public:
    [[nodiscard]] ScriptObjectHandle acquire() {
        std::uint32_t index;
        if (free_.empty()) {
            index = static_cast<std::uint32_t>(generations_.size());
            generations_.push_back(1);
            alive_.push_back(false);
        } else {
            index = free_.back();
            free_.pop_back();
        }
        alive_[index] = true;
        return {index, generations_[index]};
    }

    [[nodiscard]] bool valid(ScriptObjectHandle handle) const noexcept {
        return handle && handle.index < generations_.size() && alive_[handle.index] &&
               generations_[handle.index] == handle.generation;
    }

    bool release(ScriptObjectHandle handle) noexcept {
        if (!valid(handle)) return false;
        alive_[handle.index] = false;
        ++generations_[handle.index];
        if (generations_[handle.index] == 0) ++generations_[handle.index];
        free_.push_back(handle.index);
        return true;
    }

    [[nodiscard]] std::size_t aliveCount() const noexcept {
        std::size_t count = 0;
        for (const bool alive : alive_) if (alive) ++count;
        return count;
    }

private:
    std::vector<std::uint32_t> generations_;
    std::vector<bool> alive_;
    std::vector<std::uint32_t> free_;
};

// Versioned, C-compatible data supplied by a future managed host. No STL,
// ownership-bearing pointer, or exception crosses this boundary.
inline constexpr std::uint32_t kScriptAbiVersion = RUNTIME_SCRIPT_ABI_VERSION;

constexpr RuntimeScriptHandle toScriptAbi(ScriptObjectHandle handle) noexcept {
    return {handle.index, handle.generation};
}

constexpr ScriptObjectHandle fromScriptAbi(RuntimeScriptHandle handle) noexcept {
    return {handle.index, handle.generation};
}

static_assert(sizeof(RuntimeScriptHandle) == sizeof(std::uint32_t) * 2);
static_assert(sizeof(RuntimeScriptValue) == sizeof(std::uint32_t) * 4);

enum class ScriptValueType : std::uint8_t {
    None = 0,
    Bool = 1,
    Int32 = 2,
    Float32 = 3,
    Handle = 4,
};

struct ScriptValue final {
    ScriptValueType type{ScriptValueType::None};
    union {
        std::uint8_t boolean;
        std::int32_t integer;
        float real;
        ScriptObjectHandle handle;
    } data{};
};

} // namespace runtime
