# RuntimeVulkan 3D Runtime Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a clean, blank-by-default 3D editor/runtime foundation for individual and enterprise projects, with a Vulkan 1.0 minimum, Vulkan 1.3 as the primary development target, and compatibility through Vulkan 1.4.

**Architecture:** Keep portable engine state and deterministic systems in `runtime_core`; isolate Win32, Vulkan, and XAudio2 in `runtime_editor`. Use generation-checked runtime handles, a versioned scene format, fixed-step simulation, a perspective 3D camera, depth-tested mesh rendering, and a Vulkan-rendered editor overlay. No demo scene or demo assets ship with the project.

**Tech Stack:** C++20, CMake, MSVC/Windows SDK, Vulkan-Headers, runtime-loaded `vulkan-1.dll`, SPIR-V 1.0 shaders, XAudio2, CTest.

**Spec:** `docs/RUNTIME-DESIGN.md`

## Global Constraints

- Vulkan 1.0 is the minimum supported API; Vulkan 1.3 is the primary development target; compatibility extends through Vulkan 1.4.
- Loader and physical-device API versions are queried; requested API version is never lower than 1.0 or higher than 1.4.
- Rendering shaders target Vulkan 1.0 / SPIR-V 1.0 and renderer calls use Vulkan 1.0 core functionality plus required KHR surface/swapchain extensions.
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
- Ensure: no bundled demo scene/assets
- Test: `runtime_core_tests` through CTest

**Interfaces:**
- Provide `Vec3`, documented Euler rotation in radians, `Transform`, perspective `Camera`, 3D mesh/collider components, generation-checked `Entity` and `AssetHandle`, fixed-step `Scheduler`, input edge state, asset lifetime management, scene load/save, transform animation, diagnostics, audio interface, and render snapshots.
- Scene and project creation start empty; scene tests construct temporary fixtures.

- [ ] Write 3D contract tests for vector/matrix and perspective behavior.
- [ ] Verify stale entity and asset handles fail after slot reuse.
- [ ] Verify deterministic fixed-step scheduling and capped catch-up.
- [ ] Verify 3D collider response, animation tracks, input press/release edges, safe asset paths, and scene round-trip.
- [ ] Run focused tests and confirm they fail for missing 3D contracts.
- [ ] Implement the portable core to satisfy the tests.
- [ ] Run all core tests and inspect build output.

### Task 2: Add Vulkan API version negotiation

**Files:**
- Create: `editor/include/runtime_editor/vulkan_version.hpp`
- Create: `editor/src/vulkan_version.cpp`
- Create: `tests/vulkan_api_version_tests.cpp`

**Interfaces:**
- Provide Vulkan-compatible packed-version parsing/comparison, loader negotiation with 1.0 fallback when `vkEnumerateInstanceVersion` is unavailable, a 1.4 upper cap, and physical-device compatibility checks.
- Keep this helper free of Vulkan headers so tests do not require a GPU or SDK.

- [ ] Write tests for 1.0–1.4 versions, above-cap clamping, unavailable enumeration fallback, and rejecting devices below 1.0.
- [ ] Verify tests fail before the implementation.
- [ ] Implement the version utility and run its focused tests.

### Task 3: Add the Win32 window and input-event adapter

**Files:**
- Create: `editor/include/runtime_editor/window.hpp`
- Create: `editor/src/window_win32.cpp`

**Interfaces:**
- Expose a resizable HWND, queued close/resize/key/mouse/focus events, and a message pump for the editor application.
- Keep window/platform details inside `runtime_editor`.

- [ ] Implement safe HWND association and teardown, message queueing, and resize reporting.
- [ ] Compile the platform source with the installed Windows SDK.
- [ ] Verify window event creation and keyboard/mouse input manually after editor integration.

### Task 4: Build the blank-by-default Vulkan 3D editor

**Files:**
- Create: `editor/include/runtime_editor/*.hpp`
- Create: `editor/src/*.cpp`
- Modify: `assets/shaders/*`
- Modify: `CMakeLists.txt`

**Interfaces:**
- `EditorHost` owns the resizable window and initializes Vulkan through the system loader.
- Request the lesser of loader support and Vulkan 1.4, report the selected version, and require only Vulkan 1.0 rendering functionality plus KHR Win32 surface/swapchain extensions.
- A Vulkan 1.0-compatible pipeline draws depth-tested 3D primitives and a 2D editor overlay; text rasterization may use a CPU glyph atlas, but the final UI composition is rendered through Vulkan.
- Start with an empty world. Provide new/open/save scene, object create/delete/select, transform editing, play/stop/step, viewport camera controls, and diagnostics.

- [ ] Compile shaders for Vulkan 1.0 / SPIR-V 1.0.
- [ ] Implement loader/instance/device/extension checks and useful error messages.
- [ ] Implement swapchain, depth image, frame synchronization, 3D mesh drawing, and Vulkan overlay.
- [ ] Implement the blank editor workflow and scene persistence.
- [ ] Run the Windows editor and test a complete user journey.

### Task 5: Wire runtime services and complete end-to-end verification

**Files:**
- Modify: `runtime/src/engine.cpp`, `editor/src/application.cpp`, `editor/src/xaudio2_audio.cpp`
- Modify: `README.md`, `docs/FEATURE-MATRIX.md`, `docs/IMPLEMENTATION-PLAN.md`, `docs/RUNTIME-DESIGN.md`
- Test: CTest, Vulkan smoke test, full manual editor journey

- [ ] Wire animation, physics, audio, input, resources, rendering, and diagnostics into play/stop lifecycle.
- [ ] Implement XAudio2 lifecycle and a generated test tone (no bundled audio asset).
- [ ] Configure and build with the installed Visual Studio generator; document exact commands.
- [ ] Run all CTest checks and the Vulkan smoke path on the available device.
- [ ] Manually open a blank project, create a scene and 3D object, edit and save its transform, close/reopen it, run/stop/step the world, inspect diagnostics, and close cleanly.
- [ ] Record which version paths were exercised on hardware and which were validated by version-negotiation tests.
