# Runtime Design Contract

## Product direction

RuntimeVulkan is a modular 3D runtime and editor foundation for individual developers and enterprise engineering teams. The first milestone establishes reliable core boundaries and a working blank-project workflow. It does not claim parity with mature commercial engines. No sample game, demo scene, demo model, demo audio, or showcase content is bundled.

## Version and platform contract

- Windows x64 editor host, C++20 runtime, CMake build.
- Vulkan 1.0 is the minimum. At startup, query the loader version through `vkEnumerateInstanceVersion` when the function exists; otherwise treat the loader as 1.0. Request the lesser of the loader version and 1.4.
- Query each physical device's `apiVersion`; use only functionality available at the device's negotiated level. The initial renderer uses the Vulkan 1.0 core API and KHR Win32 surface/swapchain extensions, avoiding 1.1–1.4-only requirements.
- Compile shaders for Vulkan 1.0 / SPIR-V 1.0.
- Version support is a compatibility range, not a requirement that a machine expose every API revision simultaneously. Newer API features may be enabled only after extension/feature checks.

## Coordinate and data contract

- Right-handed world coordinates; +Y is up; lengths are meters; time is seconds; angles are radians in runtime data.
- Perspective camera and 3D transforms are independent from editor pixel coordinates.
- Vulkan clip-space depth is 0..1. CPU/GPU matrix layout and multiplication order are explicit in `math.hpp` and shader interfaces.
- Simulation state, render snapshots, persistent object IDs, and runtime entity handles have distinct responsibilities.
- Runtime handles carry an index and generation; every lookup validates both.

## Module boundaries

- `runtime_core`: math, world/entity/component storage, scheduler, physics, animation, scene serialization, resource handles, input state, render snapshot, diagnostics. No window, Vulkan, or audio SDK types in public headers.
- `runtime_editor`: Win32 window/input, Vulkan renderer and UI, editor workflow, XAudio2 adapter.
- Assets use project-relative paths, explicit kind, validated containment under the project root, and generation-checked references.
- Scene files are versioned and round-trip through tests; errors leave the prior world intact.
- The editor creates an empty scene by default; tests generate disposable fixtures.

## Initial feature boundary

The first delivery includes object/component editing, 3D view and camera navigation, basic built-in mesh primitives, fixed-step physics, transform animation, project-relative resources, input state, audio output through XAudio2, play/stop/step, and diagnostic display. It does not include a scripting VM, network replication, asset importer farm, shader graph, or production build/deployment system.

## Enterprise-oriented qualities

Keep public module boundaries narrow, use versioned serialized data, deterministic tests, explicit diagnostics, configurable project roots, recoverable error handling, and reproducible build instructions. Enterprise deployment controls, licensing, source access policies, and platform certification are outside this runtime milestone.
