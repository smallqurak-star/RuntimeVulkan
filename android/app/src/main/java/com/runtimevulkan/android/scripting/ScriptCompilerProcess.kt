package com.runtimevulkan.android.scripting

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

data class ScriptCompilerProcessLimits(
    val timeoutMillis: Long = 120_000,
    val maxStdoutBytes: Int = 64 * 1024,
    val maxStderrBytes: Int = 128 * 1024,
    val pollMillis: Long = 25,
) {
    init {
        require(timeoutMillis in 1..86_400_000) { "Compiler process timeout is out of range." }
        require(maxStdoutBytes in 1..4 * 1024 * 1024) { "Compiler stdout limit is out of range." }
        require(maxStderrBytes in 1..4 * 1024 * 1024) { "Compiler stderr limit is out of range." }
        require(pollMillis in 1..1_000) { "Compiler process poll interval is out of range." }
    }
}

data class ScriptCompilerProcessSpec(
    val executable: File,
    val arguments: List<String>,
    val workingDirectory: File,
    val environment: Map<String, String> = emptyMap(),
    val limits: ScriptCompilerProcessLimits = ScriptCompilerProcessLimits(),
) {
    init {
        require(executable.isAbsolute) { "Compiler executable must be an absolute path." }
        require(executable.path == executable.canonicalFile.path) {
            "Compiler executable must not resolve through a path alias: ${executable.path}"
        }
        require(executable.isFile) { "Compiler executable does not exist: ${executable.path}" }
        require(workingDirectory.isDirectory) {
            "Compiler working directory is not a directory: ${workingDirectory.path}"
        }
        require(arguments.size <= 128) { "Compiler process argument count is too large." }
        require(arguments.all { it.isNotEmpty() && !it.contains('\u0000') && it.length <= 8 * 1024 }) {
            "Compiler process contains an invalid argument."
        }
        require(environment.size <= 64 && environment.keys.all { it.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) }) {
            "Compiler process environment contains an invalid key."
        }
        require(environment.values.all { !it.contains('\u0000') && it.length <= 16 * 1024 }) {
            "Compiler process environment contains an invalid value."
        }
    }
}

object ScriptCompilerProcessSpecBuilder {
    fun forRequest(
        executable: File,
        request: ScriptCompileRequest,
        transaction: ScriptOutputTransaction,
        additionalArguments: List<String> = emptyList(),
        limits: ScriptCompilerProcessLimits = ScriptCompilerProcessLimits(),
    ): ScriptCompilerProcessSpec {
        val projectRoot = request.projectRoot.canonicalFile
        val staging = transaction.stagingDirectory.canonicalFile
        val args = buildList {
            addAll(additionalArguments)
            add("--project-root")
            add(projectRoot.path)
            add("--output-directory")
            add(staging.path)
            add("--target-framework")
            add(request.targetFramework)
            add("--engine-api-version")
            add(request.engineApiVersion.toString())
            add("--input-fingerprint")
            add(request.plan.inputFingerprint.orEmpty())
        }
        return ScriptCompilerProcessSpec(
            executable = executable.canonicalFile,
            arguments = args,
            workingDirectory = projectRoot,
            limits = limits,
        )
    }
}

interface ScriptCompilerProcess {
    val stdout: InputStream
    val stderr: InputStream
    fun waitFor(timeoutMillis: Long): Boolean
    val exitCode: Int
    fun destroy()
    fun destroyForcibly()
}

fun interface ScriptCompilerProcessFactory {
    fun start(spec: ScriptCompilerProcessSpec): ScriptCompilerProcess
}

private object DefaultScriptCompilerProcessFactory : ScriptCompilerProcessFactory {
    override fun start(spec: ScriptCompilerProcessSpec): ScriptCompilerProcess {
        val process = ProcessBuilder(listOf(spec.executable.path) + spec.arguments)
            .directory(spec.workingDirectory)
            .redirectErrorStream(false)
            .apply { environment().putAll(spec.environment) }
            .start()
        return object : ScriptCompilerProcess {
            override val stdout: InputStream = process.inputStream
            override val stderr: InputStream = process.errorStream

            override fun waitFor(timeoutMillis: Long): Boolean =
                process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)

            override val exitCode: Int
                get() = process.exitValue()

            override fun destroy() = process.destroy()

            override fun destroyForcibly() {
                process.destroyForcibly()
            }
        }
    }
}

/**
 * Explicit process-backed compiler adapter. It is not registered by the app
 * startup path; a future host must provide an already-reviewed executable and
 * an exact descriptor through ScriptCompilerProductionPolicy.
 */
