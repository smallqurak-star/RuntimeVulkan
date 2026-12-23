# Scripting Runtime Deployment ADR

**Status:** Stage 5 foundation; signed archive verification, transactional private install/rollback, and an Android C++ CoreCLR load/export probe are implemented; CLR initialization, production trust root, and managed loading remain unimplemented

**Decision:** A project script-runtime choice resolves only to an explicitly
registered package descriptor and an explicitly registered compiler adapter. The
first managed target is pinned to `.NET 11 for Android / CoreCLR`, runtime
`11.0.1`, compiler entry `dotnet-sdk` `11.0.101`, and the `net11.0-android`
target framework. The Android host never scans directories, picks the newest
file, loads an arbitrary shared library, or falls back to a different runtime ID.

## Why this boundary exists

The engine currently owns a C/C++20 runtime and a fixed-width C/C# ABI. It does
not ship a managed runtime or a C# compiler yet. A package descriptor therefore
cannot be treated as proof that code can execute. It is only a pinned identity
and deployment record that can be checked before a future host is allowed to
load anything.

This separation prevents three failure modes:

1. A project silently compiling with a different compiler than the one used by
   its runtime package.
2. An ABI-compatible-looking package being selected from the wrong CPU target.
3. A partial or untrusted package being loaded because it happened to be present
   in an application directory.

## Package identity

Every package must pass `ScriptRuntimePackageValidator` and the native
`RuntimeScriptPackageDescriptor` contract before registration. The descriptor
contains:

- package ABI and script ABI versions;
- runtime ID and version;
- compiler ID and version;
- SHA-256 of the package artifact;
- license identifier;
- a safe relative artifact path;
- an explicit availability bit.

The registry is in-memory and explicit. Registration rejects malformed hashes,
unsafe paths, ABI mismatches, missing identity fields, and duplicate runtime
IDs. It does not inspect the filesystem. `ScriptRuntimeArtifactVerifier` is a
separate content check: it resolves the descriptor below the selected ABI
directory, checks canonical containment and a configurable maximum size, then
streams the artifact and compares its actual SHA-256. `CONTENT_VERIFIED` does
not imply a trusted signature or install transaction and never loads code.

## Target selection

Compiler admission is a second, explicit boundary after runtime target
selection. The adapter descriptor must match the selected `ScriptRuntimePin`
exactly for runtime ID/version, compiler ID/version, target ABI, and target
framework. The registry is an allow-list of adapters registered by the host;
it never discovers an executable from the project or package directory. A
managed project with no matching adapter returns `UNAVAILABLE` and does not
fall back to native-only. The full production compiler boundary, transaction
rules, and acceptance matrix are maintained in
[`SCRIPT-COMPILER-PRODUCTION-BOUNDARY.md`](SCRIPT-COMPILER-PRODUCTION-BOUNDARY.md).

`ScriptRuntimeDeploymentPolicy` adds the target-specific decision:

```text
project scriptRuntime
        + registered package descriptor
        + registered compiler adapter
        + target ABI path
        --------------------------------
        = NATIVE_ONLY / READY / UNAVAILABLE /
          INVALID_PACKAGE / COMPILER_UNAVAILABLE
```

For the managed choice, the artifact must be located below the deterministic
prefix `runtime-packages/<target-abi>/`. For example:

```text
runtime-packages/arm64-v8a/dotnet-coreclr-android-11.0.1.rvpackage
```

The policy checks that the package is marked available, uses the expected script
ABI, is under the requested target prefix, and has a compiler adapter with the
same runtime ID, compiler ID, and compiler version as the pin. It returns the
artifact path and hash as a plan; it does not open or execute the artifact.

The .NET Android workload is installed in the development toolchain and the
standalone smoke project has produced arm64-v8a and x86_64 APKs. RuntimeVulkan
does not ship or register a CoreCLR package, so the pin remains a compatibility
target and every managed project remains unavailable until a correctly signed,
licensed runtime package matching this exact identity is installed and
registered.

The isolated project at `tools/dotnet-runtime-smoke` checks the pinned SDK and
evaluated Android target properties with MSBuild, then checks APK ZIP fixtures
for the expected CoreCLR library names and ABI mapping. Five verifier tests and
five SDK/property checks pass offline. A real publish confirmed
`libassembly-store.so` for both target ABIs; both APKs passed content checks and
Android v3 signature verification with a local Android Debug certificate. A
separate APK was launched on V2417A and rendered its C# Activity. The artifacts
are not runtime packages for RuntimeVulkan: the signing key is not the app's
release key, neither APK includes license/notice files, and no engine host
loads the runtime. Evidence and hashes are recorded in
`docs/device-smoke/dotnet-android-runtime-smoke-20261208.txt`.

The selection follows the .NET for Android runtime matrix: .NET 11 Android
applications use CoreCLR by default, while the `android-arm64` and `android-x64`
runtime identifiers map to `arm64-v8a` and `x86_64`. NativeAOT is intentionally
not selected because Microsoft documents Android NativeAOT as experimental and
not production-ready for this target.

The native-only choice returns `NATIVE_ONLY` without requiring a managed package
or compiler. The managed choice returns an explicit diagnostic when either half
is missing. There is no implicit fallback from managed to native-only because
that would change project behavior silently.

