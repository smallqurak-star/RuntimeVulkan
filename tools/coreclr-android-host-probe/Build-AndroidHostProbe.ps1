$ErrorActionPreference = "Stop"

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
Write-Output $apk
