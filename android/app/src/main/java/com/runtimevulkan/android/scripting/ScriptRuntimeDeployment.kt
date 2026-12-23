package com.runtimevulkan.android.scripting

import com.runtimevulkan.android.model.ProjectScriptRuntime

/**
 * Deployment target for a pinned script runtime package.
 *
 * The package is addressed by a safe relative path. The policy does not read,
 * extract, load, or execute that path; a later host owns those operations.
 */
data class ScriptRuntimeDeploymentTarget(
    val abi: String,
    val packageRoot: String = "runtime-packages",
) {
    init {
        require(abi.isNotBlank() && abi == abi.trim() && !abi.contains('/') && !abi.contains('\\') && !abi.contains(':')) {
            "Runtime package target ABI must be a single safe path segment."
        }
        require(packageRoot.isNotBlank() && packageRoot == packageRoot.trim()) {
            "Runtime package root must not be blank."
        }
        require(!packageRoot.startsWith('/') && !packageRoot.contains('\\') &&
            packageRoot.split('/').none { it.isBlank() || it == "." || it == ".." || it.contains(':') }) {
            "Runtime package root must be a safe relative path."
        }
    }
}

enum class ScriptRuntimeDeploymentStatus {
    NATIVE_ONLY,
    READY,
    UNAVAILABLE,
    INVALID_PACKAGE,
    COMPILER_UNAVAILABLE,
}

data class ScriptRuntimeDeploymentDiagnostic(
    val code: String,
    val message: String,
)

data class ScriptRuntimeDeploymentPlan(
    val status: ScriptRuntimeDeploymentStatus,
    val runtimeId: String? = null,
    val runtimeVersion: String? = null,
    val compilerId: String? = null,
    val compilerVersion: String? = null,
    val artifactRelativePath: String? = null,
    val artifactSha256: String? = null,
    val diagnostics: List<ScriptRuntimeDeploymentDiagnostic> = emptyList(),
)

/**
 * Resolves the project choice to one explicitly registered package and compiler.
 * There is no filesystem scan, dynamic library loading, or fallback to another
 * runtime. A managed project is ready only when both halves are pinned.
 */
