#pragma once
#include "runtime/scheduler.hpp"
#include <vector>
namespace runtime {
struct RenderObject { Entity entity{};Mat4 model{Mat4::identity()};MeshPrimitive primitive{MeshPrimitive::Cube}; };
struct CameraSnapshot { Mat4 view{Mat4::identity()};Mat4 projection{Mat4::identity()}; };
struct RenderSnapshot { CameraSnapshot camera;std::vector<RenderObject> objects;std::uint64_t frame{}; };
RenderSnapshot buildRenderSnapshot(const World&,Entity cameraEntity,const Camera&);
}
