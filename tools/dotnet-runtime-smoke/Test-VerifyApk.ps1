$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.IO.Compression.FileSystem

$testRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("RuntimeSmokeTest-" + [guid]::NewGuid().ToString("N"))
$null = New-Item -ItemType Directory -Path $testRoot
$verifier = Join-Path $PSScriptRoot "verify-apk.ps1"
$passed = 0

function New-TestApk([string]$Path, [string]$Abi, [string]$AssemblyPayload, [string[]]$Omit = @()) {
    $archive = [System.IO.Compression.ZipFile]::Open($Path, [System.IO.Compression.ZipArchiveMode]::Create)
    try {
        $entries = @(
            "lib/$Abi/libcoreclr.so",
            "lib/$Abi/libclrjit.so",
            "lib/$Abi/libmonodroid.so",
            "lib/$Abi/$AssemblyPayload"
        ) | Where-Object { $_ -notin $Omit }

        foreach ($name in $entries) {
            $entry = $archive.CreateEntry($name)
            $stream = $entry.Open()
            try {
                $bytes = [System.Text.Encoding]::UTF8.GetBytes("test:$name")
                $stream.Write($bytes, 0, $bytes.Length)
            }
            finally {
                $stream.Dispose()
            }
        }
    }
    finally {
        $archive.Dispose()
    }
}

function Assert-Throws([scriptblock]$Action, [string]$Message) {
    try {
        & $Action *> $null
    }
    catch {
        return
    }
    throw $Message
}

try {
    $arm64Store = Join-Path $testRoot "arm64-store.apk"
    New-TestApk $arm64Store "arm64-v8a" "libassembly-store.so"
    $result = & $verifier -ApkPath $arm64Store -Rid android-arm64
    if ($result.Count -ne 4) { throw "Expected four hashes for arm64 assembly-store package." }
    $passed++

    $x64Assemblies = Join-Path $testRoot "x64-assemblies.apk"
    New-TestApk $x64Assemblies "x86_64" "libassemblies.x86_64.so"
    $result = & $verifier -ApkPath $x64Assemblies -Rid android-x64
    if ($result.Count -ne 4) { throw "Expected four hashes for x64 assemblies package." }
    $passed++

    Assert-Throws { & $verifier -ApkPath $arm64Store -Rid android-x64 } "ABI mismatch was not rejected."
    $passed++

    $missing = Join-Path $testRoot "missing-coreclr.apk"
    New-TestApk $missing "arm64-v8a" "libassembly-store.so" @("lib/arm64-v8a/libclrjit.so")
    Assert-Throws { & $verifier -ApkPath $missing -Rid android-arm64 } "Missing CoreCLR library was not rejected."
    $passed++

    $missingAssemblies = Join-Path $testRoot "missing-assemblies.apk"
    New-TestApk $missingAssemblies "arm64-v8a" "libassembly-store.so" @("lib/arm64-v8a/libassembly-store.so")
    Assert-Throws { & $verifier -ApkPath $missingAssemblies -Rid android-arm64 } "Missing assembly payload was not rejected."
    $passed++

    "Passed $passed APK verifier contract checks."
}
finally {
    Remove-Item -LiteralPath $testRoot -Recurse -Force
}
