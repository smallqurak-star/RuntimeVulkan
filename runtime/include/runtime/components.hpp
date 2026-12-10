#pragma once
#include "runtime/math.hpp"
#include "runtime/identity.hpp"
#include <vector>
namespace runtime {
enum class MeshPrimitive : unsigned char { Cube, Sphere, Plane, Custom };
struct MeshRenderer { MeshPrimitive primitive{MeshPrimitive::Cube}; AssetHandle mesh{}; bool visible{true}; };
struct BoxCollider3D { Vec3 size{1,1,1}; bool enabled{true}; bool trigger{}; };
struct SphereCollider3D { float radius{0.5f}; bool enabled{true}; bool trigger{}; };
struct Rigidbody3D { Vec3 velocity{}; float mass{1.0f}; bool isStatic{}; };
struct VectorKey { float timeSeconds{}; Vec3 value{}; };
struct AnimationClip { float durationSeconds{1}; bool looping{true}; std::vector<VectorKey> position; std::vector<VectorKey> rotationRadians; std::vector<VectorKey> scale; };
struct Animator { AnimationClip clip; float timeSeconds{}; bool playing{true}; };
struct AudioEmitter { AssetHandle sound{}; float gain{1.0f}; bool playOnCreate{}; };
}
