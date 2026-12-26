param(
    [string]$DeviceValidationStatus = 'Not run'
)

$ErrorActionPreference = 'Stop'

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path.TrimEnd('\')
$archive = 'D:\RuntimeVulkan-source-progress-2026-12-08.zip'
$apk = Join-Path $root 'android\app\build\outputs\apk\debug\app-debug.apk'

if (-not (Test-Path -LiteralPath $apk -PathType Leaf)) {
    throw "Latest Debug APK not found: $apk"
}

$apkHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $apk).Hash.ToUpperInvariant()
$versionProperties = @{}
Get-Content (Join-Path $root 'version.properties') | ForEach-Object {
    if ($_ -match '^([^=]+)=(.*)$') { $versionProperties[$Matches[1]] = $Matches[2] }
}
$projectVersion = $versionProperties['appVersion']
$versionCode = $versionProperties['appVersionCode']
$patchDate = $versionProperties['patchDate']
$excludeDirs = @('.git', '.gradle', 'build', 'bin', 'obj', 'node_modules')
$excludeExt = @(
    '.apk', '.aab', '.rvengine', '.nupkg', '.dll', '.so', '.a', '.o', '.pdb',
    '.exe', '.class', '.zip', '.tar', '.gz', '.7z', '.keystore', '.jks',
    '.pem', '.key'
)

if (Test-Path -LiteralPath $archive -PathType Leaf) {
    Remove-Item -LiteralPath $archive -Force
}

$files = Get-ChildItem -LiteralPath $root -Recurse -File -Force | Where-Object {
    $relative = $_.FullName.Substring($root.Length + 1)
    $parts = $relative -split '[\\/]'
    $directoryParts = if ($parts.Count -gt 1) { $parts[0..($parts.Count - 2)] } else { @() }
    $extension = $_.Extension.ToLowerInvariant()
    ($directoryParts | Where-Object { $excludeDirs -contains $_ }).Count -eq 0 -and
        ($excludeExt -notcontains $extension) -and
        ($_.Name -notin @('local.properties'))
}

$fileStream = [System.IO.File]::Open(
    $archive,
    [System.IO.FileMode]::CreateNew,
    [System.IO.FileAccess]::ReadWrite,
    [System.IO.FileShare]::None
)
$zip = [System.IO.Compression.ZipArchive]::new(
    $fileStream,
    [System.IO.Compression.ZipArchiveMode]::Create,
    $false
)

try {
    foreach ($file in $files) {
        $relative = $file.FullName.Substring($root.Length + 1).Replace('\', '/')
        $entry = $zip.CreateEntry($relative, [System.IO.Compression.CompressionLevel]::Optimal)
        $input = [System.IO.File]::OpenRead($file.FullName)
        try {
            $output = $entry.Open()
            try { $input.CopyTo($output) } finally { $output.Dispose() }
        } finally {
            $input.Dispose()
        }
    }

    $apkEntry = $zip.CreateEntry(
        'artifacts/runtimevulkan-android-debug.apk',
        [System.IO.Compression.CompressionLevel]::Optimal
    )
    $apkInput = [System.IO.File]::OpenRead($apk)
    try {
        $apkOutput = $apkEntry.Open()
        try { $apkInput.CopyTo($apkOutput) } finally { $apkOutput.Dispose() }
    } finally {
        $apkInput.Dispose()
    }

    $manifest = @"
RuntimeVulkan source/progress handoff
Created: $patchDate
Repository root: D:\RuntimeVulkan
Project version: APP/engine $projectVersion, versionCode $versionCode
APK entry: artifacts/runtimevulkan-android-debug.apk
APK source: android/app/build/outputs/apk/debug/app-debug.apk
APK SHA-256: $apkHash
APK size: $((Get-Item -LiteralPath $apk).Length) bytes
Included: source, documentation, device-smoke evidence, current checkpoint, latest Debug APK
Excluded: .git, build/bin/obj/.gradle caches, historical APKs/backups, engine patch binaries, runtime binaries, package caches, local.properties, signing/private-key files
Device validation: $DeviceValidationStatus
The latest Debug APK was built before packaging; packaging itself performs no build or install.
"@
    $manifestEntry = $zip.CreateEntry('PACKAGE-MANIFEST.txt', [System.IO.Compression.CompressionLevel]::Optimal)
    $writer = [System.IO.StreamWriter]::new(
        $manifestEntry.Open(),
        [System.Text.UTF8Encoding]::new($false)
    )
    try { $writer.Write($manifest) } finally { $writer.Dispose() }
} finally {
    $zip.Dispose()
    $fileStream.Dispose()
}

$zipRead = [System.IO.Compression.ZipFile]::OpenRead($archive)
try {
    $apkEntries = @($zipRead.Entries | Where-Object { $_.FullName -match '(?i)\.apk$' })
    $artifact = $zipRead.GetEntry('artifacts/runtimevulkan-android-debug.apk')
    $entryNames = @($zipRead.Entries | ForEach-Object FullName)
    if ($null -eq $artifact) { throw 'Archive missing latest APK artifact' }
    if ($apkEntries.Count -ne 1) { throw "Archive contains unexpected APK count: $($apkEntries.Count)" }
    if ($entryNames -notcontains 'docs/WORKSPACE-CHECKPOINT-2026-12-08.md') {
        throw 'Archive missing workspace checkpoint'
    }
    [pscustomobject]@{
        Archive = $archive
        Size = (Get-Item -LiteralPath $archive).Length
        Entries = $zipRead.Entries.Count
        APKEntry = $artifact.FullName
        APKBytes = $artifact.Length
        APKHash = $apkHash
        SourceFiles = $files.Count
    }
} finally {
    $zipRead.Dispose()
}

Get-FileHash -Algorithm SHA256 -LiteralPath $archive |
    Select-Object Algorithm, Hash, Path
