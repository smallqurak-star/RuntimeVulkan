#pragma once
#include <array>
#include <cmath>
#include <cstddef>
namespace runtime {
// World units are meters, +Y is up, and angles are radians. Matrices are column-major and multiply column vectors (M * v).
struct Vec3 { float x{}, y{}, z{}; constexpr float& operator[](std::size_t i) noexcept { return i==0?x:(i==1?y:z); } constexpr float operator[](std::size_t i) const noexcept { return i==0?x:(i==1?y:z); } constexpr Vec3 operator+(Vec3 b) const noexcept { return {x+b.x,y+b.y,z+b.z}; } constexpr Vec3 operator-(Vec3 b) const noexcept { return {x-b.x,y-b.y,z-b.z}; } constexpr Vec3 operator*(float s) const noexcept { return {x*s,y*s,z*s}; } constexpr Vec3 operator/(float s) const noexcept { return {x/s,y/s,z/s}; } Vec3& operator+=(Vec3 b) noexcept { x+=b.x;y+=b.y;z+=b.z;return *this; } Vec3& operator-=(Vec3 b) noexcept { x-=b.x;y-=b.y;z-=b.z;return *this; } friend constexpr bool operator==(Vec3,Vec3)=default; };
struct Vec4 { float x{},y{},z{},w{}; friend constexpr bool operator==(Vec4,Vec4)=default; };
constexpr float dot(Vec3 a,Vec3 b) noexcept { return a.x*b.x+a.y*b.y+a.z*b.z; }
constexpr Vec3 cross(Vec3 a,Vec3 b) noexcept { return {a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x}; }
inline float length(Vec3 a) noexcept { return std::sqrt(dot(a,a)); }
inline Vec3 normalized(Vec3 a) noexcept { const float n=length(a); return n>0?a/n:Vec3{}; }
struct Mat4 { std::array<float,16> values{}; static constexpr Mat4 identity() noexcept { return {{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1}}; } constexpr float& at(std::size_t r,std::size_t c) noexcept { return values[c*4+r]; } constexpr float at(std::size_t r,std::size_t c) const noexcept { return values[c*4+r]; } friend constexpr bool operator==(const Mat4&,const Mat4&)=default; };
constexpr Vec4 operator*(const Mat4&m,Vec4 v) noexcept { return {m.at(0,0)*v.x+m.at(0,1)*v.y+m.at(0,2)*v.z+m.at(0,3)*v.w,m.at(1,0)*v.x+m.at(1,1)*v.y+m.at(1,2)*v.z+m.at(1,3)*v.w,m.at(2,0)*v.x+m.at(2,1)*v.y+m.at(2,2)*v.z+m.at(2,3)*v.w,m.at(3,0)*v.x+m.at(3,1)*v.y+m.at(3,2)*v.z+m.at(3,3)*v.w}; }
constexpr Mat4 operator*(const Mat4&a,const Mat4&b) noexcept { Mat4 o{}; for(std::size_t c=0;c<4;++c)for(std::size_t r=0;r<4;++r)for(std::size_t k=0;k<4;++k)o.at(r,c)+=a.at(r,k)*b.at(k,c);return o; }
struct Transform3D { Vec3 position{}; Vec3 rotationRadians{}; // Intrinsic X, then Y, then Z Euler angles.
 Vec3 scale{1,1,1}; Mat4 matrix() const noexcept; };
struct Camera { float verticalFovRadians{1.04719755f}; float aspectRatio{16.0f/9.0f}; float nearPlane{0.1f}; float farPlane{1000.0f}; Mat4 projectionMatrix() const noexcept; Mat4 viewMatrix(const Transform3D&) const noexcept; };
}
