#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>

namespace runtime {
struct Vec2 {
    float x{}, y{};
    constexpr Vec2 operator+(Vec2 b) const noexcept { return {x + b.x, y + b.y}; }
    constexpr Vec2 operator-(Vec2 b) const noexcept { return {x - b.x, y - b.y}; }
    constexpr Vec2 operator*(float s) const noexcept { return {x * s, y * s}; }
    Vec2& operator+=(Vec2 b) noexcept { x += b.x; y += b.y; return *this; }
};
struct Rect { Vec2 center{}, size{}; };
struct Color {
    std::uint8_t r{255}, g{255}, b{255}, a{255};
    friend constexpr bool operator==(Color, Color) = default;
};
constexpr float clamp01(float x) noexcept { return std::clamp(x, 0.0f, 1.0f); }
constexpr Vec2 moveTowards(Vec2 value, Vec2 target, float maxDelta) noexcept {
    const Vec2 delta = target - value;
    const float d2 = delta.x * delta.x + delta.y * delta.y;
    if (d2 == 0.0f || d2 <= maxDelta * maxDelta) return target;
    const float factor = maxDelta / std::sqrt(d2);
    return value + delta * factor;
}
constexpr bool contains(Rect r, Vec2 p) noexcept {
    return p.x >= r.center.x - r.size.x * .5f && p.x <= r.center.x + r.size.x * .5f &&
           p.y >= r.center.y - r.size.y * .5f && p.y <= r.center.y + r.size.y * .5f;
}
constexpr bool intersects(Rect a, Rect b) noexcept {
    return std::abs(a.center.x - b.center.x) * 2.0f < a.size.x + b.size.x &&
           std::abs(a.center.y - b.center.y) * 2.0f < a.size.y + b.size.y;
}
} // namespace runtime