class ScriptCompilerProcessAdapter(
    override val descriptor: ScriptCompilerDescriptor,
    private val executable: File,
    private val additionalArguments: List<String> = emptyList(),
    private val expectedArtifacts: List<String>,
    private val limits: ScriptCompilerProcessLimits = ScriptCompilerProcessLimits(),
    private val processFactory: ScriptCompilerProcessFactory = DefaultScriptCompilerProcessFactory,
) : ScriptCompilerAdapter {
    init {
        require(expectedArtifacts.isNotEmpty()) { "A process compiler must declare expected artifacts." }
        require(expectedArtifacts.distinct().size == expectedArtifacts.size) {
            "A process compiler must not declare duplicate artifacts."
        }
    }

    override fun compile(
        request: ScriptCompileRequest,
        transaction: ScriptOutputTransaction,
        cancellation: ScriptBuildCancellation,
    ): ScriptCompileResult {
        val fingerprint = request.plan.inputFingerprint
        if (request.plan.status != ScriptBuildStatus.SUCCEEDED || fingerprint.isNullOrBlank()) {
            return failure(
                code = "SCRIPT_COMPILER_PROCESS_PLAN_INVALID",
                phase = ScriptCompilerDiagnosticPhase.VALIDATION,
                message = "An external compiler process requires a successful build plan.",
                inputFingerprint = fingerprint,
            )
        }

        val spec = try {
            ScriptCompilerProcessSpecBuilder.forRequest(
                executable = executable,
                request = request,
                transaction = transaction,
                additionalArguments = additionalArguments,
                limits = limits,
            )
        } catch (error: IllegalArgumentException) {
            return failure(
                code = "SCRIPT_COMPILER_PROCESS_SPEC_INVALID",
                phase = ScriptCompilerDiagnosticPhase.VALIDATION,
                message = error.message ?: "Compiler process specification is invalid.",
                inputFingerprint = fingerprint,
            )
        }

        val process = try {
            processFactory.start(spec)
        } catch (error: Exception) {
            return failure(
                code = "SCRIPT_COMPILER_PROCESS_START_FAILED",
                phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                message = error.message ?: "Compiler process could not be started.",
                inputFingerprint = fingerprint,
            )
        }

        val executor = Executors.newFixedThreadPool(2)
        val stdout = executor.submit(CallableCapture(process.stdout, limits.maxStdoutBytes))
        val stderr = executor.submit(CallableCapture(process.stderr, limits.maxStderrBytes))
        try {
            val startedAt = System.nanoTime()
            while (!process.waitFor(limits.pollMillis)) {
                if (cancellation.isCancelled) {
                    process.destroy()
                    process.destroyForcibly()
                    return ScriptCompileResult(
                        status = ScriptCompileStatus.CANCELLED,
                        inputFingerprint = fingerprint,
                        diagnostics = listOf(
                            ScriptCompilerDiagnostic(
                                severity = ScriptDiagnosticSeverity.INFO,
                                code = "SCRIPT_COMPILER_PROCESS_CANCELLED",
                                phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                                message = "Compiler process was cancelled before publication.",
                            ),
                        ),
                    )
                }
                val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
                if (elapsedMillis >= limits.timeoutMillis) {
                    process.destroy()
                    process.destroyForcibly()
                    return failure(
                        code = "SCRIPT_COMPILER_PROCESS_TIMEOUT",
                        phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                        message = "Compiler process exceeded ${limits.timeoutMillis} ms.",
                        inputFingerprint = fingerprint,
                    )
                }
            }

            val out = stdout.get(limits.timeoutMillis, TimeUnit.MILLISECONDS)
            val err = stderr.get(limits.timeoutMillis, TimeUnit.MILLISECONDS)
            if (out.overflowed || err.overflowed) {
                return failure(
                    code = "SCRIPT_COMPILER_PROCESS_OUTPUT_LIMIT",
                    phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                    message = "Compiler process output exceeded the configured byte limit.",
                    inputFingerprint = fingerprint,
                )
            }
            if (process.exitCode != 0) {
                val detail = err.text.ifBlank { out.text }.take(4_096)
                return failure(
                    code = "SCRIPT_COMPILER_PROCESS_FAILED",
                    phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                    message = "Compiler process exited with ${process.exitCode}${if (detail.isBlank()) "." else ": $detail"}",
                    inputFingerprint = fingerprint,
                )
            }

            val artifacts = try {
                expectedArtifacts.map { transaction.registerArtifact(it) }
            } catch (error: IllegalArgumentException) {
                return failure(
                    code = "SCRIPT_COMPILER_PROCESS_OUTPUT_MISSING",
                    phase = ScriptCompilerDiagnosticPhase.OUTPUT_COMMIT,
                    message = error.message ?: "Compiler process did not produce the expected artifacts.",
                    inputFingerprint = fingerprint,
                )
            }
            return ScriptCompileResult(
                status = ScriptCompileStatus.SUCCEEDED,
                inputFingerprint = fingerprint,
                output = ScriptCompilerOutput(fingerprint, artifacts),
            )
        } catch (_: CancellationException) {
            process.destroy()
            process.destroyForcibly()
            return ScriptCompileResult(
                status = ScriptCompileStatus.CANCELLED,
                inputFingerprint = fingerprint,
                diagnostics = listOf(
                    ScriptCompilerDiagnostic(
                        severity = ScriptDiagnosticSeverity.INFO,
                        code = "SCRIPT_COMPILER_PROCESS_CANCELLED",
                        phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                        message = "Compiler process was cancelled before publication.",
                    ),
                ),
            )
        } catch (error: Exception) {
            process.destroy()
            process.destroyForcibly()
            return failure(
                code = "SCRIPT_COMPILER_PROCESS_CAPTURE_FAILED",
                phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                message = error.message ?: "Compiler process output could not be captured.",
                inputFingerprint = fingerprint,
            )
        } finally {
            executor.shutdownNow()
        }
    }

    private fun failure(
        code: String,
        phase: ScriptCompilerDiagnosticPhase,
        message: String,
        inputFingerprint: String?,
    ) = ScriptCompileResult(
        status = ScriptCompileStatus.FAILED,
        inputFingerprint = inputFingerprint,
        diagnostics = listOf(
            ScriptCompilerDiagnostic(
                severity = ScriptDiagnosticSeverity.ERROR,
                code = code,
                phase = phase,
                message = message,
            ),
        ),
    )

    private class CallableCapture(
        private val input: InputStream,
        private val maxBytes: Int,
    ) : java.util.concurrent.Callable<CaptureResult> {
        override fun call(): CaptureResult {
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            input.use {
                while (true) {
                    val count = it.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxBytes) return CaptureResult("", true)
                    bytes.write(buffer, 0, count)
                }
            }
            return CaptureResult(bytes.toString(StandardCharsets.UTF_8.name()), false)
        }
    }

    private data class CaptureResult(val text: String, val overflowed: Boolean)
}
