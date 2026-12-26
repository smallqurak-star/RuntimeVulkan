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

- `ScriptCompilerProcessAdapter` is an explicit but unregistered process boundary. It takes an absolute canonical executable and argv list, clears inherited environment variables, accepts only explicit allowlisted overrides, and gives the worker only a transaction staging output path. It drains stdout/stderr concurrently with bounded capture and validates the exact declared output file set without following links; symlinks and unsupported entries are rejected.
- Process timeout/cancellation destroys the direct child and attempts forced termination; the current Android implementation does not supervise grandchildren. Before production integration, the SDK launcher must guarantee a single-process worker or receive Android-compatible child-process supervision. Adapter tests inject a fake factory and do not invoke a real compiler.
- `CompilerWorkerRequest` / `CompilerWorkerCompletion` define a versioned metadata contract. Requests pin runtime/compiler/ABI/TFM, canonical project and staging roots, scoped source/reference descriptors, input sizes/hashes, and the deterministic `ScriptBuildPlanner` fingerprint. Successful responses must match the exact expected artifact set; failed/cancelled responses cannot claim publishable files.
- `CompilerWorkerWireCodec` encodes only bounded metadata using `RVWK` framing, explicit stable tags, strict UTF-8, canonical ordering, payload length, and an overall 16 MiB cap. It rejects malformed/oversized fields, unknown tags/flags, truncation, length mismatch, and trailing bytes. It does not serialize source bytes or implement Binder/Service transport; a future Android service must pass a bounded manifest/snapshot via read-only FD or reviewed chunk transfer.
- `CompilerWorkerInputSnapshotStore` copies a request's source/reference descriptors to a request-ID directory under a canonical private snapshot home outside the project. It reserves the request directory, copies through open channels while counting and SHA-256 hashing bytes, creates destination files with `CREATE_NEW`/`NOFOLLOW_LINKS`, atomically publishes the complete inputs directory, then writes a `READY` receipt. Cancellation/failure cleanup is request-scoped. It verifies a private copy, not an immutable object: same-UID code can still mutate storage, and the project path's parent-component race is not fully eliminated. No Android worker is connected. The eventual worker must receive read-only descriptors to these exact files and hash/count through the same descriptors before compilation.
- JVM tests cover multiple input kinds and relative paths, stale input rejection, mid-copy cancellation cleanup, no replacement of existing request snapshots, project-root containment, and symlink snapshot-home rejection where supported by the Windows host.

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
- `ScriptCompilerProcessAdapter` is an explicit but unregistered process boundary. It takes an absolute canonical executable and argument vector, clears inherited environment variables, permits only explicit allowlisted overrides, and gives the worker a transaction staging output path rather than final output. It drains stdout/stderr concurrently with bounded capture and validates the exact declared output file set without following links; symlinks and unsupported entries are rejected.
- Process timeout/cancellation destroys the direct child and attempts forced termination. The current Android implementation does not supervise grandchildren; before production integration, the SDK launcher must guarantee a single-process worker or receive Android-compatible child-process supervision. JVM tests use an injected fake process factory and do not invoke a real compiler.
- `runtime/script_runtime_package.h` and `ScriptRuntimePackage.kt` define fixed-width/package-host metadata for a future managed runtime package: package ABI, script ABI, runtime/compiler identity and versions, artifact SHA-256, license identifier, availability, and a safe relative artifact path. Both sides validate ABI compatibility, required identity fields, SHA-256 shape, and path traversal before registration; duplicate runtime IDs are rejected. `ScriptRuntimeDeploymentPolicy` additionally requires an available package under `runtime-packages/<target-abi>/` and exact runtime/compiler identity agreement before returning a `READY` plan. `ScriptRuntimeArtifactVerifier` separately checks canonical target-path containment, a configured maximum size, and the actual file SHA-256, reporting `CONTENT_VERIFIED` only; it does not validate a package signature or load or execute code.
- `ScriptRuntimePackageArchiveVerifier` verifies a `.rvpackage` archive against an explicitly supplied RSA public key and `ScriptRuntimePin`. It checks canonical UTF-8 signed-manifest bytes, RSA/SHA-256 signature, exact ZIP entry set, target/script ABI, safe artifact/license paths, per-entry sizes and SHA-256 values, and compressed/expanded limits. Nine JVM tests use ephemeral test keys.
- `ScriptRuntimePackageArchiveVerifier` accepts legacy `RVPKG-MANIFEST-1` packages and validates `RVPKG-MANIFEST-2` host-layout records. v2 signs a host layout ID plus role/path/size/SHA-256 records, requires CoreCLR/CoreLib adjacency, the required native dependencies and framework deps file, and includes every host payload in the exact ZIP entry set. The tools-only producer can emit v2 when given `--host-root`; no production trust root is pinned and the package is not registered at app startup.
- `ScriptRuntimePackageInstaller` copies an input archive into bounded app-private staging, verifies and extracts through the same open ZIP handle, re-hashes every extracted payload while writing, then atomically publishes a content-addressed version directory and current/previous pointer. Rollback checks the previous receipt and payload hashes before switching the pointer. Four JVM transaction tests cover install, pointer failure, invalid signatures, and rollback. The installer currently receives its public key as an explicit argument; no release public key is pinned in the APK and the installer is not connected to a CoreCLR loader.
- `tools/runtime-package-producer` wraps the pinned per-ABI .NET 11.0.1 CoreCLR runtime NuGet packages as deterministic signed `.rvpackage` artifacts and copies both notices from the source package. Without `--host-root` it preserves the v1 NuGet-wrapper output; with `--host-root` it emits v2 signed host files for the proven CoreCLR layout, including CoreLib beside CoreCLR and only native `.so`/framework `.dll`/`.json` payloads. Eight offline producer checks pass, and a real arm64 host-root generation produced 191 host files. The private key remains external and no production APK trust root is pinned. The v2 package is still tools-only and not connected to the installer or app startup.
- `tools/coreclr-android-host-probe` carries local SDK Roslyn/csc assemblies and a deterministic fixture. The current Windows harness compiled/emitted the fixture but deliberately did not load it. On V2417A, CoreCLR initialization and managed entry succeeded, but loading `Microsoft.CodeAnalysis.dll` raised `BadImageFormatException (0x8007000b)`; the APK copy hash matched the local SDK DLL. No Android C# output was verified. Earlier static/JIT and direct csc attempts aborted. The historical CoreCLR host success used an earlier probe payload and does not establish current Roslyn compatibility. See [`stage5-0.1.63-v2417a-20261208.txt`](device-smoke/stage5-0.1.63-v2417a-20261208.txt) and [`SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md`](SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md).

