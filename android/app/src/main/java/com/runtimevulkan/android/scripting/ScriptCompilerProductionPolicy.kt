package com.runtimevulkan.android.scripting

import com.runtimevulkan.android.model.ProjectScriptRuntime

/**
 * Resolves the compiler adapter that is allowed to participate in a production
 * managed-script build.
 *
 * [ScriptCompilerRegistry] is intentionally generic: it can hold adapters for
 * editor experiments and test projects. A production build must be stricter.
 * This policy binds the project choice to one [ScriptRuntimePin], one Android
 * target, and one target framework. It never discovers adapters or loads code.
 */
class ScriptCompilerProductionPolicy(
    private val pin: ScriptRuntimePin = ScriptRuntimePins.dotnet11CoreClrAndroid,
    private val targetAbi: String,
) {
    private val expectedTarget = "android-$targetAbi"

    init {
        require(targetAbi in pin.supportedAbis) {
            "Compiler target ABI is not supported by ${pin.runtimeId}: $targetAbi"
        }
    }

    /**
     * Resolves only the adapter whose runtime identity is pinned for this
     * production target. The generic managed wire value ("managed-adapter") is
     * deliberately not used as a compiler identity.
     */
    fun resolve(
        projectRuntime: ProjectScriptRuntime,
        registry: ScriptCompilerRegistry,
    ): ScriptCompilerResolution {
        if (projectRuntime == ProjectScriptRuntime.NONE) {
            return ScriptCompilerResolution(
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
        }

        val registered = registry.resolveRuntimeId(pin.runtimeId)
        if (registered.status != ScriptCompilerResolutionStatus.READY) {
            return ScriptCompilerResolution(
                status = ScriptCompilerResolutionStatus.UNAVAILABLE,
                diagnostics = listOf(
                    ScriptCompilerDiagnostic(
                        severity = ScriptDiagnosticSeverity.ERROR,
                        code = "SCRIPT_COMPILER_PRODUCTION_UNAVAILABLE",
                        phase = ScriptCompilerDiagnosticPhase.VALIDATION,
                        message = "No production compiler adapter is registered for ${pin.runtimeId}@${pin.runtimeVersion}.",
                    ),
                ),
            )
        }

        val adapter = checkNotNull(registered.adapter)
        val descriptor = adapter.descriptor
        val mismatch = when {
            descriptor.runtimeId != pin.runtimeId ->
                "Compiler runtime ID ${descriptor.runtimeId} does not match pinned runtime ${pin.runtimeId}."
            descriptor.id != pin.compilerId ->
                "Compiler ID ${descriptor.id} does not match pinned compiler ${pin.compilerId}."
            descriptor.version != pin.compilerVersion ->
                "Compiler version ${descriptor.version} does not match pinned version ${pin.compilerVersion}."
            descriptor.target != expectedTarget ->
                "Compiler target ${descriptor.target} does not match expected target $expectedTarget."
            else -> null
        }

        return if (mismatch == null) {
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
                        code = "SCRIPT_COMPILER_PRODUCTION_PIN_MISMATCH",
                        phase = ScriptCompilerDiagnosticPhase.VALIDATION,
                        message = mismatch,
                    ),
                ),
            )
        }
    }

    /**
     * Compiles through the production resolution boundary. A matching adapter
     * is still required to implement the actual compiler; this method only
     * admits requests that carry the pinned target framework.
     */
    fun compile(
        projectRuntime: ProjectScriptRuntime,
        registry: ScriptCompilerRegistry,
        request: ScriptCompileRequest,
        cancellation: ScriptBuildCancellation = NoScriptBuildCancellation,
    ): ScriptCompileResult {
        val resolution = resolve(projectRuntime, registry)
        if (resolution.status == ScriptCompilerResolutionStatus.SKIPPED) {
            return ScriptCompileResult(
                status = ScriptCompileStatus.SKIPPED,
                inputFingerprint = request.plan.inputFingerprint,
                diagnostics = resolution.diagnostics,
            )
        }
        if (resolution.status != ScriptCompilerResolutionStatus.READY) {
            return ScriptCompileResult(
                status = ScriptCompileStatus.FAILED,
                inputFingerprint = request.plan.inputFingerprint,
                diagnostics = resolution.diagnostics,
            )
        }
        if (request.targetFramework != pin.targetFramework) {
            return ScriptCompileResult(
                status = ScriptCompileStatus.FAILED,
                inputFingerprint = request.plan.inputFingerprint,
                diagnostics = listOf(
                    ScriptCompilerDiagnostic(
                        severity = ScriptDiagnosticSeverity.ERROR,
                        code = "SCRIPT_COMPILER_TARGET_FRAMEWORK_MISMATCH",
                        phase = ScriptCompilerDiagnosticPhase.VALIDATION,
                        message = "Compiler request target framework ${request.targetFramework} does not match pinned framework ${pin.targetFramework}.",
                    ),
                ),
            )
        }
        return ScriptCompilerRunner.run(
            adapter = checkNotNull(resolution.adapter),
            request = request,
            cancellation = cancellation,
        )
    }
}
