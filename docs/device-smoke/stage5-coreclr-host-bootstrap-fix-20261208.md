# Stage 5 CoreCLR Host Bootstrap Fix

**Date:** 2026-12-08  
**Scope:** isolated native probe and separate Android host-probe APK; RuntimeVulkan main APK was not changed

## Root Cause

The first isolated host attempts returned `0x80070002` because CoreCLR looked
for `System.Private.CoreLib.dll` beside `libcoreclr.so` in the native runtime
directory. The pinned Android runtime NuGet package stores the framework DLL
under `lib/net11.0`, so the original probe had all files but the expected
native-directory layout was absent.

The diagnostic probe now normalizes the executable path, uses the explicit
managed assembly argument, registers `coreclr_set_error_writer`, includes the
runtime native/framework directories in the search path, and copies CoreLib
beside `libcoreclr.so` in a writable isolated runtime directory when needed.

## Shell Result

After rebuilding the arm64 C++ probe, the isolated device directory was
retested with `System.Private.CoreLib.dll` staged beside `libcoreclr.so` (the
first confirmation used a temporary symlink to establish the required layout).
CoreCLR reported:

```text
CORECLR_INITIALIZE_OK
MANAGED_EXIT_CODE=0
MANAGED_MARKER_OK
HOST_EXIT=0
```

The minimal C# assembly wrote its marker file. This proves that the pinned
runtime tree plus the corrected CoreLib placement can initialize and execute a
managed assembly in the standalone native process on V2417A. The later
automatic-copy rerun was blocked when the device went offline, so the copy
operation itself and the Activity process remain unverified.

## Android Activity Probe

The separate source-only project at `tools/coreclr-android-host-probe` was
updated to copy runtime native `.so` files into the app-private runtime
directory, stage framework DLLs as assets, and run the host against that
directory. Its offline Debug APK build completed successfully. After V2417A
returned to `device`, the distinct probe package installed and launched. The
Activity reported `CORECLR_INITIALIZE_OK`, `MANAGED_EXIT_CODE=0`,
`MANAGED_MARKER_OK`, and `HOST_PROBE_EXIT=0`. `run-as` verified the copied
CoreLib and native runtime beside each other in the app-private directory.
The probe package was uninstalled after the check; the RuntimeVulkan main APK
was not installed or modified.

## Remaining Acceptance

- Inspect whether Android's linker permits the private-directory native layout
  without additional bridge files or `PINVOKE_OVERRIDE` integration under the
  production packaging/signing setup.
- Keep the host probe separate until licensing, notices, trust-key pinning,
  and the Android bridge boundary are settled.
