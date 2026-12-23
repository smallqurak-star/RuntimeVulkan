# Stage 5 CoreCLR Initialization Attempt

**Date:** 2026-12-08  
**Device target:** V2417A, serial `10CF4B10ZD002U8`  
**Scope:** isolated native host probe only; no RuntimeVulkan APK install or project-data write

## What Was Tried

The existing arm64 native probe was extended to call the exported
`coreclr_initialize` entry point against the pinned .NET 11 Android runtime
tree. A minimal managed probe assembly was built offline with SDK `11.0.101`
and target framework `net11.0-android`. Two host-property variants were tested:

1. runtime root, trusted-platform-assembly list, app paths, native search path,
   and managed assembly path;
2. the first set plus app and framework `.deps.json` properties.

The test ran as a standalone native process, separate from the RuntimeVulkan
application. It did not install an APK, start the experimental Android
host-probe APK, load the RuntimeVulkan project, or execute managed code.

## Result

Both variants returned HRESULT `0x80070002` from `coreclr_initialize`.
The process did not reach `coreclr_execute_assembly`, did not call a managed
entry point, and did not produce a success marker. The failure is recorded as
an unresolved Android CoreCLR host-bootstrap/configuration problem; it is not
evidence that C# scripting is working.

The standalone `dlopen`/export probe remains successful: the device runtime
library is loadable and exposes `coreclr_initialize`,
`coreclr_execute_assembly`, `coreclr_create_delegate`, `coreclr_shutdown`, and
`coreclr_shutdown_2`. Library visibility and runtime initialization are
separate acceptance points.

## Build/Process Boundary

The experimental source-only Android project at
`tools/coreclr-android-host-probe` was not accepted as a build artifact. Its
Gradle attempt was interrupted at the user's stop request before a verified
APK was produced or installed. No new dependency was installed during the
attempt; the project-pinned Android SDK/workload/NDK and local runtime inputs
were already available.

The temporary native probe directory was created at
`/data/local/tmp/runtimevulkan-coreclr-init-probe-20261208-a42`. Cleanup was
attempted after the stop request, but the device was no longer enumerated by
the already-running ADB service, so deletion could not be verified without
reconnecting the device. The directory is isolated probe data and is not an
application-data path. No ADB service restart was performed.

## Resume Criteria

Before any production script integration:

- determine the exact runtime root and dependency-manifest properties needed
  by the Android CoreCLR build;
- identify required .NET Android bridge files and distinguish redistributable
  files from app-generated assembly-store outputs;
- reproduce initialization success in an isolated process and execute a
  minimal managed assembly;
- only then pin the production APK trust root and connect the runtime/package
  registry and compiler adapter.
