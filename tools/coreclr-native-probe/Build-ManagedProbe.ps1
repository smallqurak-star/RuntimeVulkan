$ErrorActionPreference = "Stop"

$project = Join-Path $PSScriptRoot "managed\CoreClrManagedProbe.csproj"
$config = Join-Path $PSScriptRoot "NuGet.Config"

& dotnet restore $project --configfile $config
if ($LASTEXITCODE -ne 0) { throw "Offline managed probe restore failed with exit code $LASTEXITCODE." }

& dotnet build $project --configuration Release --no-restore --nologo
if ($LASTEXITCODE -ne 0) { throw "Managed probe build failed with exit code $LASTEXITCODE." }

$output = Join-Path $PSScriptRoot "managed\bin\Release\net11.0"
foreach ($file in @("CoreClrManagedProbe.dll", "CoreClrManagedProbe.deps.json", "CoreClrManagedProbe.runtimeconfig.json")) {
    if (-not (Test-Path -LiteralPath (Join-Path $output $file) -PathType Leaf)) {
        throw "Expected managed output is missing: $file"
    }
}
Write-Output $output
