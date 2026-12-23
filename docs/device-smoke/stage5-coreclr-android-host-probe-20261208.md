# Stage 5 Android CoreCLR Host Probe

## Result

No SDK/workload install was needed. The project-pinned Android NDK
`30.0.16248370`, Android CMake `3.22.1`, .NET SDK `11.0.101`, Android
workload `37.2.31/11.0.100`, and runtime NuGet inputs for `arm64-v8a` and
`x86_64` are already present locally. The stray NDK `28.2.13676358` directory
is not selected by the project and was left untouched.

Built `tools/coreclr-native-probe` as a standalone arm64 C++20 executable with
the installed NDK. On V2417A (`10CF4B10ZD002U8`), using the already-running ADB
service, it loaded the exact .NET runtime `libcoreclr.so` from the pinned
`Microsoft.NETCore.App.Runtime.android-arm64` `11.0.1` NuGet package and
resolved all five checked exports:

```text
coreclr_initialize
coreclr_execute_assembly
coreclr_create_delegate
coreclr_shutdown
coreclr_shutdown_2
```

The executable returned exit code `0`. It did not call any hosting function,
create a CLR instance, load managed code, install an APK, or access
RuntimeVulkan project data. Both pushed files and their temporary directory
were removed afterward; the existing ADB device remained online. This proves
Android `dlopen` and symbol visibility only, not a working CoreCLR bootstrap.

## Pinned Package Inputs

The source runtime NuGet artifacts are local inputs for the deterministic
`.rvpackage` producer:

| ABI | NuGet identity | SHA-256 |
| --- | --- | --- |
| `arm64-v8a` | `Microsoft.NETCore.App.Runtime.android-arm64` `11.0.1` | `1dff3d2fe49fbcfc298399eaee44dd4e7c19a47bebcdcfd701831f2cc30f5a71` |
| `x86_64` | `Microsoft.NETCore.App.Runtime.android-x64` `11.0.1` | `9cc275d3d659073f4af39b4c5fa5c962acdeba751072913ac9b2b99d187bb201` |

The arm64 runtime package's repository commit is
`d203efbcc95e6e682202de9bfe890a1bfd20a3f9`; both packages contain their
license and third-party notice entries. These package hashes are pinned by
`tools/runtime-package-producer/Program.cs` and checked in its offline test.

The SDK workload pack contributes a separate set of Android bridge/link
inputs. The following release files are installed under
`C:\Program Files\dotnet\packs\Microsoft.Android.Runtime.CoreCLR.37.android-{arm64,x64}\37.2.31\runtimes\android-{arm64,x64}\native`:

| File | arm64 SHA-256 | x64 SHA-256 |
| --- | --- | --- |
| `libnet-android.release.so` | `cfe98332f4420700519050c49686ffdd717add84521a783fa556be7cec41c736` | `cb6c26610ecd23989bbd3b01163ce848dd30f4854f681e50864e54eb0ea7e877` |
| `libnet-android.release-static-release.a` | `d4eb745cbd6e2b28c33cf761218836e5edb72686bd4922051cb0047b28e573f0` | `ae4754ea83064190a70c70cf8352f3d979d3d35cc36d5911d38a83d515839f9a` |
| `libruntime-base-common-release.a` | `f4eb72d27183339a327b1dc68e39ec9ad9321e4ad4a79378b5406afcc8dc2cc9` | `8d82bbc344c6e13259f5a31676574f97374829178c871e53f895150d5ae30bb4` |
| `libruntime-base-release.a` | `ba1f8529635255ddcf4956586975de070b8b3006a76dd54ce23999399e437352` | `f9d20a182ac0dd385d568e3bd1c3c0ff07ad1a28c44145a63d6d245d297ad898` |
| `libxa-java-interop-release.a` | `fe9fbc4703d02d6fa9633bb2ddfdb37f190d4f60161cce2cf094b7d025362ba4` | `88216e9ca5cc3a0a634e8b1178ce77141c7faa0722c7bf74c12eaeeb2ad0e0be` |
| `libxa-shared-bits-release.a` | `8923794d2c7fd3a94c504bf649b9dda328a8f0ae530bd34811cb3a5b62cd152f` | `bee0ab5761b61277b4a8b8cc2e0b8c5e2eafba7e36b83930122e5d170185c6cd` |

Both workload pack roots include `LICENSE.TXT` (SHA-256
`cfc21f5e8bd655ae997eec916138b707b1d290b83272c02a95c9f821b8c87310`) and
`THIRD-PARTY-NOTICES.TXT` (SHA-256
`d3e41bd50b15faa3c403532bb601c28a3f93bc8de6d7c02c316872182be435a6`). The
pack also has CRT/system stubs used during linking. These workload files are
distinct from the runtime NuGet artifact wrapped by the package producer.

`libmonodroid.so` was not found as a loose file in the installed SDK packs; it
is present in generated .NET Android smoke APKs. Those APKs also contain
app-generated `libassembly-store.so` and `libxamarin-app.so`. Do not treat
those app outputs as generic CoreCLR runtime or C++ host inputs. The local
Android packs contain no Android `hostfxr`/`hostpolicy`/`nethost` artifacts;
this is an inventory result for the installed workload, not a claim that a
different hosting route is impossible.

## Next Stage 5 Work

The next probe must call `coreclr_initialize` in an isolated Android test
process, provide the correct runtime properties and trusted-platform-assembly
set, and execute a minimal managed entry point. It must identify every
required runtime and Android workload file as either redistributable or
app-generated, include required notices, and preserve a clear failure path.
Production APK public-key pinning and project compiler/registry integration
remain blocked on proving this host boundary. No production key was created
or embedded in this checkpoint.
