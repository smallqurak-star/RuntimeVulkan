# CoreCLR Native API Probe

This isolated Android arm64 executable has two probe paths. The simple probe
uses `dlopen`/`dlsym` to check that the pinned Android CoreCLR runtime can be
mapped by a plain NDK C++ process and that expected native hosting entry
points are exported. The separate managed-host probe attempts to call
`coreclr_initialize` and then execute a minimal managed assembly; it is an
experimental diagnostics tool and does not claim the Android host bundle is
complete.

The project uses the already installed Android SDK NDK `30.0.16248370` and
CMake `3.22.1`; it does not install or restore dependencies. Build it with:

```powershell
pwsh -NoProfile -File .\Build-AndroidArm64.ps1
```

For a device smoke test, use the already-running ADB executable/service, push
the output and the exact `libcoreclr.so` from the pinned
`Microsoft.NETCore.App.Runtime.android-arm64` `11.0.1` package to a unique
`/data/local/tmp` directory, then invoke the executable with that library's
absolute path. The probe must remain separate from the RuntimeVulkan app's
project data and does not require changing the app version.

`coreclr_initialize` and related symbols are exported by the local arm64
runtime library. The first isolated device attempts returned `0x80070002`.
The host probe now normalizes the executable path to `/proc/self/exe`, uses
the explicitly supplied assembly path, and enables CoreCLR's error writer to
report startup details. Run it only in a disposable test directory and do not
use it to load project or user assemblies.
