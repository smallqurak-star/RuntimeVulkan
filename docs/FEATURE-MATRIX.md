# Runtime Feature Matrix

| Capability | First milestone behavior | Verification |
|---|---|---|
| World and objects | Empty world, create/destroy, persistent IDs, generation-safe runtime IDs | Core tests; editor CRUD workflow |
| Components | 3D transform, camera, mesh renderer, rigid body, 3D collider, animator, audio emitter | Core tests; inspector round trip |
| Scheduling | Fixed-step simulation and ordered frame/late-frame systems | Core tests |
| Resources | Project-relative, path-contained, typed generation handles and reference counts | Core tests with temporary files |
| Rendering | Vulkan 1.0 baseline, negotiated through API 1.4; depth-tested 3D primitives and Vulkan UI overlay | API negotiation tests; GPU smoke test; manual viewport use |
| Animation | Transform keyframes with loop/stop behavior | Core tests; editor play workflow |
| Physics | Fixed-step gravity, 3D box collision, impulse/restitution | Core tests; manual play workflow |
| Audio | XAudio2 device lifecycle and generated test tone | Manual play/stop and audio check |
| Input | Keyboard/mouse held, pressed, released and focus reset state | Core tests; manual viewport controls |
| Editor | Blank by default; create/open/save scene, object selection, transform inspector, play/stop/step, diagnostics | Complete manual end-to-end journey |

The initial project ships with no demo scenes or demo assets. Future content authoring, import, scripting, packaging, platform deployment, and plugin ecosystem are tracked separately.
