$ErrorActionPreference = "Stop"

Push-Location $PSScriptRoot
try {
    $sdkVersion = (& dotnet --version).Trim()
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to resolve the SDK selected by global.json."
    }
    if ($sdkVersion -ne "11.0.101") {
        throw "Expected SDK 11.0.101 from global.json, found $sdkVersion."
    }

    $projectOutput = & dotnet msbuild .\RuntimeSmoke.csproj `
        "-getProperty:TargetFramework,RuntimeIdentifiers,PublishAot,PublishReadyToRun"
    if ($LASTEXITCODE -ne 0) {
        throw "MSBuild could not read the smoke project properties."
    }
    $project = ($projectOutput -join [Environment]::NewLine) | ConvertFrom-Json
    $properties = $project.Properties

    $expected = @{
        TargetFramework = "net11.0-android"
        RuntimeIdentifiers = "android-arm64;android-x64"
        PublishAot = "false"
        PublishReadyToRun = "false"
    }
    foreach ($name in $expected.Keys) {
        if ($properties.$name -ne $expected[$name]) {
            throw "Unexpected $name value: '$($properties.$name)' (expected '$($expected[$name])')."
        }
    }

    "Passed 5 offline .NET project contract checks. No restore or publish was run."
}
finally {
    Pop-Location
}
