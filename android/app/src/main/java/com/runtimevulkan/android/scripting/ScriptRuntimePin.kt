package com.runtimevulkan.android.scripting

/**
 * The first real managed-runtime target is pinned here before any package can
 * be marked available. The pin is identity only; it does not install a .NET
 * workload or load CoreCLR into this Kotlin/C++ application.
 */
data class ScriptRuntimePin(
    val runtimeId: String,
    val runtimeVersion: String,
    val compilerId: String,
    val compilerVersion: String,
    val targetFramework: String,
    val supportedAbis: Set<String>,
)

object ScriptRuntimePins {
    /** .NET SDK 11.0.101 reports host/runtime 11.0.1 in this build environment. */
    val dotnet11CoreClrAndroid = ScriptRuntimePin(
        runtimeId = "dotnet-coreclr-android",
        runtimeVersion = "11.0.1",
        compilerId = "dotnet-sdk",
        compilerVersion = "11.0.101",
        targetFramework = "net11.0-android",
        supportedAbis = setOf("arm64-v8a", "x86_64"),
    )

    fun artifactPath(pin: ScriptRuntimePin, abi: String): String {
        require(abi in pin.supportedAbis) { "Unsupported ABI for ${pin.runtimeId}: $abi" }
        return "runtime-packages/$abi/${pin.runtimeId}-${pin.runtimeVersion}.rvpackage"
    }
}

