# Script Compiler Host Placement ADR

Status: accepted as the next implementation direction; implementation is not
complete. This decision does not register a compiler in the app or enable
managed script execution.

## Context

RuntimeVulkan is a landscape Android editor. The app must be able to compile
project scripts without treating a desktop SDK installation or an unverified
network service as an Android capability. The existing
`ScriptCompilerProcessAdapter` is only an isolation contract; its fake process
tests do not establish that a .NET SDK/MSBuild host exists inside the APK.

The local tool audit was read-only and performed on 2026-12-08. It found:

- Windows .NET SDK `11.0.101`, selected by the smoke project's pinned
  `global.json`.
- Windows Android workload `37.2.31/11.0.100`.
- Cached Android arm64/x64 runtime NuGet packages and the local Android
  reference/runtime packs.
- Roslyn `csc.dll` plus `Microsoft.CodeAnalysis*.dll` under the Windows SDK's
  `sdk/11.0.101/Roslyn/bincore`; the directory is about 44.5 MB as installed.
- The current C# compiler dependency list uses `csc.dll`,
  `Microsoft.CodeAnalysis.dll`, and `Microsoft.CodeAnalysis.CSharp.dll` (about
  27.7 MB for the two CodeAnalysis assemblies). `csc.runtimeconfig.json`
  requests `net10.0` with `Microsoft.NETCore.App` `11.0.1` and
  `rollForward: Major`; compatibility with the app's Android CoreCLR host is
  unproven and must be tested rather than inferred.
- The .NET `11.0.1` reference pack is about 46.7 MB as installed. The Android
  `37.2.31` reference pack is about 206.3 MB; whether scripts need that pack
  depends on the selected TFM and public engine API. These numbers are raw
  installed pack sizes, not an optimized or approved distribution estimate.
- The local .NET installation has root `LICENSE.txt` and
  `ThirdPartyNotices.txt`; the Android reference pack has its own license and
  third-party notices. An actual compiler bundle still needs a component-level
  license inventory and review.
- `Microsoft.Android.Ref.37/37.2.31` is about 206 MB and
  `Microsoft.Android.Sdk.Windows/37.2.31` is about 229 MB as installed. The
  latter is a Windows SDK/workload pack, not an Android process host.
- The smoke project's real `dotnet publish` commands are Windows-hosted build
  commands. They prove an Android app can be cross-published from this PC;
  they do not prove Android RuntimeVulkan can run `dotnet build`.

