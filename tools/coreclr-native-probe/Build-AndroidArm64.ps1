$ErrorActionPreference = "Stop"

$sdkRoot = if ($env:ANDROID_SDK_ROOT) {
    $env:ANDROID_SDK_ROOT
} elseif ($env:ANDROID_HOME) {
    $env:ANDROID_HOME
} else {
    Join-Path $env:LOCALAPPDATA "Android\Sdk"
}
$ndkRoot = Join-Path $sdkRoot "ndk\30.0.16248370"
$cmakeRoot = Join-Path $sdkRoot "cmake\3.22.1\bin"
$cmake = Join-Path $cmakeRoot "cmake.exe"
$ninja = Join-Path $cmakeRoot "ninja.exe"
$toolchain = Join-Path $ndkRoot "build\cmake\android.toolchain.cmake"
$buildDirectory = Join-Path $PSScriptRoot "build\android-arm64"

foreach ($path in @($cmake, $ninja, $toolchain)) {
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
        throw "Required local Android build file is missing: $path"
    }
}

& $cmake -S $PSScriptRoot -B $buildDirectory -G Ninja `
    "-DCMAKE_MAKE_PROGRAM=$ninja" `
    "-DCMAKE_TOOLCHAIN_FILE=$toolchain" `
    -DANDROID_ABI=arm64-v8a `
    -DANDROID_PLATFORM=android-31 `
    -DCMAKE_BUILD_TYPE=Release
if ($LASTEXITCODE -ne 0) { throw "CMake configure failed with exit code $LASTEXITCODE." }

& $cmake --build $buildDirectory --config Release
if ($LASTEXITCODE -ne 0) { throw "Native probe build failed with exit code $LASTEXITCODE." }

$output = Join-Path $buildDirectory "coreclr_native_probe"
if (-not (Test-Path -LiteralPath $output -PathType Leaf)) {
    throw "Expected probe output was not produced: $output"
}
Write-Output $output

$hostOutput = Join-Path $buildDirectory "coreclr_managed_host_probe"
if (-not (Test-Path -LiteralPath $hostOutput -PathType Leaf)) {
    throw "Expected managed host probe output was not produced: $hostOutput"
}
Write-Output $hostOutput
