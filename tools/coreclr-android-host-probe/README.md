# CoreCLR Android Host Probe

This is a separate, arm64-only Android test app. It embeds the local pinned
.NET 11 runtime package libraries and managed framework assemblies, then calls
the native CoreCLR hosting API from a Java Activity process through JNI. A
minimal managed assembly writes a marker file only if its entry point runs.
It is diagnostic tooling, not an engine package and not part of RuntimeVulkan.
Android CoreCLR expects `System.Private.CoreLib.dll` adjacent to
`libcoreclr.so` for this host path. The probe copies the native runtime files
and a duplicate CoreLib into the app-private runtime directory before loading;
this layout must be carried into the runtime-package contract if the approach
is adopted.

The build uses the SDK, Android workload, NDK, CMake, and runtime NuGet package
already installed on this workstation. NuGet sources are cleared for the
managed smoke build and Gradle is invoked offline without a persistent daemon.
Build with:

```powershell
pwsh -NoProfile -File .\Build-AndroidHostProbe.ps1
```

Install and launch with the already-running ADB service on V2417A:

```powershell
& 'D:\pcsuite\adb_41\adb.exe' -s 10CF4B10ZD002U8 install -r .\app\build\outputs\apk\debug\app-debug.apk
& 'D:\pcsuite\adb_41\adb.exe' -s 10CF4B10ZD002U8 shell monkey -p com.runtimevulkan.coreclrhostprobe 1
```

The result is shown in the test app. A successful run must report
`CORECLR_INITIALIZE_OK`, `MANAGED_EXIT_CODE=0`, and `MANAGED_MARKER_OK`.
This app has a distinct package ID and private data directory; it must not
install over RuntimeVulkan or touch engine project files.
