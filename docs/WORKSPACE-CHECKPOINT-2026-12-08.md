# RuntimeVulkan Workspace Checkpoint

**Checkpoint date:** 2026-12-08  
**Project version:** APP and built-in engine `0.1.56`, versionCode `57`  
**Patch state:** app patch `r56`; engine patch revision `54`; patch date `2026-12-08`

## Delivered Snapshot

The handoff archive contains the current workspace source and documentation,
device-smoke evidence, and the newly built `.1.56` Android Debug APK. The APK
and engine patch were rebuilt offline; V2417A was reconnected after an
authorized ADB restart, the APK installed/launched, and the project scene
hashes remained unchanged.

| Item | Value |
| --- | --- |
| APK package | `com.runtimevulkan.android` |
| APK version | `0.1.56` / versionCode `57` |
| APK variant / ABIs | Debug / `arm64-v8a`, `x86_64` |
| APK size | `68,260,540` bytes |
| APK SHA-256 | `83E5C6CDEAD73E7C620AA636C35B37B7297F5F366ED583F7A25055938A7403A8` |
| Source APK path | `android/app/build/outputs/apk/debug/app-debug.apk` |
| Archive APK path | `artifacts/runtimevulkan-android-debug.apk` |
| Unsigned Release APK SHA-256 | `CE4FFFBBF6CD6049F240CF81CA3ABCB933FD8845D04C65C4E481957952B6A856` |
| Engine patch | `runtimevulkan-engine-0.1.56-54.rvengine` |
| Engine patch size | `1,418,477` bytes |
| Engine patch SHA-256 | `0FCA32F5A0FE1D9E4857CE2C3C9C7C6345A7DADBFE5F1CE5D6BC432EFCC10FDD` |

The engine patch is recorded for traceability but is not included in the
source-plus-APK archive. Historical APKs, device backup archives, Gradle/NDK
build outputs, test output, package caches, and signing keys are excluded.

## Verified State

- The current Android JVM test run reports 176 tests, 0 failures, 0 errors,
  and 2 host-capability skips for Windows symlink fixtures. The suite covers
  trust-root asset/build/startup gates, metadata-only active package inspection,
  startup coordinator, bridge policy, runtime registration, and CoreCLR/v2
  installer checks.
- Offline native Debug, unsigned Release, Debug APK, and engine patch packaging
  passed. The release trust-root preflight logged that runtime trust is
  intentionally unconfigured. After the authorized ADB restart, the
  synchronized `0.1.56` APK installed/launched on V2417A; versionCode `57`,
  versionName `0.1.56`, and `arm64-v8a` were observed, and both saved scene
  hashes remained unchanged.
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
- The separate Android host-probe APK installed and ran on V2417A after the
  device returned online. Its Activity reported `CORECLR_INITIALIZE_OK`,
  managed exit code `0`, `MANAGED_MARKER_OK`, and `HOST_PROBE_EXIT=0`. `run-as`
  verified the native library, automatically staged CoreLib, and marker in the
  app-private directory. The probe APK and temporary directories were removed
  afterward; RuntimeVulkan main remained installed and unchanged.
- APP and engine were synchronized to `0.1.50` / versionCode `51`, with app
  patch `r50` and engine patch revision `48`. The new main Debug APK and
  engine patch are recorded above and the current archive contains the new
  Debug APK.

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
| 5 | In progress | Connect v2 host-file extraction/receipts, pin a production APK trust root, define bridge policy, and connect a real compiler/runtime adapter |
| 6-8 | Not started | Continue the staged engine/editor/asset/publishing plan |
| 9-10 | Not started | Formal programmable rendering and production-scale functionality backlog |

The engine runtime and rendering implementation remain C++20 (with C ABI
boundaries); Kotlin is the Android UI/host. C# is the planned optional script
layer, not a currently executing gameplay scripting system. The complete user
decision ledger and acceptance plan remain in
[`ANDROID_3D_EDITOR_SPEC_AND_PLAN.md`](ANDROID_3D_EDITOR_SPEC_AND_PLAN.md).

## Resume Point

Use the successful isolated shell and Activity probes as the host baseline.
The compiler adapter production boundary is now explicit and tested: the
runtime/compiler pin, Android target ABI, and target framework must match
before an adapter is admitted, and output remains transactional. Next identify
the complete Android bridge/runtime file set and connect a real compiler
process only after the release trust root, host loading, cancellation, resource
limits, and diagnostics are reviewed. Keep managed execution disabled until
those independent gates are complete.
