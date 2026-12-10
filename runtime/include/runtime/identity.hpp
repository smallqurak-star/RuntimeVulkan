#pragma once
#include <cstdint>
namespace runtime { struct Entity { std::uint32_t index{UINT32_MAX}; std::uint32_t generation{}; constexpr explicit operator bool() const noexcept { return index != UINT32_MAX; } friend constexpr bool operator==(Entity, Entity) = default; }; struct AssetHandle { std::uint32_t id{UINT32_MAX}; std::uint32_t generation{}; std::uint8_t kind{}; constexpr explicit operator bool() const noexcept { return generation != 0 && id != UINT32_MAX; } friend constexpr bool operator==(AssetHandle, AssetHandle) = default; }; }
