$ErrorActionPreference = "Stop"

$project = Join-Path $PSScriptRoot "managed\CoreClrManagedProbe.csproj"
$config = Join-Path $PSScriptRoot "NuGet.Config"
$roslynDirectory = Join-Path $env:ProgramFiles "dotnet\sdk\11.0.101\Roslyn\bincore"
Add-Type -AssemblyName System.Reflection.Metadata
$pinnedRoslynHashes = @{
    "Microsoft.CodeAnalysis.dll" = "C42EE727F3830429B37503A5D35116316D7B189ECC17E807841F881CBD8C8332"
    "Microsoft.CodeAnalysis.CSharp.dll" = "A5E7128EA8D75B8091EE039F8487AF2D5AEFBE21992ACF6DC1BE6DE6385786A4"
}
foreach ($assembly in @("Microsoft.CodeAnalysis.dll", "Microsoft.CodeAnalysis.CSharp.dll")) {
    $assemblyPath = Join-Path $roslynDirectory $assembly
    if (-not (Test-Path -LiteralPath $assemblyPath -PathType Leaf)) {
        throw "Pinned local Roslyn assembly is missing: $assembly"
    }
    $actualHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $assemblyPath).Hash.ToUpperInvariant()
    if ($actualHash -ne $pinnedRoslynHashes[$assembly]) {
        throw "Pinned SDK 11 Roslyn hash mismatch: $assembly"
    }
    $stream = [System.IO.MemoryStream]::new([System.IO.File]::ReadAllBytes($assemblyPath))
    try {
        $pe = [System.Reflection.PortableExecutable.PEReader]::new($stream)
        $headers = $pe.PEHeaders
        $flags = $headers.CorHeader.Flags
        if ($headers.CoffHeader.Machine -ne [System.Reflection.PortableExecutable.Machine]::Amd64 -or
            $headers.PEHeader.Magic -ne [System.Reflection.PortableExecutable.PEMagic]::PE32Plus -or
            ($flags -band [System.Reflection.PortableExecutable.CorFlags]::ILOnly) -ne 0
        ) {
            throw "Pinned SDK 11 Roslyn PE shape changed; review the Android probe gate: $assembly"
        }
        Write-Output "Diagnostic-only Windows x64/R2R Roslyn input: $assembly"
    } finally {
        $stream.Dispose()
    }
}

& dotnet restore $project --configfile $config
if ($LASTEXITCODE -ne 0) { throw "Offline managed probe restore failed with exit code $LASTEXITCODE." }

& dotnet build $project --configuration Release --no-restore --nologo
if ($LASTEXITCODE -ne 0) { throw "Managed probe build failed with exit code $LASTEXITCODE." }

$output = Join-Path $PSScriptRoot "managed\bin\Release\net11.0"
foreach ($file in @(
        "CoreClrManagedProbe.dll",
        "CoreClrManagedProbe.deps.json",
        "CoreClrManagedProbe.runtimeconfig.json",
        "Microsoft.CodeAnalysis.dll",
        "Microsoft.CodeAnalysis.CSharp.dll"
    )) {
    if (-not (Test-Path -LiteralPath (Join-Path $output $file) -PathType Leaf)) {
        throw "Expected managed output is missing: $file"
    }
}
Write-Output $output
