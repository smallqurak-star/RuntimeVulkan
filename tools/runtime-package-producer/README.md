# Runtime Package Producer

This tool creates a signed, per-ABI `.rvpackage` around the pinned .NET 11
CoreCLR Android runtime NuGet package. It verifies the source SHA-256, nuspec
package ID/version/upstream commit, and both `LICENSE.TXT` and
`THIRD-PARTY-NOTICES.TXT` before creating an outer archive. Entries and
timestamps are fixed so the same input package and RSA key produce byte-for-
byte identical output.

The source runtime files are local dependencies, not vendored files. With the
pinned SDK and Android workload installed, NuGet caches the inputs at:

```text
%USERPROFILE%\.nuget\packages\microsoft.netcore.app.runtime.android-arm64\11.0.1\microsoft.netcore.app.runtime.android-arm64.11.0.1.nupkg
%USERPROFILE%\.nuget\packages\microsoft.netcore.app.runtime.android-x64\11.0.1\microsoft.netcore.app.runtime.android-x64.11.0.1.nupkg
```

The signing key must be an RSA private PKCS#8 PEM supplied from outside the
repository. Do not commit it or place it in an APK. `--public-key-out` writes
the matching public SPKI PEM so its identity can be reviewed and explicitly
pinned by a later APK change. The tool does not create a production key, store
one, or connect a public key to the app. A package signed by an unpinned key
cannot be installed by RuntimeVulkan.

To emit the signed v2 Android host layout, pass `--host-root` pointing to a
local directory with `native/` and `framework/` children, plus an optional
`bridge/` child. The producer collects native `.so` files, framework `.dll` and
`.json` files, maps `framework/System.Private.CoreLib.dll` to the native output
directory beside `libcoreclr.so`, and emits sorted `hostFile` records. It
rejects reparse points, missing required files, unsafe paths, and zero-byte
files. The current successful Activity probe did not require bridge files, so
`bridge/` remains optional and unproven.

Example, after a protected local signing key has been provisioned:

```powershell
dotnet run --project .\RuntimePackageProducer.csproj --configuration Release -- `
  --abi arm64-v8a `
  --runtime-package "$env:USERPROFILE\.nuget\packages\microsoft.netcore.app.runtime.android-arm64\11.0.1\microsoft.netcore.app.runtime.android-arm64.11.0.1.nupkg" `
  --private-key "$env:USERPROFILE\.runtimevulkan\keys\runtime-packages-private.pem" `
  --output .\artifacts\dotnet-coreclr-android-arm64.rvpackage `
  --public-key-out .\artifacts\runtime-packages-public.pem
```

Run `pwsh -NoProfile -File .\Test-PackageRuntime.ps1` to build offline and
test both ABI inputs, deterministic output, RSA manifest verification, notice
presence, ABI mismatch rejection, and source tamper rejection. Tests create an
ephemeral key in a temporary directory and delete it. The producer wraps a
NuGet runtime package as an authenticated artifact; it does not transform the
package into an independent C++ CoreCLR host bundle. Runtime host integration
must separately identify and verify any Android workload bridge files it
requires before this artifact can be advertised as a complete engine runtime.
