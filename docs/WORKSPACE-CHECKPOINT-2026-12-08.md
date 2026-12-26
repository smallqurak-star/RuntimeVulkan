# RuntimeVulkan Workspace Checkpoint

**Checkpoint date:** 2026-12-08  
**Project version:** APP and built-in engine `0.1.63`, versionCode `64`  
**Patch state:** app patch `r63`; engine patch revision `61`; patch date `2026-12-08`

## Delivered Snapshot

The handoff archive is regenerated from the current workspace and includes the
newly built `.1.63` Android Debug APK. The APK and engine patch were rebuilt
offline. The APK installed and launched on V2417A; the project hub screenshot
was captured, and both existing `Main.scene` hashes were unchanged. The
separate CoreCLR/Roslyn diagnostic APK was exercised and uninstalled afterward;
the current API harness reports `BadImageFormatException` loading the local
SDK Roslyn assembly, while earlier static/JIT and csc attempts aborted.

| Item | Value |
| --- | --- |
| APK package | `com.runtimevulkan.android` |
| APK version | `0.1.63` / versionCode `64` |
| APK variant / ABIs | Debug / `arm64-v8a`, `x86_64` |
| APK size | `68,375,228` bytes |
| APK SHA-256 | `B2EF53C054BFA24D9710F1F580F717C78B8DC722234DA8E6BB7FA4A62CCE9D34` |
| Source APK path | `android/app/build/outputs/apk/debug/app-debug.apk` |
| Archive APK path | `artifacts/runtimevulkan-android-debug.apk` |
| Unsigned Release APK SHA-256 | `5E8CCD52246923C09FD966092E6A30B930EE0A8A0E1F05322CB9C52E7C0FAFE6` |
| Engine patch | `runtimevulkan-engine-0.1.63-61.rvengine` |
| Engine patch size | `1,418,476` bytes |
| Engine patch SHA-256 | `9FAD96DA047BFF5AE5388580CBABBA748CC4DB5CDF37AFFA7E644F3560A5B75D` |

The engine patch is recorded for traceability but is not included in the
source-plus-APK archive. Historical APKs, device backup archives, Gradle/NDK
build outputs, test output, package caches, and signing keys are excluded.

## Verified State

- The current Android JVM test run reports 213 tests, 0 failures, 0 errors,
  and 3 host-capability skips for Windows symlink fixtures. The suite covers
  trust-root asset/build/startup gates, metadata-only active package inspection,
  startup coordinator, bridge policy, runtime registration, and CoreCLR/v2
  installer checks. Process-boundary tests cover command-vector isolation,
  staging-only output, allowlisted environment, reserved-option rejection,
  output-set/symlink checks, cancellation, timeout, output limits, and rollback.
  CompilerWorker request/completion DTO, private input snapshot, and RVWK wire
  tests cover pinned identity, exact planner fingerprint, streamed input
  rehash/copy, cancellation cleanup, existing-request preservation, symlink
  home rejection, exact output sets, deterministic round-trip, and malformed/
  oversized packet rejection. Android Service/read-only FD transport is not
  implemented.
- Offline native Debug, unsigned Release, Debug APK, and engine patch packaging
  passed for `0.1.63`. The release trust-root preflight logged that runtime
  trust is intentionally unconfigured. V2417A reports versionCode `64`,
  versionName `0.1.63`, and `arm64-v8a`; the app installed and launched. Scene
  hashes before/after installation are unchanged:
  `9efb5f6f4e2bc1fb75987b1666ceb9b4f4984e00066e5b679b164dbfc76a526a` and
  `5b94235c6b2beb48d9be00e2fee68273699595c6b9eb72d216661f772a265c06`.
  The isolated probe package was later installed, crashed, and uninstalled;
  its distinct app data did not overlap RuntimeVulkan project data.
- The versioned CompilerWorker request/completion contract and deterministic
  bounded `RVWK` metadata codec validate runtime/compiler identity, ABI, TFM,
  canonical project/staging paths, scoped source/reference hashes and byte
  bounds, shared record caps, planner fingerprint equivalence, and exact
  successful artifacts. `encodeRequest` rehashes its inputs and rejects stale
  content. `CompilerWorkerInputSnapshotStore` copies inputs into an app-private,
  per-request directory and checks size/hash while copying; it reserves each
  request directory, atomically publishes the completed `inputs` directory,
  and writes a `READY` receipt. This separates the worker copy from later
  project edits but is not immutable against same-UID app code. A worker must
  still receive read-only file descriptors and re-verify the same snapshot
  before compile. The codec rejects unsupported version/type/tags/flags,
  malformed UTF-8, noncanonical paths, oversized fields, declared-length
  mismatch, truncation, and trailing bytes.
  It does not carry source bytes or implement Binder. There is no production
  Android Service/FD transport, embedded Roslyn in RuntimeVulkan, or worker
  registration. The diagnostic Roslyn fixture compiles under Windows CoreCLR;
  the latest harness does not load it. On V2417A, CoreCLR initialization and
  managed entry succeed, then `Microsoft.CodeAnalysis.dll` loading returns
  `BadImageFormatException (0x8007000b)`. Device and local SDK DLL hashes match,
  but no Android compile output exists. Per the user, the probe was restored
  to original SDK `11.0.101`; the .NET 6 cached Roslyn assemblies are not used.
  SDK 11 Roslyn files are Windows AMD64 PE32+ ReadyToRun, so Android ARM64
  compatibility remains a blocker. No license approval exists. See
  `SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md`.
