param(
    [Parameter(Mandatory = $true)]
    [string]$ApkPath,
    [Parameter(Mandatory = $true)]
    [ValidateSet("android-arm64", "android-x64")]
    [string]$Rid
)

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.IO.Compression.FileSystem

$abi = switch ($Rid) {
    "android-arm64" { "arm64-v8a" }
    "android-x64" { "x86_64" }
}
$resolvedApk = (Resolve-Path -LiteralPath $ApkPath).Path
$archive = [System.IO.Compression.ZipFile]::OpenRead($resolvedApk)
try {
    $requiredLibraries = @(
        "libcoreclr.so",
        "libclrjit.so",
        "libmonodroid.so"
    )

    foreach ($library in $requiredLibraries) {
        $entryName = "lib/$abi/$library"
        $entry = $archive.GetEntry($entryName)
        if ($null -eq $entry) {
            throw "Missing expected CoreCLR library: $entryName"
        }

        $sha256 = [System.Security.Cryptography.SHA256]::Create()
        try {
            $stream = $entry.Open()
            try {
                $hash = [System.BitConverter]::ToString($sha256.ComputeHash($stream)).Replace("-", "").ToLowerInvariant()
            }
            finally {
                $stream.Dispose()
            }
        }
        finally {
            $sha256.Dispose()
        }

        "{0} {1}" -f $hash, $entryName
    }

    $assemblyPayloads = @(
        "lib/$abi/libassembly-store.so",
        "lib/$abi/libassemblies.$abi.so"
    )
    $assemblyPayload = $assemblyPayloads |
        ForEach-Object { $archive.GetEntry($_) } |
        Where-Object { $null -ne $_ } |
        Select-Object -First 1
    if ($null -eq $assemblyPayload) {
        throw "Missing CoreCLR assembly payload for $abi. Checked: $($assemblyPayloads -join ', ')"
    }

    $sha256 = [System.Security.Cryptography.SHA256]::Create()
    try {
        $stream = $assemblyPayload.Open()
        try {
            $hash = [System.BitConverter]::ToString($sha256.ComputeHash($stream)).Replace("-", "").ToLowerInvariant()
        }
        finally {
            $stream.Dispose()
        }
    }
    finally {
        $sha256.Dispose()
    }

    "{0} {1}" -f $hash, $assemblyPayload.FullName
}
finally {
    $archive.Dispose()
}
