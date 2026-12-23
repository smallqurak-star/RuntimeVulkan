# .NET Android Runtime Smoke

This isolated project pins SDK `11.0.101` and targets `net11.0-android` with
the `android-arm64` and `android-x64` RIDs. NativeAOT and ReadyToRun are disabled
so the test APK exercises the standard CoreCLR packaging route without startup
optimization. The RID-to-ABI mapping and
expected CoreCLR APK library names follow the [Microsoft .NET for Android build
properties](https://learn.microsoft.com/dotnet/android/building-apps/build-properties)
and [runtime packaging documentation](https://learn.microsoft.com/dotnet/maui/deployment/runtimes-compilation).

The `android` workload is installed for the pinned SDK (manifest/runtime pack
`37.2.31/11.0.100`). Restore and publish each ABI independently:

```powershell
dotnet publish .\RuntimeSmoke.csproj -c Release -r android-arm64 -p:AndroidPackageFormats=apk
dotnet publish .\RuntimeSmoke.csproj -c Release -r android-x64 -p:AndroidPackageFormats=apk
```

Then inspect the matching APK from the corresponding `bin\Release` subtree:

```powershell
.\verify-apk.ps1 -ApkPath <path-to-apk> -Rid android-arm64
.\verify-apk.ps1 -ApkPath <path-to-apk> -Rid android-x64
```

The checker requires ABI-matched `libcoreclr.so`, `libclrjit.so`, and
`libmonodroid.so`, plus either `libassembly-store.so` or
`libassemblies.<abi>.so`; it prints each matched file's SHA-256. Microsoft
documents both assembly-payload naming patterns in its Android packaging
material. The real standalone publish emitted `libassembly-store.so` for both
RIDs. Both signed APK files passed the checker and Android v3 signature
verification, but the certificate is the generated Android Debug certificate,
not a RuntimeVulkan release key. The physical V2417A smoke app also launched its
C# Activity; see
`docs/device-smoke/dotnet-android-runtime-smoke-20261208.txt`. This is only an
SDK/package smoke test. It does not establish that
RuntimeVulkan's C++ host can initialize CoreCLR, does not produce the engine's
signed `.rvpackage`, and does not change the Android app.

License evidence: the installed Android workload pack includes `LICENSE.TXT`
and `THIRD-PARTY-NOTICES.TXT`; runtime NuGet metadata for both ABIs points to
MIT. Neither smoke APK contains a license/notice entry. Keep them as local
smoke outputs, not redistributable engine packages. RuntimeVulkan's signed
`.rvpackage` verifier and bounded
installer are implemented. The verifier has nine JVM tests covering signature,
identity, exact entries, ABI, content and notice hashes/sizes, and archive
limits. Seven installer tests cover private staging, publication, pointer
failure, rollback, ABI migration behavior, path-policy rejection, and active
directory symlink rejection where supported by the host. Verification and
extraction use the same opened staged ZIP file; payload hashes are checked
again while extracting to a content-addressed version directory. A tools-only
deterministic `.rvpackage` producer now validates the pinned runtime input,
embeds both notice files, and passes six offline checks across arm64/x64
inputs. Its ephemeral test key does not configure a production APK trust
anchor. The Android workload pack also contributes bootstrap/link inputs that
are not part of the runtime NuGet package; the generated smoke APK is not a
reusable C++ host bundle. Next Stage 5 work is to validate a minimal native
C++ CoreCLR bootstrap against an explicitly inventoried set of those files,
then define production key pinning and compiler/registry integration. No
project C# scripts execute yet. Run the offline contract checks with:

```powershell
pwsh -NoProfile -File .\Test-ProjectContract.ps1
pwsh -NoProfile -File .\Test-VerifyApk.ps1
```

The project-contract test asks the pinned local SDK/MSBuild for evaluated
properties; it does not restore packages. The APK verifier test builds
temporary ZIP fixtures and checks ABI mapping, required CoreCLR entries,
payload alternatives, and rejection cases without publishing an APK.
