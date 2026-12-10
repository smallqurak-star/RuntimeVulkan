#pragma once
#include "runtime/math.hpp"
#include <cstdint>
#include <string>
#include <vector>
namespace runtime {
struct AssetHandle { std::uint32_t id{}, generation{}; std::uint8_t kind{}; constexpr explicit operator bool() const noexcept { return generation != 0; } friend constexpr bool operator==(AssetHandle, AssetHandle) = default; };
struct Transform { Vec2 position{}; Vec2 size{32,32}; float rotationDegrees{}; };
struct SpriteRenderer { Color color{}; std::int32_t layer{}; std::uint8_t shape{}; bool visible{true}; };
struct Rigidbody { Vec2 velocity{}; Vec2 force{}; float mass{1.0f}; float drag{.0f}; float restitution{.25f}; bool isStatic{}; };
struct BoxCollider { Vec2 size{}; Vec2 offset{}; bool trigger{}; bool enabled{true}; };
struct AnimationClip { std::vector<Color> colors; float framesPerSecond{4.0f}; bool looping{true}; };
struct Animator { AnimationClip clip; std::size_t frame{}; float elapsed{}; bool playing{true}; };
struct ObjectLabel { std::string value; bool visible{true}; };
struct AudioEmitter { AssetHandle sound{}; float gain{0.65f}; bool playOnCreate{}; };
} // namespace runtime
