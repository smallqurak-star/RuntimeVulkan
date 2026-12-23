package com.runtimevulkan.android.scripting

import com.runtimevulkan.android.model.ProjectScriptRuntime

enum class ScriptRuntimeStartupStatus {
    NATIVE_ONLY,
    UNAVAILABLE_TRUST_ROOT,
    UNAVAILABLE_PACKAGE,
    UNAVAILABLE_COMPILER,
    READY_METADATA_ONLY,
}

data class ScriptRuntimeStartupDecision(
    val status: ScriptRuntimeStartupStatus,
    val managedExecutionEnabled: Boolean,
    val diagnosticCode: String,
    val message: String,
)

/**
 * Startup gate for the future managed runtime. It only evaluates metadata and
 * never extracts, loads, compiles, or executes managed code.
 */
object ScriptRuntimeStartupPolicy {
    fun evaluate(
        projectRuntime: ProjectScriptRuntime,
        trustRoot: RuntimePackageTrustRootResolution,
        packageAvailable: Boolean,
        compilerAvailable: Boolean,
    ): ScriptRuntimeStartupDecision {
        if (projectRuntime == ProjectScriptRuntime.NONE) {
            return ScriptRuntimeStartupDecision(
                status = ScriptRuntimeStartupStatus.NATIVE_ONLY,
                managedExecutionEnabled = false,
                diagnosticCode = "SCRIPT_RUNTIME_NATIVE_ONLY",
                message = "The project selected the native-only runtime.",
            )
        }
        if (!trustRoot.usable) {
            return ScriptRuntimeStartupDecision(
                status = ScriptRuntimeStartupStatus.UNAVAILABLE_TRUST_ROOT,
                managedExecutionEnabled = false,
                diagnosticCode = "SCRIPT_RUNTIME_TRUST_ROOT_UNAVAILABLE",
                message = "Managed runtime startup is disabled until an APK-pinned trust root is configured.",
            )
        }
        if (!packageAvailable) {
            return ScriptRuntimeStartupDecision(
                status = ScriptRuntimeStartupStatus.UNAVAILABLE_PACKAGE,
                managedExecutionEnabled = false,
                diagnosticCode = "SCRIPT_RUNTIME_PACKAGE_UNAVAILABLE",
                message = "Managed runtime metadata is not available for this target.",
            )
        }
        if (!compilerAvailable) {
            return ScriptRuntimeStartupDecision(
                status = ScriptRuntimeStartupStatus.UNAVAILABLE_COMPILER,
                managedExecutionEnabled = false,
                diagnosticCode = "SCRIPT_RUNTIME_COMPILER_UNAVAILABLE",
                message = "No matching compiler adapter is registered.",
            )
        }
        return ScriptRuntimeStartupDecision(
            status = ScriptRuntimeStartupStatus.READY_METADATA_ONLY,
            managedExecutionEnabled = false,
            diagnosticCode = "SCRIPT_RUNTIME_METADATA_READY",
            message = "Runtime metadata is ready; managed execution remains disabled by policy.",
        )
    }
}