The SDK command line is not a neutral process wrapper: Microsoft documents that
`dotnet build` performs restore implicitly unless `--no-restore` is supplied,
and that build/publish/restore commands may initiate asynchronous workload
advertising-manifest downloads. `DOTNET_CLI_WORKLOAD_UPDATE_NOTIFY_DISABLE`
can disable those background downloads, but the Android compiler worker will
not use the SDK CLI in this decision. Response-file tokens support quoting,
comments, and nested `@file` tokens; the C# compiler also has its own response
file rules, including option precedence. A future Windows BuildWorker protocol
must pin which parser consumes each file, reject untrusted token injection,
and never rely on a generic unescaped text join.
References: [dotnet build](https://learn.microsoft.com/en-us/dotnet/core/tools/dotnet-build),
[System.CommandLine response files](https://learn.microsoft.com/en-us/dotnet/standard/commandline/syntax),
and [C# compiler response-file options](https://learn.microsoft.com/en-us/dotnet/csharp/language-reference/compiler-options/response-file-compiler-option).

These local cache sizes are inventory measurements, not a proposed production
APK size or license approval. No package was downloaded from a remote source.
The later local diagnostic APK copies the two SDK Roslyn assemblies only; it
does not approve redistribution. See the probe progress below.

## Probe Progress (2026-12-08)

The distinct diagnostic APK under `tools/coreclr-android-host-probe` copies
the local SDK's `Microsoft.CodeAnalysis.dll` and
`Microsoft.CodeAnalysis.CSharp.dll` beside a managed test harness. The current
reflection-based harness isolates DLL load, syntax parse, reference metadata,
compilation creation, and emit. The managed project built with the local SDK
and an empty NuGet source list. Its fixed fixture compiled on Windows CoreCLR
to 2,560 bytes with SHA-256
`46d61fa42aaee10d266d6e12e686c69f4529e10b448069e590b40fabd8c9bdf0`; the
latest harness intentionally does not load that assembly.

The latest distinct arm64 Android diagnostic APK built offline at 60,414,790
bytes (SHA-256
`AD5A95AF10D3022E235C45C2E35363B5D84C87673279694232A10270C2B30986`). It was
installed and launched on V2417A under the separate
`com.runtimevulkan.coreclrhostprobe` package ID. Native diagnostics proved
`dlopen`, host export lookup, error-writer setup, and `coreclr_initialize`
all succeeded. The latest API harness returned from `coreclr_execute_assembly`,
but loading `Microsoft.CodeAnalysis.dll` raised `BadImageFormatException`
(`0x8007000b`). The device-copy hashes match the local SDK DLLs exactly. No
Android source compile or output assembly was produced. Earlier static API/JIT
and direct `csc.dll` attempts aborted before output. The probe was uninstalled
after the attempts. The Windows result is not Android compatibility evidence.
The `.NET for Android` smoke APK verifier is also not a valid checker for this
custom C++ host APK because it requires `libmonodroid.so`; this probe
intentionally does not package that library. No Roslyn or SDK redistribution
approval has been made, and the probe APK remains local diagnostics only. Full
evidence is in
`docs/device-smoke/stage5-0.1.63-v2417a-20261208.txt`.

The user has explicitly requested continuing with the original SDK/Roslyn
version. The current probe source is back on SDK `11.0.101` Roslyn/bincore;
do not substitute the cached .NET 6 dotnet-format copy. PE inspection marks the
SDK 11 compiler files as Windows AMD64 PE32+ ReadyToRun with ILOnly unset. On
V2417A the host initialized, then the Roslyn assembly load failed with
`BadImageFormatException (0x8007000b)`, while device and local DLL hashes
matched. Android C# compilation remains blocked; the diagnostic APK was
uninstalled and the primary `.1.63` APK/project data remain unchanged.

## Snapshot Progress (2026-12-08)

`CompilerWorkerInputSnapshotStore` now copies a validated request's source and
assembly inputs into a canonical app-private snapshot home outside the project.
It reserves the UUID request directory with `createDirectory`, copies each
descriptor through an open channel while checking its declared size and SHA-256,
uses `CREATE_NEW` and `NOFOLLOW_LINKS` for snapshot files, atomically moves the
complete staged `inputs` directory into place, and writes a `READY` receipt.
Cancellation and copy/publication errors remove only the directory created by
that request. Cleanup requires the matching home/request path and ready receipt.
Tests cover multi-input relative path preservation, stale input rejection,
mid-copy cancellation cleanup, pre-existing request preservation, and symlink
snapshot-home rejection (subject to the Windows symlink capability skip).

This is a verified private copy, not cryptographic immutability: same-UID app
code can still mutate files. Worker IPC is not connected. The next transport
must pass read-only descriptors to these exact files and have the worker verify
each size/hash from the same opened descriptor before compiling. Source path
checks still depend on the app-private project-root assumption; a hostile
same-UID path-replacement race is not fully eliminated by `FileChannel.open`.

## Decision

For on-device, offline script compilation, target an isolated Android
`CompilerWorker` process that hosts the pinned CoreCLR through the existing C++
hosting boundary and executes a separately packaged, pinned Roslyn compiler
assembly directly. It must not launch the Windows `dotnet.exe`, MSBuild, an
Android workload tool, or perform a package restore on the device.

Keep the generic process adapter as an unregistered seam for tools whose
Android process model has been proven. The real Android compiler path should be
bound to an Android service/process with explicit IPC, cancellation, private
request/response files, resource limits, and process-lifetime ownership. Its
managed compiler payload and reference assemblies must be version-pinned,
content-hashed, license-reviewed, and delivered only through the signed runtime
package/trust-root boundary.

Do not infer that `net11.0-android` is the correct game-script TFM merely
because the smoke Activity uses it. Select the smallest reference set that
supports the engine's managed API, then pin the exact TFM/reference pack and
verify that generated assemblies load in the same CoreCLR runtime. Keep Android
platform APIs out of the script contract unless a separately reviewed engine
API requires them.

Windows project builds may later use a separate Windows BuildWorker and the
pinned Windows SDK. That host is not the Android editor's offline compiler and
must have its own process/restore/network policy.

The current `CompilerWorkerWireCodec` implements only the bounded metadata
message format: `RVWK` magic, wire-format version, explicit message kind,
zero-reserved flags, declared payload length, fixed numeric enum tags,
length-prefixed strict UTF-8, canonical record ordering, and rejection of
truncation, unsupported tags, oversized fields, malformed UTF-8, and trailing
bytes. The maximum encoded message is 16 MiB. It carries descriptors, not
source or assembly bytes. Do not put a maximum-size message or input payload
inline in a Binder `Parcel`; a future service transport should use a bounded
private manifest/snapshot file through a read-only `ParcelFileDescriptor` (or
a separately reviewed chunk protocol), then verify per-input sizes and hashes
in the worker. `encodeRequest` re-hashes its descriptors before emitting a
message, but that does not close the later check-to-use race. A service must
copy and hash an immutable bounded source/reference snapshot, then provide the
worker read-only access to that snapshot rather than mutable project files.
The codec does not implement Binder, a worker service, or a compiler process.

## Consequences

- No SDK discovery, PATH scan, implicit restore, background workload update,
  or network access is part of Android script compilation.
- CoreCLR hosting and compiler loading happen only in the isolated worker,
  after runtime package signature, trust root, bridge, and licensing checks.
- The Windows SDK Roslyn files are investigation inputs only until a
  redistributable Android-compatible compiler bundle is produced and reviewed.
- The adapter's direct-child process cancellation is insufficient if a future
  launch path creates grandchildren. The worker must either avoid spawning
  children or have Android-compatible process supervision before production.
- Production startup remains unregistered and managed execution remains
  disabled. No C# project script is compiled or executed by the current APK.

## Acceptance Before Integration

1. Build a distinct Android arm64 compiler-worker smoke APK with the exact
   pinned CoreCLR and Roslyn dependency set; do not install it over RuntimeVulkan
   or touch project data. The diagnostic APK is built and its isolated package
   has been exercised on V2417A.
2. Compile one deterministic C# fixture using local, hash-pinned reference
  assemblies and no restore/network operation. This remains unproven on
  Android; the SDK 11 Windows x64 ReadyToRun Roslyn assembly load returns
  `BadImageFormatException` under the Android CoreCLR host.
3. Confirm that the SDK Roslyn compiler assemblies, their dependency graph, and
   the Android CoreCLR `11.0.1` host are compatible. The compiler's current
   runtimeconfig targets `net10.0` with major roll-forward; this must be proven
   on-device.
4. Confirm output assembly identity, metadata, SHA-256, and loadability in the
   same pinned CoreCLR version without invoking the project script entry point.
   No Android output assembly is currently produced.
5. Test malformed source diagnostics, cancellation, timeout, worker crash,
   disk/output limits, and no-partial-output rollback.
6. Record package license/third-party notices and actual installed APK size;
   reject the bundle if redistributability or device budget is unresolved.
7. Only after this smoke passes, connect the worker IPC to the production
   compiler policy. Keep trust-root, package registration, and gameplay script
   execution as separate later gates.

## Local Payload Gate (2026-12-08)

The SDK `11.0.101` DLLs are now hash-pinned in both the source staging script
and the APK verification step:

| File | SHA-256 |
| --- | --- |
| `Microsoft.CodeAnalysis.dll` | `C42EE727F3830429B37503A5D35116316D7B189ECC17E807841F881CBD8C8332` |
| `Microsoft.CodeAnalysis.CSharp.dll` | `A5E7128EA8D75B8091EE039F8487AF2D5AEFBE21992ACF6DC1BE6DE6385786A4` |

The build rejects a changed local payload or APK payload. It also checks the
known PE shape and labels the files diagnostic-only. A local, read-only
inventory of SDK/workload/reference-pack/package-cache trees found no
IL-only/Android ARM64 Roslyn copy and no local R2R-to-IL conversion utility.
Building the fixture with `PublishReadyToRun=false` does not transform these
referenced SDK assemblies. The user chose to stay on the SDK 11 line, so the
.NET 6 cached Roslyn copy is excluded. Next production-capable option is an
approved offline SDK-11-compatible IL-only package or a reviewed rebuild from
the matching Roslyn source; neither is currently available in this workspace.
