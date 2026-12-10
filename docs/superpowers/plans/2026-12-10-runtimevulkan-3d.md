# RuntimeVulkan 3D Runtime Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a clean, blank-by-default 3D editor/runtime foundation for individual and enterprise projects, using Vulkan 1.0 as the minimum and negotiating support through Vulkan 1.4.

**Architecture:** Keep portable engine state and deterministic systems in `runtime_core`; isolate Win32, Vulkan, and XAudio2 in `runtime_editor`. Use generation-checked runtime handles, an explicit text scene format, fixed-step simulation, a perspective 3D camera, depth-tested mesh rendering, and a Vulkan-rendered editor overlay. No demo scene or demo assets ship with the project.

**Tech Stack:** C++20, CMake, MSVC/Windows SDK, Win32, Vulkan-Headers, runtime-loaded `vulkan-1.dll`, SPIR-V 1.0 shaders, XAudio2, CTest.

**Spec:** `docs/RUNTIME-DESIGN.md`

## Global Constraints

- Vulkan 1.0 is the minimum supported API; loader and physical-device API versions are negotiated and capped at Vulkan 1.4.
- Rendering shaders target Vulkan 1.0 / SPIR-V 1.0 and use Vulkan 1.0 core functionality plus required KHR surface/swapchain extensions.
- Engine world coordinates are right-handed, meters, +Y up; rotations are radians internally; simulation uses seconds; Vulkan depth uses 0..1.
- The initial workspace is blank; no demo scenes, demo meshes, demo audio, or demo assets are installed or copied into the product.
- Tests may generate temporary fixtures and must clean them up.
- Core tests must run without a GPU or window; final acceptance also requires a complete manual UI journey in the actual Windows editor.

---

### Task 1: Establish the 3D runtime contract and portable core

**Files:**
- Modify: `runtime/include/runtime/*.hpp`
- Create: `runtime/src/*.cpp`
- Modify: `tests/runtime_core_tests.cpp`
- Modify: `assets/scenes/runtime.scene` (remove bundled demo)
- Test: `runtime_core_tests` through CTest

**Interfaces:**
- Provide `Vec3`, quaternion or documented Euler rotation, `Transform3D`, perspective `Camera`, 3D mesh/collider components, generation-checked `Entity` and `AssetHandle`, fixed-step `Scheduler`, input edge state, asset lifetime management, scene load/save, animation, diagnostics, and render snapshots.
- Scene and project creation start empty; scene tests construct temporary fixtures.

- [ ] Write 3D contract tests for vector/quaternion/matrix and perspective behavior.
- [ ] Verify stale entity and asset handles fail after slot reuse.
- [ ] Verify deterministic fixed-step scheduling and capped catch-up.
- [ ] Verify 3D collider response, animation tracks, input press/release edges, safe asset paths, and scene round-trip.
- [ ] Run the focused tests and confirm they fail for missing 3D contracts.
- [ ] Implement the portable core to satisfy the tests.
- [ ] Run all core tests and inspect the build output.

### Task 2: Build the blank-by-default Vulkan editor host

**Files:**
- Create: `editor/include/runtime_editor/*.hpp`
- Create: `editor/src/*.cpp`
- Modify: `assets/shaders/*`
- Modify: `CMakeLists.txt`
- Test: editor Vulkan smoke mode

**Interfaces:**
- `EditorHost` owns a resizable Win32 window and initializes Vulkan through the system loader.
- API negotiation chooses the highest supported version up to 1.4, falling back to 1.0 when `vkEnumerateInstanceVersion` is unavailable; code paths use 1.0 APIs and required extensions unless a capability was explicitly checked.
- A Vulkan 1.0-compatible pipeline draws depth-tested 3D primitives and a 2D editor overlay; UI text is rendered through a Vulkan texture atlas.
- Editor starts with an empty world and supports new/open/save scene, object creation/deletion/selection, transform editing, play/stop/step, viewport camera controls, and visible diagnostics.

- [ ] Write testable API-version selection tests before the Vulkan host implementation.
- [ ] Confirm version selection clamps at 1.4 and falls back to 1.0 when enumeration is unavailable.
- [ ] Implement loader/version/device/extension checks and error reporting.
- [ ] Implement swapchain, depth image, frame synchronization, 3D mesh draw, and Vulkan overlay.
- [ ] Implement blank editor workflow and scene persistence.
- [ ] Build and run the actual Windows editor, then use it through the complete blank-project workflow.

### Task 3: Complete runtime service wiring and end-to-end verification

**Files:**
- Modify: `runtime/src/engine.cpp`, `editor/src/application.cpp`, `editor/src/xaudio2_audio.cpp`
- Modify: `README.md`, `docs/FEATURE-MATRIX.md`, `docs/IMPLEMENTATION-PLAN.md`, `docs/RUNTIME-DESIGN.md`
- Test: CTest, Vulkan smoke test, full manual editor journey

- [ ] Wire animation, physics, audio, input, resources, rendering, and diagnostics into play/stop lifecycle.
- [ ] Implement XAudio2 device initialization and a small generated test tone (no bundled audio asset).
- [ ] Configure and build using the installed Visual Studio generator; document exact commands.
- [ ] Run all CTest checks and the Vulkan 1.0-path smoke test on the available device.
- [ ] Manually create a blank project, add a 3D object, edit and save its transform, close/reopen it, run/stop/step the world, inspect diagnostics, and close cleanly.
- [ ] Record any unsupported GPU/driver combinations and distinguish runtime-tested behavior from version-negotiation coverage.
