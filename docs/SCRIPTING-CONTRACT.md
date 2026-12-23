# C++/C# Scripting Boundary

Status: Stage 5 foundation, contract-only slice. The engine core remains C++20; C# is an optional project script layer hosted by the native runtime. Kotlin is only the Android UI/JNI host.

## Goals

- Keep object identity valid across managed/native calls without exposing C++ pointers.
- Make stale references detectable after object destruction or slot reuse.
- Keep the ABI independent of STL, exceptions, allocator ownership, and thread-local state.
- Allow the managed host to be version-negotiated before any script callback is invoked.

## Stable handle contract

`runtime/scripting.hpp` defines `ScriptObjectHandle { index, generation }`. Native code owns the slot table. A script may retain the value, but it may not interpret the index, dereference native memory, or release memory directly.

The lookup rule is:

1. The index must be in range.
2. The slot must still be alive.
3. The generation must match exactly.

Destroying a slot marks it dead and increments its generation before the index can be reused. Therefore a handle captured before destruction cannot address a replacement object. Failed lookup is a normal script error, not an engine crash.

The same rule applies to entity and asset handles. Persistent scene IDs remain a separate serialization identity and must not be substituted for a process-local script handle.

## ABI rules

`RUNTIME_SCRIPT_ABI_VERSION` in [`runtime/include/runtime/script_abi.h`](../runtime/include/runtime/script_abi.h) is the C/C#-interop version marker. The boundary may contain only fixed-width integers, floats, booleans represented as `uint8_t`, and `RuntimeScriptHandle`. No `std::string`, `std::vector`, C++ object pointer, exception, or engine-owned allocation crosses the boundary. [`runtime/include/runtime/scripting.hpp`](../runtime/include/runtime/scripting.hpp) provides the C++ conversion helpers and compile-time size checks.

`ScriptValue` is a tagged value used by future generated bindings. The tag is always written before the union is read. Unsupported values return a diagnostic and do not partially mutate engine state.

## Ownership and threading

- The native runtime owns the world, components, script instance records, and handle table.
- The managed host owns assembly bytes and managed object instances.
- Calls into scripts occur on the engine script phase of the scheduler. Background asset/build workers may prepare code, but may not call world APIs directly.
- A script reload creates a new managed generation. Existing script handles are invalidated or explicitly migrated by a future reload transaction; they are never silently rebound.
- Exceptions are caught at the host boundary, converted to a diagnostic with project/assembly/type/method context, and cannot unwind into C++ or JNI.

## Current implementation and acceptance

Implemented now:

