$ErrorActionPreference = "Stop"
$toolDirectory = $PSScriptRoot
$project = Join-Path $toolDirectory "RuntimePackageProducer.csproj"
$keyProject = Join-Path $toolDirectory "test-keygen\TestKeyGenerator.csproj"
$testRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("RuntimePackageProducer-" + [guid]::NewGuid().ToString("N"))
$null = New-Item -ItemType Directory -Path $testRoot

function Invoke-Producer([string[]]$Arguments) {
    $output = & dotnet run --project $project --configuration Release --no-build -- @Arguments 2>&1 | Out-String
    $exitCode = $LASTEXITCODE
    if ($exitCode -ne 0) { throw "Producer failed with exit code $exitCode`n$output" }
    return $output
}

function Invoke-ExpectedProducerFailure([string[]]$Arguments) {
    $oldErrorAction = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $output = & dotnet run --project $project --configuration Release --no-build -- @Arguments 2>&1 | Out-String
        return @{ ExitCode = $LASTEXITCODE; Output = $output }
    }
    finally {
        $ErrorActionPreference = $oldErrorAction
    }
}

function Assert-OuterPackage([string]$PackagePath, [string]$PublicKeyPath, [string]$RuntimePackagePath, [string]$Abi) {
    $archive = [System.IO.Compression.ZipFile]::OpenRead($PackagePath)
    try {
        $names = @($archive.Entries | ForEach-Object FullName)
        $expectedNames = @(
            "META-INF/runtime-package.manifest",
            "META-INF/runtime-package.sig",
            "runtime-packages/$Abi/$(if ($Abi -eq 'arm64-v8a') { 'Microsoft.NETCore.App.Runtime.android-arm64' } else { 'Microsoft.NETCore.App.Runtime.android-x64' }).11.0.1.nupkg",
            "licenses/LICENSE.TXT",
            "licenses/THIRD-PARTY-NOTICES.TXT"
        )
        if (($names -join "`n") -cne ($expectedNames -join "`n")) { throw "Unexpected .rvpackage entry list." }

        $manifestStream = $archive.GetEntry("META-INF/runtime-package.manifest").Open()
        try {
            $manifestMemory = [System.IO.MemoryStream]::new()
            $manifestStream.CopyTo($manifestMemory)
            $manifest = $manifestMemory.ToArray()
            $text = [System.Text.Encoding]::UTF8.GetString($manifest)
        }
        finally { $manifestStream.Dispose() }

        $signatureStream = $archive.GetEntry("META-INF/runtime-package.sig").Open()
        try {
            $signatureMemory = [System.IO.MemoryStream]::new()
            $signatureStream.CopyTo($signatureMemory)
            $signature = $signatureMemory.ToArray()
        }
        finally { $signatureStream.Dispose() }

        $manifestPath = Join-Path $testRoot "verify-manifest.bin"
        $signaturePath = Join-Path $testRoot "verify-signature.bin"
        [System.IO.File]::WriteAllBytes($manifestPath, $manifest)
        [System.IO.File]::WriteAllBytes($signaturePath, $signature)
        & dotnet run --project $keyProject --configuration Release -- --verify $PublicKeyPath $manifestPath $signaturePath
        if ($LASTEXITCODE -ne 0) { throw "Manifest signature did not verify." }
        if ($text -notmatch "(?m)^runtimeId=dotnet-coreclr-android$" -or
            $text -notmatch "(?m)^runtimeVersion=11\.0\.1$" -or
            $text -notmatch "(?m)^compilerVersion=11\.0\.101$" -or
            $text -notmatch "(?m)^abi=$([regex]::Escape($Abi))$" -or
            $text -notmatch "(?m)^scriptAbiVersion=1$" -or
            $text -notmatch "(?m)^license=licenses/LICENSE\.TXT\|[1-9][0-9]*\|[0-9a-f]{64}$" -or
            $text -notmatch "(?m)^license=licenses/THIRD-PARTY-NOTICES\.TXT\|[1-9][0-9]*\|[0-9a-f]{64}$") {
            throw "Manifest is missing the expected pinned identity or notice records."
        }

        $artifactEntries = @($archive.Entries | Where-Object FullName -like "runtime-packages/$Abi/*.nupkg")
        if ($artifactEntries.Count -ne 1) { throw "Expected exactly one runtime NuGet artifact for $Abi." }
        $artifact = $artifactEntries[0]
        $artifactStream = $artifact.Open()
        $sha = [System.Security.Cryptography.SHA256]::Create()
        $digest = $sha.ComputeHash($artifactStream)
        $sha.Dispose()
        $artifactStream.Dispose()
        $actualHash = ([BitConverter]::ToString($digest)).Replace('-', '').ToLowerInvariant()
        $sourceHash = (Get-FileHash -LiteralPath $RuntimePackagePath -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($actualHash -ne $sourceHash) { throw "Embedded runtime NuGet package bytes differ from pinned source." }

        foreach ($noticeName in @("licenses/LICENSE.TXT", "licenses/THIRD-PARTY-NOTICES.TXT")) {
            if ($archive.GetEntry($noticeName).Length -le 0) { throw "Notice entry is empty: $noticeName" }
        }
    }
    finally {
        $archive.Dispose()
    }
}

function New-HostRoot([string]$RootPath) {
    $native = Join-Path $RootPath "native"
    $framework = Join-Path $RootPath "framework"
    $bridge = Join-Path $RootPath "bridge"
    $null = New-Item -ItemType Directory -Force -Path $native, $framework, $bridge
    foreach ($name in @(
        "libcoreclr.so",
        "libclrjit.so",
        "libSystem.Native.so",
        "libSystem.Globalization.Native.so",
        "libSystem.IO.Compression.Native.so",
        "libSystem.Security.Cryptography.Native.Android.so"
    )) {
        [System.IO.File]::WriteAllBytes((Join-Path $native $name), [byte[]](1, 2, 3, 4))
    }
    foreach ($name in @(
        "System.Private.CoreLib.dll",
        "System.Runtime.dll",
        "Microsoft.NETCore.App.deps.json",
        "Microsoft.NETCore.App.runtimeconfig.json"
    )) {
        [System.IO.File]::WriteAllBytes((Join-Path $framework $name), [byte[]](5, 6, 7, 8))
    }
    [System.IO.File]::WriteAllBytes((Join-Path $bridge "libnet-android.release.so"), [byte[]](9, 10, 11, 12))
}

function Assert-V2HostPackage([string]$PackagePath, [string]$RuntimePackagePath, [string]$Abi) {
    $archive = [System.IO.Compression.ZipFile]::OpenRead($PackagePath)
    try {
        $names = @($archive.Entries | ForEach-Object FullName)
        $manifest = $archive.GetEntry("META-INF/runtime-package.manifest")
        $stream = $manifest.Open()
        try {
            $memory = [System.IO.MemoryStream]::new()
            $stream.CopyTo($memory)
            $text = [System.Text.Encoding]::UTF8.GetString($memory.ToArray())
        }
        finally { $stream.Dispose() }
        if ($text -notmatch "(?m)^RVPKG-MANIFEST-2$" -or
            $text -notmatch "(?m)^hostLayout=android-coreclr-v1$" -or
            $text -notmatch "(?m)^hostFile=CORECLR\|runtime-host/$([regex]::Escape($Abi))/native/libcoreclr\.so\|[1-9][0-9]*\|[0-9a-f]{64}$" -or
            $text -notmatch "(?m)^hostFile=CORELIB\|runtime-host/$([regex]::Escape($Abi))/native/System\.Private\.CoreLib\.dll\|[1-9][0-9]*\|[0-9a-f]{64}$") {
            throw "V2 host manifest is missing the signed host layout records."
        }
        $hostEntries = @($archive.Entries | Where-Object FullName -like "runtime-host/$Abi/*")
        if ($hostEntries.Count -lt 10) { throw "Expected host payload entries were not emitted." }
        $coreLib = $archive.GetEntry("runtime-host/$Abi/native/System.Private.CoreLib.dll")
        if ($coreLib.Length -le 0) { throw "CoreLib host payload is empty." }
    }
    finally { $archive.Dispose() }
}

try {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $null = & dotnet build $project --configuration Release --nologo --verbosity quiet
    if ($LASTEXITCODE -ne 0) { throw "Producer build failed." }

    $privateKey = Join-Path $testRoot "test-private.pem"
    $publicKey = Join-Path $testRoot "test-public.pem"
    & dotnet run --project $keyProject --configuration Release -- $privateKey $publicKey
    if ($LASTEXITCODE -ne 0) { throw "Test key generation failed." }

    $packages = @(
        @{ Abi = "arm64-v8a"; Path = "$env:USERPROFILE\.nuget\packages\microsoft.netcore.app.runtime.android-arm64\11.0.1\microsoft.netcore.app.runtime.android-arm64.11.0.1.nupkg" },
        @{ Abi = "x86_64"; Path = "$env:USERPROFILE\.nuget\packages\microsoft.netcore.app.runtime.android-x64\11.0.1\microsoft.netcore.app.runtime.android-x64.11.0.1.nupkg" }
    )

    foreach ($item in $packages) {
        if (-not (Test-Path -LiteralPath $item.Path -PathType Leaf)) { throw "Pinned runtime package is missing: $($item.Path)" }
        $first = Join-Path $testRoot "$($item.Abi)-first.rvpackage"
        $second = Join-Path $testRoot "$($item.Abi)-second.rvpackage"
        $arguments = @("--abi", $item.Abi, "--runtime-package", $item.Path, "--private-key", $privateKey)
        $null = Invoke-Producer ($arguments + @("--output", $first, "--public-key-out", (Join-Path $testRoot "$($item.Abi)-public.pem")))
        $null = Invoke-Producer ($arguments + @("--output", $second))
        $firstHash = (Get-FileHash -LiteralPath $first -Algorithm SHA256).Hash
        $secondHash = (Get-FileHash -LiteralPath $second -Algorithm SHA256).Hash
        if ($firstHash -ne $secondHash) { throw "Repeated package output is not byte-for-byte deterministic for $($item.Abi)." }
        Assert-OuterPackage $first $publicKey $item.Path $item.Abi
        Remove-Item -LiteralPath $second -Force
    }

    $hostRoot = Join-Path $testRoot "host-root"
    New-HostRoot $hostRoot
    $hostFirst = Join-Path $testRoot "arm64-host-first.rvpackage"
    $hostSecond = Join-Path $testRoot "arm64-host-second.rvpackage"
    $hostArguments = @(
        "--abi", "arm64-v8a",
        "--runtime-package", $packages[0].Path,
        "--private-key", $privateKey,
        "--host-root", $hostRoot
    )
    $null = Invoke-Producer ($hostArguments + @("--output", $hostFirst))
    $null = Invoke-Producer ($hostArguments + @("--output", $hostSecond))
    if ((Get-FileHash -LiteralPath $hostFirst -Algorithm SHA256).Hash -ne (Get-FileHash -LiteralPath $hostSecond -Algorithm SHA256).Hash) {
        throw "Repeated v2 host package output is not byte-for-byte deterministic."
    }
    Assert-V2HostPackage $hostFirst $packages[0].Path "arm64-v8a"

    Remove-Item -LiteralPath (Join-Path $hostRoot "framework\System.Private.CoreLib.dll") -Force
    $missingCoreLib = Join-Path $testRoot "missing-corelib.rvpackage"
    $missingResult = Invoke-ExpectedProducerFailure ($hostArguments + @("--output", $missingCoreLib))
    if ($missingResult.ExitCode -eq 0) { throw "Host root without CoreLib was accepted.`n$($missingResult.Output)" }

    $wrongAbi = Join-Path $testRoot "wrong-abi.rvpackage"
    $wrongResult = Invoke-ExpectedProducerFailure @("--abi", "x86_64", "--runtime-package", $packages[0].Path, "--private-key", $privateKey, "--output", $wrongAbi)
    if ($wrongResult.ExitCode -eq 0) { throw "Mismatched runtime ABI input was accepted.`n$($wrongResult.Output)" }

    $tamperedInput = Join-Path $testRoot "tampered.nupkg"
    [System.IO.File]::Copy($packages[0].Path, $tamperedInput)
    [System.IO.File]::AppendAllText($tamperedInput, "tampered")
    $tamperedOutput = Join-Path $testRoot "tampered.rvpackage"
    $tamperedResult = Invoke-ExpectedProducerFailure @("--abi", "arm64-v8a", "--runtime-package", $tamperedInput, "--private-key", $privateKey, "--output", $tamperedOutput)
    if ($tamperedResult.ExitCode -eq 0) { throw "Runtime NuGet source hash mismatch was accepted.`n$($tamperedResult.Output)" }

    "Passed 8 runtime package producer checks: both ABI pins, two deterministic v1 outputs, signatures/notices, wrong ABI rejection, source tamper rejection, deterministic v2 host output, and missing-CoreLib rejection."
}
finally {
    Remove-Item -LiteralPath $testRoot -Recurse -Force -ErrorAction SilentlyContinue
}