class ScriptRuntimeDeploymentPolicy(
    private val expectedScriptAbiVersion: Int,
    private val target: ScriptRuntimeDeploymentTarget,
    private val pin: ScriptRuntimePin? = ScriptRuntimePins.dotnet11CoreClrAndroid,
) {
    fun resolve(
        projectRuntime: ProjectScriptRuntime,
        packages: ScriptRuntimePackageRegistry,
        compilers: ScriptCompilerRegistry,
    ): ScriptRuntimeDeploymentPlan = when (projectRuntime) {
        ProjectScriptRuntime.NONE -> ScriptRuntimeDeploymentPlan(
            status = ScriptRuntimeDeploymentStatus.NATIVE_ONLY,
            diagnostics = listOf(
                ScriptRuntimeDeploymentDiagnostic(
                    code = "SCRIPT_RUNTIME_NATIVE_ONLY",
                    message = "The project selected the native-only runtime; no managed package is required.",
                ),
            ),
        )

        ProjectScriptRuntime.MANAGED_ADAPTER -> {
            val runtimeId = pin?.runtimeId ?: projectRuntime.wireValue
            val descriptor = packages.find(runtimeId)
                ?: return ScriptRuntimeDeploymentPlan(
                    status = ScriptRuntimeDeploymentStatus.UNAVAILABLE,
                    runtimeId = runtimeId,
                    diagnostics = listOf(
                        ScriptRuntimeDeploymentDiagnostic(
                            code = "SCRIPT_RUNTIME_PACKAGE_UNAVAILABLE",
                            message = "No registered runtime package is available for $runtimeId.",
                        ),
                    ),
                )

            if (!descriptor.available) {
                return ScriptRuntimeDeploymentPlan(
                    status = ScriptRuntimeDeploymentStatus.UNAVAILABLE,
                    runtimeId = descriptor.runtimeId,
                    runtimeVersion = descriptor.runtimeVersion,
                    diagnostics = listOf(
                        ScriptRuntimeDeploymentDiagnostic(
                            code = "SCRIPT_RUNTIME_PACKAGE_DISABLED",
                            message = "The registered runtime package is not available on this build target.",
                        ),
                    ),
                )
            }

            if (descriptor.scriptAbiVersion != expectedScriptAbiVersion) {
                return ScriptRuntimeDeploymentPlan(
                    status = ScriptRuntimeDeploymentStatus.INVALID_PACKAGE,
                    runtimeId = descriptor.runtimeId,
                    runtimeVersion = descriptor.runtimeVersion,
                    diagnostics = listOf(
                        ScriptRuntimeDeploymentDiagnostic(
                            code = "SCRIPT_RUNTIME_ABI_MISMATCH",
                            message = "Runtime package script ABI ${descriptor.scriptAbiVersion} does not match expected ABI $expectedScriptAbiVersion.",
                        ),
                    ),
                )
            }

            if (pin != null && (
                    descriptor.runtimeId != pin.runtimeId ||
                        descriptor.runtimeVersion != pin.runtimeVersion ||
                        descriptor.compilerId != pin.compilerId ||
                        descriptor.compilerVersion != pin.compilerVersion
                    )
            ) {
                return ScriptRuntimeDeploymentPlan(
                    status = ScriptRuntimeDeploymentStatus.INVALID_PACKAGE,
                    runtimeId = descriptor.runtimeId,
                    runtimeVersion = descriptor.runtimeVersion,
                    compilerId = descriptor.compilerId,
                    compilerVersion = descriptor.compilerVersion,
                    artifactRelativePath = descriptor.artifactRelativePath,
                    artifactSha256 = descriptor.artifactSha256,
                    diagnostics = listOf(
                        ScriptRuntimeDeploymentDiagnostic(
                            code = "SCRIPT_RUNTIME_PIN_MISMATCH",
                            message = "Runtime package identity does not match the pinned ${pin.runtimeId}@${pin.runtimeVersion} and ${pin.compilerId}@${pin.compilerVersion} target.",
                        ),
                    ),
                )
            }

            if (!isTargetPath(descriptor.artifactRelativePath)) {
                return ScriptRuntimeDeploymentPlan(
                    status = ScriptRuntimeDeploymentStatus.INVALID_PACKAGE,
                    runtimeId = descriptor.runtimeId,
                    runtimeVersion = descriptor.runtimeVersion,
                    artifactRelativePath = descriptor.artifactRelativePath,
                    diagnostics = listOf(
                        ScriptRuntimeDeploymentDiagnostic(
                            code = "SCRIPT_RUNTIME_TARGET_MISMATCH",
                            message = "Runtime package artifact must be under ${target.packageRoot}/${target.abi}/.",
                        ),
                    ),
                )
            }

            val compiler = compilers.resolveRuntimeId(descriptor.runtimeId)
            if (compiler.status != ScriptCompilerResolutionStatus.READY) {
                return ScriptRuntimeDeploymentPlan(
                    status = ScriptRuntimeDeploymentStatus.COMPILER_UNAVAILABLE,
                    runtimeId = descriptor.runtimeId,
                    runtimeVersion = descriptor.runtimeVersion,
                    compilerId = descriptor.compilerId,
                    compilerVersion = descriptor.compilerVersion,
                    artifactRelativePath = descriptor.artifactRelativePath,
                    artifactSha256 = descriptor.artifactSha256,
                    diagnostics = listOf(
                        ScriptRuntimeDeploymentDiagnostic(
                            code = "SCRIPT_RUNTIME_COMPILER_UNAVAILABLE",
                            message = "The runtime package is present, but no matching pinned compiler adapter is registered.",
                        ),
                    ),
                )
            }

            val compilerDescriptor = checkNotNull(compiler.adapter).descriptor
            if (compilerDescriptor.runtimeId != descriptor.runtimeId) {
                return ScriptRuntimeDeploymentPlan(
                    status = ScriptRuntimeDeploymentStatus.INVALID_PACKAGE,
                    runtimeId = descriptor.runtimeId,
                    runtimeVersion = descriptor.runtimeVersion,
                    compilerId = descriptor.compilerId,
                    compilerVersion = descriptor.compilerVersion,
                    artifactRelativePath = descriptor.artifactRelativePath,
                    artifactSha256 = descriptor.artifactSha256,
                    diagnostics = listOf(
                        ScriptRuntimeDeploymentDiagnostic(
                            code = "SCRIPT_RUNTIME_COMPILER_ID_MISMATCH",
                            message = "Registered compiler adapter runtime ID does not match the package runtime ID.",
                        ),
                    ),
                )
            }
            if (compilerDescriptor.id != descriptor.compilerId ||
                compilerDescriptor.version != descriptor.compilerVersion
            ) {
                return ScriptRuntimeDeploymentPlan(
                    status = ScriptRuntimeDeploymentStatus.INVALID_PACKAGE,
                    runtimeId = descriptor.runtimeId,
                    runtimeVersion = descriptor.runtimeVersion,
                    compilerId = descriptor.compilerId,
                    compilerVersion = descriptor.compilerVersion,
                    artifactRelativePath = descriptor.artifactRelativePath,
                    artifactSha256 = descriptor.artifactSha256,
                    diagnostics = listOf(
                        ScriptRuntimeDeploymentDiagnostic(
                            code = "SCRIPT_RUNTIME_COMPILER_VERSION_MISMATCH",
                            message = "Registered compiler ${compilerDescriptor.id}@${compilerDescriptor.version} does not match package compiler ${descriptor.compilerId}@${descriptor.compilerVersion}.",
                        ),
                    ),
                )
            }

            // The generic registry checks package/compiler identity above. The
            // production policy adds the final target-specific pin, including
            // the Android ABI. Keep this boundary after the legacy checks so
            // existing package/compiler diagnostics remain actionable.
            if (pin != null) {
                val production = ScriptCompilerProductionPolicy(pin, target.abi).resolve(
                    projectRuntime = ProjectScriptRuntime.MANAGED_ADAPTER,
                    registry = compilers,
                )
                if (production.status != ScriptCompilerResolutionStatus.READY) {
                    val expectedTarget = "android-${target.abi}"
                    val diagnosticCode = if (compilerDescriptor.target != expectedTarget) {
                        "SCRIPT_RUNTIME_COMPILER_TARGET_MISMATCH"
                    } else {
                        "SCRIPT_RUNTIME_COMPILER_PIN_MISMATCH"
                    }
                    return ScriptRuntimeDeploymentPlan(
                        status = ScriptRuntimeDeploymentStatus.INVALID_PACKAGE,
                        runtimeId = descriptor.runtimeId,
                        runtimeVersion = descriptor.runtimeVersion,
                        compilerId = descriptor.compilerId,
                        compilerVersion = descriptor.compilerVersion,
                        artifactRelativePath = descriptor.artifactRelativePath,
                        artifactSha256 = descriptor.artifactSha256,
                        diagnostics = listOf(
                            ScriptRuntimeDeploymentDiagnostic(
                                code = diagnosticCode,
                                message = production.diagnostics.firstOrNull()?.message
                                    ?: "Registered production compiler adapter does not match the pinned target.",
                            ),
                        ),
                    )
                }
            }

            ScriptRuntimeDeploymentPlan(
                status = ScriptRuntimeDeploymentStatus.READY,
                runtimeId = descriptor.runtimeId,
                runtimeVersion = descriptor.runtimeVersion,
                compilerId = descriptor.compilerId,
                compilerVersion = descriptor.compilerVersion,
                artifactRelativePath = descriptor.artifactRelativePath,
                artifactSha256 = descriptor.artifactSha256,
            )
        }
    }

    private fun isTargetPath(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        val prefix = "${target.packageRoot}/${target.abi}/"
        return normalized.startsWith(prefix) &&
            normalized.substring(prefix.length).split('/').none { it.isBlank() || it == "." || it == ".." }
    }
}