- Native `ScriptHandleTable` with generation validation and slot reuse.
- Versioned `ScriptValue` POD contract.
- Pure C/C#-friendly `script_abi.h` with fixed-width handle/value layouts and C++ conversion helpers.
- `NullScriptHost` version negotiation: an incompatible ABI is rejected with a diagnostic before any managed callback could run.
- Android's native C++ translation unit includes the same header and has a compile-time ABI-version check; this verifies header portability without invoking a managed runtime.
- Headless regression test proving stale handles fail and replacement handles use a new generation.
- The Android host now exposes a runtime-independent `ScriptCompilerAdapter` seam in [`android/app/src/main/java/com/runtimevulkan/android/scripting/ScriptCompiler.kt`](../android/app/src/main/java/com/runtimevulkan/android/scripting/ScriptCompiler.kt). Adapters receive the deterministic `ScriptBuildPlan` and may write only to a staging transaction.
- `ScriptCompilerRunner` publishes a complete artifact set by swapping the staging directory into place. Failed compilation, unsafe artifact paths, and cancellation roll back the staging directory and preserve the previous published output.
- Compiler results carry structured severity, code, phase, source path, line, column, and message fields. The contract does not parse or invent compiler diagnostics; a future pinned compiler adapter must populate them.
- `ScriptCompilerRegistry` now connects the persisted project choice to an explicitly registered adapter. `none` returns a deliberate `SKIPPED` result with an informational diagnostic; `managed-adapter` returns a validation failure until an adapter with the matching runtime ID is registered. The registry never scans or loads arbitrary compiler code.
- The production compiler-adapter admission boundary is documented in [`SCRIPT-COMPILER-PRODUCTION-BOUNDARY.md`](SCRIPT-COMPILER-PRODUCTION-BOUNDARY.md). A managed adapter must match the pinned runtime ID/version, compiler ID/version, target ABI, and `net11.0-android` target framework before invocation. Resolution, package trust, compiler execution, and managed-code execution remain separate gates; no mismatch falls back silently to native-only.
- `runtime/script_runtime_package.h` and `ScriptRuntimePackage.kt` define fixed-width/package-host metadata for a future managed runtime package: package ABI, script ABI, runtime/compiler identity and versions, artifact SHA-256, license identifier, availability, and a safe relative artifact path. Both sides validate ABI compatibility, required identity fields, SHA-256 shape, and path traversal before registration; duplicate runtime IDs are rejected. `ScriptRuntimeDeploymentPolicy` additionally requires an available package under `runtime-packages/<target-abi>/` and exact runtime/compiler identity agreement before returning a `READY` plan. `ScriptRuntimeArtifactVerifier` separately checks canonical target-path containment, a configured maximum size, and the actual file SHA-256, reporting `CONTENT_VERIFIED` only; it does not validate a package signature or load or execute code.
- `ScriptRuntimePackageArchiveVerifier` verifies a `.rvpackage` archive against an explicitly supplied RSA public key and `ScriptRuntimePin`. It checks canonical UTF-8 signed-manifest bytes, RSA/SHA-256 signature, exact ZIP entry set, target/script ABI, safe artifact/license paths, per-entry sizes and SHA-256 values, and compressed/expanded limits. Nine JVM tests use ephemeral test keys.
- `ScriptRuntimePackageArchiveVerifier` accepts legacy `RVPKG-MANIFEST-1` packages and validates `RVPKG-MANIFEST-2` host-layout records. v2 signs a host layout ID plus role/path/size/SHA-256 records, requires CoreCLR/CoreLib adjacency, the proven native dependencies and framework deps file, and includes every host payload in the exact ZIP entry set. The current producer remains v1 until host-root collection is implemented.
- `ScriptRuntimePackageInstaller` copies an input archive into bounded app-private staging, verifies and extracts through the same open ZIP handle, re-hashes every extracted payload while writing, then atomically publishes a content-addressed version directory and current/previous pointer. Rollback checks the previous receipt and payload hashes before switching the pointer. Four JVM transaction tests cover install, pointer failure, invalid signatures, and rollback. The installer currently receives its public key as an explicit argument; no release public key is pinned in the APK and the installer is not connected to a CoreCLR loader.
- `tools/runtime-package-producer` wraps the pinned per-ABI .NET 11.0.1 CoreCLR runtime NuGet packages as deterministic signed `.rvpackage` artifacts and copies both notices from the source package. Without `--host-root` it preserves the v1 NuGet-wrapper output; with `--host-root` it emits v2 signed host files for the proven CoreCLR layout, including CoreLib beside CoreCLR and only native `.so`/framework `.dll`/`.json` payloads. Eight offline producer checks pass, and a real arm64 host-root generation produced 191 host files. The private key remains external and no production APK trust root is pinned. The v2 package is still tools-only and not connected to the installer or app startup.
- `tools/coreclr-native-probe` builds a plain Android arm64 C++ executable with the installed NDK. On V2417A it loaded the pinned `libcoreclr.so` and found five hosting exports. The first initializer attempts returned `0x80070002` because CoreLib was not beside the native library; when CoreLib was placed beside that library, the standalone process reported `CORECLR_INITIALIZE_OK`, managed exit code `0`, and a marker file. The corrected private-directory layout was then verified in the distinct Android Activity probe on V2417A with the same success result, and `run-as` confirmed the native library, staged CoreLib, and marker. The probe package was uninstalled after validation; this remains diagnostic tooling, not production script execution. See [`stage5-coreclr-android-host-probe-20261208.md`](device-smoke/stage5-coreclr-android-host-probe-20261208.md), [`stage5-coreclr-initialize-attempt-20261208.md`](device-smoke/stage5-coreclr-initialize-attempt-20261208.md), and [`stage5-coreclr-host-bootstrap-fix-20261208.md`](device-smoke/stage5-coreclr-host-bootstrap-fix-20261208.md).

Not yet implemented:

- Production release-key management and APK pinning, verification of every Android bridge file needed by a C++ CoreCLR host, an installed-package registry connected to app startup, a production C# runtime selection, actual C# compiler invocation, generated bindings, debugger transport, and hot reload. The Android host has deterministic planning, explicit pin/ABI/target-framework adapter admission, package metadata validation, signed archive verification, a bounded install/rollback transaction, a package producer, and a compiler-output transaction contract, but no production adapter is registered and no compiler process is invoked. `ScriptBuild.kt` scans only project-relative `Assets/Scripts`, `Assets/Plugins`, and `Library/ScriptAssemblies` paths, records SHA-256 inputs, and returns structured status/diagnostics. No package or script code is loaded or executed.
- Android JNI calls for script invocation.

The managed target is now pinned to `.NET 11 for Android / CoreCLR`: runtime ID `dotnet-coreclr-android` version `11.0.1`, compiler entry `dotnet-sdk` version `11.0.101`, target framework `net11.0-android`, and ABIs `arm64-v8a`/`x86_64`. The standalone smoke project under `tools/dotnet-runtime-smoke` has passed evaluated SDK/TFM/RID/AOT/ReadyToRun property checks, real APK content checks, Android v3 debug-signature checks, and a V2417A launch of the C# Activity. Its runtime artifacts are separate debug-signed smoke APKs; they do not register a package in RuntimeVulkan, and neither APK includes the license/third-party notices needed for redistribution. The signed `.rvpackage` verifier and bounded installer/rollback transaction are implemented, but neither is connected to an APK-pinned production key or CoreCLR host. Project-level `scriptRuntime` configuration is persisted in manifest schema 3; `none` is the default and `managed-adapter` remains unavailable until an actual managed runtime and matching adapter are installed. `NullScriptHost` is only the negotiation/lifecycle seam; it does not execute project scripts. No compiler output is considered valid until the transaction has committed the complete artifact set.