Not yet implemented:

- Production release-key management and APK pinning, verification of every Android bridge file needed by a C++ CoreCLR host, an installed-package registry connected to app startup, a production C# runtime selection, the Android Service/FD transport, CoreCLR startup in the worker, a reviewed Roslyn/compiler package, actual C# compilation, generated bindings, debugger transport, and hot reload. The Android host has deterministic planning, explicit pin/ABI/TFM admission, an unregistered process seam, validated worker DTOs and wire codec, package metadata validation, signed archive verification, a bounded install/rollback transaction, a package producer, and compiler-output transactions. No production adapter is registered at startup and no real compiler process is invoked. `ScriptBuild.kt` scans only project-relative `Assets/Scripts`, `Assets/Plugins`, and `Library/ScriptAssemblies` paths, records SHA-256 inputs, and returns structured status/diagnostics. No package or script code is loaded or executed.
- Android JNI calls for script invocation.

The managed target is now pinned to `.NET 11 for Android / CoreCLR`: runtime ID `dotnet-coreclr-android` version `11.0.1`, compiler entry `dotnet-sdk` version `11.0.101`, target framework `net11.0-android`, and ABIs `arm64-v8a`/`x86_64`. The standalone smoke project under `tools/dotnet-runtime-smoke` has passed evaluated SDK/TFM/RID/AOT/ReadyToRun property checks, real APK content checks, Android v3 debug-signature checks, and a V2417A launch of the C# Activity. Its runtime artifacts are separate debug-signed smoke APKs; they do not register a package in RuntimeVulkan, and neither APK includes the license/third-party notices needed for redistribution. The signed `.rvpackage` verifier and bounded installer/rollback transaction are implemented, but neither is connected to an APK-pinned production key or CoreCLR host. Project-level `scriptRuntime` configuration is persisted in manifest schema 3; `none` is the default and `managed-adapter` remains unavailable until an actual managed runtime and matching adapter are installed. `NullScriptHost` is only the negotiation/lifecycle seam; it does not execute project scripts. No compiler output is considered valid until the transaction has committed the complete artifact set.
