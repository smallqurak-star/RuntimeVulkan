# Implementation Plan

This project is being built as a 3D engine, not a 2D sample. Current milestone: portable runtime core plus blank-by-default Vulkan editor host.

## Vulkan compatibility

- Minimum API level: Vulkan 1.0; primary development target: Vulkan 1.3.
- Negotiated loader/device support: up to Vulkan 1.4.
- Renderer baseline: Vulkan 1.0 core calls and required KHR surface/swapchain extensions.
- Shader target: Vulkan 1.0 / SPIR-V 1.0.
- A device that supports 1.0 must remain usable; later-version capabilities are optional and feature-checked.

## Delivery order

1. Lock down 3D math, runtime handles, component contracts, scheduler, resource lifecycle, scene serialization, input, animation, physics, render snapshots, and diagnostics with headless tests.
2. Implement the Win32 Vulkan host and 3D editor viewport plus Vulkan-rendered UI.
3. Add blank project/scene editing and persistence, XAudio2 adapter, and runtime lifecycle wiring.
4. Build, run tests, execute Vulkan smoke checks, and manually experience the full editor journey.

No demo scene or demo assets are part of this project. Tests create temporary content. See `docs/superpowers/plans/2026-12-10-runtimevulkan-3d.md` for the task checklist.
