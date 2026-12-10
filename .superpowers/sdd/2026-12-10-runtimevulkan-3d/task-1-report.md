# Task 1 Report: Portable 3D Runtime Core

## Outcome

The headless `runtime_core` target now configures and builds with Visual Studio 18 2026 when `RUNTIME_BUILD_EDITOR=OFF`. The portable runtime establishes a documented 3D contract:

- Right-handed world coordinates, +Y up, meters, seconds, and radians.
- Column-major `Mat4` values multiplied by column vectors.
- Euler XYZ rotation in radians for `Transform3D`; no quaternion API is implied.
- Perspective projection maps the camera near plane to Vulkan depth 0 and far plane to depth 1.
- Runtime `Entity` and `AssetHandle` values include generation checks on every lookup.

## Implemented surfaces

- `Vec3`, `Vec4`, `Mat4`, transform matrices, camera projection and view matrices.
- Generation-checked entity creation, destruction, slot reuse, component pools, and stale-handle rejection.
- Fixed-step scheduler with phase/order/registration determinism, capped catch-up, dropped-frame accounting, and interpolation alpha.
- Key and mouse down/pressed/released edge state plus focus-loss clearing.
- Project-root-contained asset loading, kind validation, reference counting, reload, unload, and generation-safe handles.
- Versioned text scene save/load for names, transforms, and mesh renderers. Loading is transactional: malformed input leaves the previous world unchanged.
- Transform animation tracks with looping and non-looping playback.
- 3D box and sphere colliders, gravity integration, static/dynamic contact response, and sphere-box closest-point collision checks.
- Diagnostic ring buffer with sequence numbers and error counting.
- Portable null audio interface for runtime wiring without XAudio2 headers.
- Headless render snapshots containing camera matrices and visible mesh objects.
- Blank scene creation remains an in-memory empty world; tests create temporary scene fixtures.

## Verification

Commands executed:

```text
cmake -S . -B build-core -DRUNTIME_BUILD_EDITOR=OFF -DRUNTIME_BUILD_TESTS=ON
cmake --build build-core --config Debug --target ALL_BUILD -- /m
ctest --test-dir build-core -C Debug --output-on-failure
git diff --check
```

CTest result: `100% tests passed, 1/1 test`. The contract test covers math and perspective depth, Euler orientation, camera view origin, stale entity and asset handles, scheduler ordering/catch-up, input edges, safe asset paths, scene round-trip and transactional failure, animation interpolation, box/sphere collision behavior, diagnostics, audio lifecycle, and render snapshots.

## Scope and concerns

- Vulkan, Win32, editor UI, and XAudio2 implementations remain outside this task and were not changed.
- The scene format is intentionally small and versioned for this milestone; it currently persists names, transforms, and mesh renderer primitives.
- Physics is a deterministic foundational response layer, not a full rigid-body solver. It uses axis-aligned box extents and sphere-box closest-point contacts.
- The generated `build-core` directory is local build output and should not be committed.