- The deterministic runtime-package producer passed six offline checks for
  pinned arm64/x64 inputs, deterministic archive output, notices/signatures,
  ABI mismatch, and source tampering.
- The managed probe project built offline. The C++ native probe loaded the
  pinned Android arm64 `libcoreclr.so` and resolved five hosting exports.
- The first isolated native host attempts returned `0x80070002` because
  `System.Private.CoreLib.dll` was not beside `libcoreclr.so`. The diagnostic
  host now normalizes paths, uses the explicit assembly argument, enables the
  CoreCLR error writer, and stages CoreLib in the writable native runtime
  directory. With CoreLib placed beside the native library, the standalone
  probe reported `CORECLR_INITIALIZE_OK`, managed exit code `0`, and a marker
  file.
- Current build, phone installation, unchanged scene hashes, and the separate
  Roslyn probe crash are recorded in
  `docs/device-smoke/stage5-0.1.63-v2417a-20261208.txt` and the screenshot
  `docs/device-smoke/stage5-0.1.63-v2417a-home-20261208.png`.

Detailed evidence and current gaps are recorded in
[`ANDROID-PROGRESS.md`](ANDROID-PROGRESS.md),
[`ANDROID-EDITOR-ROADMAP.md`](ANDROID-EDITOR-ROADMAP.md),
[`SCRIPTING-RUNTIME-ADR.md`](SCRIPTING-RUNTIME-ADR.md), and the two
CoreCLR device-smoke notes.

## Stage Position

| Stage | State | Remaining headline work |
| --- | --- | --- |
| 0 | Baseline passed | Keep acceptance evidence current |
| 1 | Passed | Broader accessibility/tablet/foldable validation |
| 2 | Passed | Continue format migration compatibility |
| 3 | In progress | Physical multi-touch, pointer transitions, close zoom, gizmo/ring hit-drag, safe-area and viewport-width acceptance |
| 4 | In progress | Physical rotation, real memory-pressure recovery, and real driver-fault coverage |
| 5 | In progress | Resolve SDK 11 Windows x64 ReadyToRun Roslyn incompatibility on Android ARM64 without substituting .NET 6; review redistribution/notices and references; connect private snapshots over read-only IPC; keep startup registration disabled |
| 6-8 | Not started | Continue the staged engine/editor/asset/publishing plan |
| 9-10 | Not started | Formal programmable rendering and production-scale functionality backlog |

The engine runtime and rendering implementation remain C++20 (with C ABI
boundaries); Kotlin is the Android UI/host. C# is the planned optional script
layer, not a currently executing gameplay scripting system. The complete user
decision ledger and acceptance plan remain in
[`ANDROID_3D_EDITOR_SPEC_AND_PLAN.md`](ANDROID_3D_EDITOR_SPEC_AND_PLAN.md).

## Resume Point

Use the successful isolated shell and Activity probes as the host baseline.
The compiler admission policy and explicit process adapter are implemented
without startup registration. The process wrapper uses an explicit canonical
executable and argument vector, cleared/allowlisted environment, bounded
concurrent output capture, timeout/cancellation, staging-only output, and an
exact no-symlink artifact set. It can terminate the direct child only; Android
grandchild supervision remains a blocker before real compiler integration.
The request/completion metadata contract and deterministic bounded `RVWK` wire
codec are now tested. A separate private snapshot store copies inputs and
rehashes them before marking the per-request copy ready; no Binder/read-only FD
service consumes it yet, and same-UID code can still change the copy.
The local .NET SDK smoke is Windows-hosted and does not establish an Android
SDK/MSBuild host. Native diagnostics on V2417A show CoreCLR initialization
succeeds but `coreclr_execute_assembly` aborts in `libcoreclr.so` before a
compiler result. Next isolate the first managed entry/JIT failure and inspect
the native abort cause, then pin the on-device compiler/reference package and
verify offline operation and cancellation. See
[`SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md`](SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md).
Do not register it until the release trust root, CoreCLR host, and bridge
inventory are reviewed. Managed execution remains disabled.
