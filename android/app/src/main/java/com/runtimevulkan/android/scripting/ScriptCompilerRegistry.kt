package com.runtimevulkan.android.scripting

import com.runtimevulkan.android.model.ProjectScriptRuntime

enum class ScriptCompilerResolutionStatus {
    SKIPPED,
    READY,
    UNAVAILABLE,
}

data class ScriptCompilerResolution(
    val status: ScriptCompilerResolutionStatus,
    val adapter: ScriptCompilerAdapter? = null,
    val diagnostics: List<ScriptCompilerDiagnostic> = emptyList(),
)

/**
 * Owns the small, explicit registry between a project script-runtime choice and
 * a pinned compiler adapter. Runtime implementations are registered by the host;
 * this class does not discover or load arbitrary code.
 */
class ScriptCompilerRegistry(adapters: Iterable<ScriptCompilerAdapter> = emptyList()) {
    private val adaptersByRuntime = linkedMapOf<String, ScriptCompilerAdapter>()

    init {
        adapters.forEach(::register)
    }

    fun register(adapter: ScriptCompilerAdapter) {
        val runtimeId = adapter.descriptor.runtimeId.trim()
        require(runtimeId.isNotEmpty()) { "Compiler adapter runtimeId must not be blank." }
        check(adaptersByRuntime[runtimeId] == null) {
            "Compiler adapter runtimeId is already registered: $runtimeId"
        }
        adaptersByRuntime[runtimeId] = adapter
    }

    fun descriptors(): List<ScriptCompilerDescriptor> =
        adaptersByRuntime.values.map { it.descriptor }.sortedBy { it.runtimeId }

    fun resolve(projectRuntime: ProjectScriptRuntime): ScriptCompilerResolution =
        when (projectRuntime) {
            ProjectScriptRuntime.NONE -> ScriptCompilerResolution(
                status = ScriptCompilerResolutionStatus.SKIPPED,
                diagnostics = listOf(
                    ScriptCompilerDiagnostic(
                        severity = ScriptDiagnosticSeverity.INFO,
                        code = "SCRIPT_COMPILER_SKIPPED_NATIVE_ONLY",
                        phase = ScriptCompilerDiagnosticPhase.VALIDATION,
                        message = "The project uses the native-only script runtime; managed compilation is skipped.",
                    ),
                ),
            )

            ProjectScriptRuntime.MANAGED_ADAPTER -> resolveRuntimeId(projectRuntime.wireValue)
        }

    fun resolveRuntimeId(runtimeId: String): ScriptCompilerResolution {
        val adapter = adaptersByRuntime[runtimeId]
        return if (adapter != null) {
            ScriptCompilerResolution(
                status = ScriptCompilerResolutionStatus.READY,
                adapter = adapter,
            )
        } else {
            ScriptCompilerResolution(
                status = ScriptCompilerResolutionStatus.UNAVAILABLE,
                diagnostics = listOf(
                    ScriptCompilerDiagnostic(
                        severity = ScriptDiagnosticSeverity.ERROR,
                        code = "SCRIPT_COMPILER_UNAVAILABLE",
                        phase = ScriptCompilerDiagnosticPhase.VALIDATION,
                        message = "No pinned compiler adapter is installed for $runtimeId.",
                    ),
                ),
            )
        }
    }
}

object ScriptCompilerService {
    fun compile(
        registry: ScriptCompilerRegistry,
        projectRuntime: ProjectScriptRuntime,
        request: ScriptCompileRequest,
        cancellation: ScriptBuildCancellation = NoScriptBuildCancellation,
    ): ScriptCompileResult {
        val resolution = registry.resolve(projectRuntime)
        return when (resolution.status) {
            ScriptCompilerResolutionStatus.SKIPPED -> ScriptCompileResult(
                status = ScriptCompileStatus.SKIPPED,
                inputFingerprint = request.plan.inputFingerprint,
                diagnostics = resolution.diagnostics,
            )

            ScriptCompilerResolutionStatus.UNAVAILABLE -> ScriptCompileResult(
                status = ScriptCompileStatus.FAILED,
                inputFingerprint = request.plan.inputFingerprint,
                diagnostics = resolution.diagnostics,
            )

            ScriptCompilerResolutionStatus.READY -> ScriptCompilerRunner.run(
                adapter = checkNotNull(resolution.adapter),
                request = request,
                cancellation = cancellation,
            )
        }
    }
}
