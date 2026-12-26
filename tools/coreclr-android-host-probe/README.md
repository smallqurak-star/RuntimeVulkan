# CoreCLR Android Host Probe

This is a separate, arm64-only Android diagnostic app. It embeds the local
pinned .NET 11 runtime package libraries, managed framework assemblies, and
local SDK Roslyn assemblies, then calls the native CoreCLR hosting API from a
Java Activity process through JNI. Its managed fixture asks Roslyn to compile a
fixed C# source file, writes the emitted DLL to app-private storage, and loads
the assembly for identity/type metadata checks without invoking generated
code. It is diagnostic tooling, not an engine package and not part of
RuntimeVulkan. Android execution and Roslyn redistribution-license review are
not yet established.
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

The result is shown in the test app. A successful API-harness run reports
`CORECLR_INITIALIZE_OK`, `MANAGED_EXIT_CODE=0`, `MANAGED_MARKER_OK`,
`ROSLYN_COMPILE_OK`, an output size and SHA-256, and
`ASSEMBLY_LOAD_NOT_RUN`. The alternate csc CLI path can be selected only
inside this diagnostic package by creating `files/app/UseCsc` with `run-as`;
it is not enabled by default. The current Android device gate is blocked:
loading the local SDK `Microsoft.CodeAnalysis.dll` returns
`BadImageFormatException (0x8007000b)`, and the direct csc path has aborted
without output. Do not treat the Windows fixture result as Android success.
This app has a distinct package ID and private data directory; it must not
install over RuntimeVulkan or touch engine project files.
