#include "runtime/render.hpp"
namespace runtime {
RenderSnapshot buildRenderSnapshot(const World&w,Entity cameraEntity,const Camera&camera){RenderSnapshot s;const auto*t=w.tryGet<Transform3D>(cameraEntity);const Transform3D identity{};s.camera.view=camera.viewMatrix(t?*t:identity);s.camera.projection=camera.projectionMatrix();for(Entity e:w.with<MeshRenderer>()){const auto*m=w.tryGet<MeshRenderer>(e);const auto*x=w.tryGet<Transform3D>(e);if(m&&x&&m->visible)s.objects.push_back({e,x->matrix(),m->primitive});}return s;}
}
