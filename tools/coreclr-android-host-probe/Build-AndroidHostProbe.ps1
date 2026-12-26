$ErrorActionPreference = "Stop"

Add-Type -AssemblyName System.IO.Compression.FileSystem

$project = $PSScriptRoot
$gradle = Join-Path $PSScriptRoot "..\..\android\gradlew.bat"
$managedBuild = Join-Path $PSScriptRoot "..\coreclr-native-probe\Build-ManagedProbe.ps1"
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA "Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME

& pwsh -NoProfile -File $managedBuild
if ($LASTEXITCODE -ne 0) { throw "Managed probe build failed." }

& $gradle --offline --no-daemon -p $project :app:assembleDebug
if ($LASTEXITCODE -ne 0) { throw "Android host probe APK build failed." }

$apk = Join-Path $project "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path -LiteralPath $apk -PathType Leaf)) { throw "APK output is missing: $apk" }
$archive = [System.IO.Compression.ZipFile]::OpenRead($apk)
try {
    $entries = @($archive.Entries | ForEach-Object FullName)
    $pinnedRoslynHashes = @{
        "assets/app/Microsoft.CodeAnalysis.dll" = "C42EE727F3830429B37503A5D35116316D7B189ECC17E807841F881CBD8C8332"
        "assets/app/Microsoft.CodeAnalysis.CSharp.dll" = "A5E7128EA8D75B8091EE039F8487AF2D5AEFBE21992ACF6DC1BE6DE6385786A4"
    }
    foreach ($required in @(
        "assets/app/CoreClrManagedProbe.dll",
        "assets/app/Microsoft.CodeAnalysis.dll",
        "assets/app/Microsoft.CodeAnalysis.CSharp.dll",
        "assets/runtime/android-arm64/native/libcoreclr.so",
        "lib/arm64-v8a/libcoreclr.so",
        "lib/arm64-v8a/libcoreclr_host_probe.so"
    )) {
        if ($entries -notcontains $required) { throw "Probe APK is missing required entry: $required" }
    }
    foreach ($entryName in $pinnedRoslynHashes.Keys) {
        $entry = $archive.GetEntry($entryName)
        $stream = $entry.Open()
        try {
            $actualHash = [Convert]::ToHexString(
                [System.Security.Cryptography.SHA256]::HashData($stream)
            )
        } finally {
            $stream.Dispose()
        }
        if ($actualHash -ne $pinnedRoslynHashes[$entryName]) {
            throw "Probe APK Roslyn payload hash mismatch: $entryName"
        }
    }
    foreach ($unexpected in @(
        "assets/app/RoslynWorkerProbe.dll",
        "assets/app/RuntimeVulkan.RoslynWorkerFixture.dll"
    )) {
        if ($entries -contains $unexpected) { throw "Probe APK contains generated output as input: $unexpected" }
    }
} finally {
    $archive.Dispose()
}
Write-Output $apk