## Package Verification And Installation Flow

`ScriptRuntimePackageInstaller` now implements the private installation transaction outside the policy class:

1. Receive a package and its signed metadata from the build/update channel.
2. Pass the expected `ScriptRuntimePin`, target ABI/script ABI, and an explicit
   RSA public key to `ScriptRuntimePackageArchiveVerifier`.
3. Verify canonical manifest bytes and their `SHA256withRSA` signature, exact
   archive entries, target ABI, script ABI, pinned runtime/compiler identity,
   artifact and license-notice sizes/hashes, and compressed/expanded limits.
4. Copy the source once into bounded app-private staging. The verifier opens
   that staged file and the installer extracts from the same open ZIP handle.
5. Recompute each payload's size and SHA-256 while writing. Publish into an
   immutable content-addressed version directory using an atomic directory
   move; do not overwrite an existing version.
6. Write an app-private active pointer through a synced temporary file and an
   atomic replacement. The pointer keeps both current and previous version
   paths. Rollback rechecks the previous receipt and all referenced payload
   hashes before atomically swapping current/previous.
7. Register the package and a matching compiler adapter at process startup.
8. Negotiate the native script ABI before any managed callback is made.
9. On mismatch or load failure, keep the previous package when its script ABI
   is compatible and report a diagnostic; never execute a partially installed
   package. An incompatible ABI migration may activate the new package, but it
   deliberately has no rollback target under the new host policy.

The signed archive verifier has nine generated-key JVM tests. The installer
has seven transaction tests covering successful publication, switching and
rollback, invalid signatures, pointer-write failure preserving the old active
pointer, ABI migration without an incompatible rollback target, invalid path
policy, and active-directory symlink rejection where the host allows symlink
creation. Tests generate ephemeral keys only. The deterministic producer in
`tools/runtime-package-producer` wraps the exact pinned arm64/x64 .NET 11.0.1
runtime NuGet packages, verifies the upstream commit and both notice files,
and signs the outer package with an explicitly supplied RSA key. Its six
offline checks pass. The installer still receives an explicit key; production
code has not pinned a release public key in the APK. The NuGet artifact is not
yet proven to be a complete standalone C++ CoreCLR host bundle. There is no
package registry integration, CLR/CoreCLR host, C# compiler process, assembly
loader, debugger, or managed hot-reload path in the current Android build.

The separate `tools/coreclr-native-probe` was built with the installed NDK and
run on V2417A. It `dlopen`ed the pinned arm64 `libcoreclr.so` and resolved the
five expected hosting exports. The first host attempts returned `0x80070002`
because CoreCLR expected `System.Private.CoreLib.dll` beside the native
library. When that file was placed beside the library, the standalone process
reported `CORECLR_INITIALIZE_OK`, managed exit code `0`, and a marker file.
The probe source now stages the file automatically in a writable native
runtime directory. The separate Android host-probe APK was then installed and
launched on V2417A; its Activity reported the same success result, and
`run-as` confirmed the native library, staged CoreLib, and marker. The probe
package was uninstalled after validation. See
`docs/device-smoke/stage5-coreclr-android-host-probe-20261208.md`,
`docs/device-smoke/stage5-coreclr-initialize-attempt-20261208.md`, and
`docs/device-smoke/stage5-coreclr-host-bootstrap-fix-20261208.md`.

## Acceptance for this increment

- Native-only projects resolve without a package.
- Managed projects fail explicitly when a package or compiler is absent.
- Wrong target ABI paths are rejected.
- A matching package and compiler produce a `READY` plan containing the pinned
  artifact identity.
- No test loads, executes, or dynamically discovers managed code.

The next implementation step is to extend the private installer and receipt
format for v2 host files: extract every signed host payload into a bounded
ABI-specific directory, re-hash it after writing, preserve CoreLib/CoreCLR
adjacency, and verify rollback integrity. Then define the Android bridge policy
and select/pin a production APK signing key. Only after those steps should the
installed package registry and compiler adapter be connected. Until they are
complete, the managed adapter remains unavailable and project scripts do not
execute.

The tools-only producer now also supports a signed v2 host-layout package. It
takes an explicit local `native/` plus `framework/` root, emits CoreCLR/CoreLib,
native `.so`, and framework `.dll`/`.json` records, includes both notices, and
keeps the v1 NuGet-wrapper mode as the default. A real arm64 generation
produced 191 host files and passed the producer's deterministic and
missing-file checks. This does not authorize production installation: the APK
trust root, installer host extraction, Android bridge policy, and app-start
runtime registry remain unconnected.

Release build preflight now has an explicit resource boundary:
`src/release/assets/runtime-package-trust-root.txt`. When no reviewed key is
configured, the release check reports that runtime trust is intentionally
unconfigured and managed execution remains disabled. If either Gradle review
property (`runtimeTrustRootKeyId` or `runtimeTrustRootFingerprint`) or the
resource exists, the preflight requires all of them and checks canonical
`RVTR-ASSET-1` header/keyId/fingerprint lines before `assembleRelease` or
`bundleRelease` can proceed. No real production key is present in this
workspace.
