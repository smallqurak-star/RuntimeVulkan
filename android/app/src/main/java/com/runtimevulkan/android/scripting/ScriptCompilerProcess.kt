package com.runtimevulkan.android.scripting

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeoutException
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
        require(workingDirectory.path == workingDirectory.canonicalFile.path) {
            "Compiler working directory must be canonical: ${workingDirectory.path}"
        }
        require(arguments.size <= 128) { "Compiler process argument count is too large." }
        require(arguments.all { it.isNotEmpty() && !it.contains('\u0000') && it.length <= 8 * 1024 }) {
            "Compiler process contains an invalid argument."
        }
        require(environment.size <= ALLOWED_COMPILER_ENVIRONMENT_KEYS.size &&
            environment.keys.all { it in ALLOWED_COMPILER_ENVIRONMENT_KEYS }
        ) {
            "Compiler process environment contains a non-allowlisted key."
        }
        require(environment.values.all { !it.contains('\u0000') && it.length <= 16 * 1024 }) {
            "Compiler process environment contains an invalid value."
        }
    }

    companion object {
        private val ALLOWED_COMPILER_ENVIRONMENT_KEYS = setOf(
            "DOTNET_ROOT",
            "DOTNET_CLI_HOME",
            "HOME",
            "TMPDIR",
            "TEMP",
        )
    }
}

object ScriptCompilerProcessSpecBuilder {
    fun forRequest(
        executable: File,
        request: ScriptCompileRequest,
        transaction: ScriptOutputTransaction,
        additionalArguments: List<String> = emptyList(),
        environment: Map<String, String> = emptyMap(),
        limits: ScriptCompilerProcessLimits = ScriptCompilerProcessLimits(),
    ): ScriptCompilerProcessSpec {
        val reservedOptions = setOf(
            "--project-root",
            "--output-directory",
            "--target-framework",
            "--engine-api-version",
            "--input-fingerprint",
        )
        require(additionalArguments.none { it in reservedOptions }) {
            "Additional compiler arguments must not override reserved engine options."
        }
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
            executable = executable,
            arguments = args,
            workingDirectory = projectRoot,
            environment = environment,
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
            .apply {
                environment().clear()
                environment().putAll(spec.environment)
            }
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
    private val environment: Map<String, String> = emptyMap(),
    private val expectedArtifacts: List<String>,
    private val limits: ScriptCompilerProcessLimits = ScriptCompilerProcessLimits(),
    private val processFactory: ScriptCompilerProcessFactory = DefaultScriptCompilerProcessFactory,
) : ScriptCompilerAdapter {
    private val normalizedExpectedArtifacts = expectedArtifacts.map(::normalizeArtifactPath)

    init {
        require(expectedArtifacts.isNotEmpty()) { "A process compiler must declare expected artifacts." }
        require(expectedArtifacts.size <= 4_096) { "A process compiler declared too many artifacts." }
        require(normalizedExpectedArtifacts.distinct().size == normalizedExpectedArtifacts.size) {
            "A process compiler must not declare duplicate artifacts."
        }
    }

    override fun compile(
        request: ScriptCompileRequest,
        transaction: ScriptOutputTransaction,
        cancellation: ScriptBuildCancellation,
    ): ScriptCompileResult {
        val fingerprint = request.plan.inputFingerprint
        if (cancellation.isCancelled) return cancelled(fingerprint)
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
                environment = environment,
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
            if (cancellation.isCancelled) return cancelled(fingerprint)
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
            var exited = false
            while (!exited) {
                if (cancellation.isCancelled) {
                    process.destroy()
                    process.destroyForcibly()
                    return cancelled(fingerprint)
                }
                exited = process.waitFor(limits.pollMillis)
                val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
                if (!exited && elapsedMillis >= limits.timeoutMillis) {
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

            val out = awaitCapture(stdout, startedAt, cancellation, process)
            val err = awaitCapture(stderr, startedAt, cancellation, process)
            if (cancellation.isCancelled) return cancelled(fingerprint)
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

            val stagedFiles = try {
                listStagedFiles(transaction.stagingDirectory)
            } catch (error: IllegalArgumentException) {
                return failure(
                    code = "SCRIPT_COMPILER_PROCESS_OUTPUT_INVALID",
                    phase = ScriptCompilerDiagnosticPhase.OUTPUT_COMMIT,
                    message = error.message ?: "Compiler process produced an invalid staging tree.",
                    inputFingerprint = fingerprint,
                )
            }
            if (stagedFiles != normalizedExpectedArtifacts.sorted()) {
                return failure(
                    code = "SCRIPT_COMPILER_PROCESS_OUTPUT_SET_MISMATCH",
                    phase = ScriptCompilerDiagnosticPhase.OUTPUT_COMMIT,
                    message = "Compiler process output does not match the declared artifact set.",
                    inputFingerprint = fingerprint,
                )
            }

            val artifacts = try {
                normalizedExpectedArtifacts.map { transaction.registerArtifact(it) }
            } catch (error: IllegalArgumentException) {
                return failure(
                    code = "SCRIPT_COMPILER_PROCESS_OUTPUT_MISSING",
                    phase = ScriptCompilerDiagnosticPhase.OUTPUT_COMMIT,
                    message = error.message ?: "Compiler process did not produce the expected artifacts.",
                    inputFingerprint = fingerprint,
                )
            }
            if (cancellation.isCancelled) return cancelled(fingerprint)
            return ScriptCompileResult(
                status = ScriptCompileStatus.SUCCEEDED,
                inputFingerprint = fingerprint,
                output = ScriptCompilerOutput(fingerprint, artifacts),
            )
        } catch (_: CancellationException) {
            process.destroy()
            process.destroyForcibly()
            executor.shutdownNow()
            executor.awaitTermination(limits.pollMillis, TimeUnit.MILLISECONDS)
            return cancelled(fingerprint)
        } catch (_: TimeoutException) {
            process.destroy()
            process.destroyForcibly()
            executor.shutdownNow()
            return failure(
                code = "SCRIPT_COMPILER_PROCESS_TIMEOUT",
                phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                message = "Compiler process or its output streams exceeded ${limits.timeoutMillis} ms.",
                inputFingerprint = fingerprint,
            )
        } catch (error: Exception) {
            process.destroy()
            process.destroyForcibly()
            executor.shutdownNow()
            executor.awaitTermination(limits.pollMillis, TimeUnit.MILLISECONDS)
            return failure(
                code = "SCRIPT_COMPILER_PROCESS_CAPTURE_FAILED",
                phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                message = error.message ?: "Compiler process output could not be captured.",
                inputFingerprint = fingerprint,
            )
        } finally {
            try {
                process.stdout.close()
            } catch (_: Exception) {
            }
            try {
                process.stderr.close()
            } catch (_: Exception) {
            }
            executor.shutdownNow()
            try {
                executor.awaitTermination(limits.pollMillis, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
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

    private fun cancelled(inputFingerprint: String?) = ScriptCompileResult(
        status = ScriptCompileStatus.CANCELLED,
        inputFingerprint = inputFingerprint,
        diagnostics = listOf(
            ScriptCompilerDiagnostic(
                severity = ScriptDiagnosticSeverity.INFO,
                code = "SCRIPT_COMPILER_PROCESS_CANCELLED",
                phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                message = "Compiler process was cancelled before publication.",
            ),
        ),
    )

    private fun awaitCapture(
        future: Future<CaptureResult>,
        startedAt: Long,
        cancellation: ScriptBuildCancellation,
        process: ScriptCompilerProcess,
    ): CaptureResult {
        while (true) {
            if (cancellation.isCancelled) {
                process.destroy()
                process.destroyForcibly()
                throw CancellationException("compiler process cancelled")
            }
            val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
            val remainingMillis = limits.timeoutMillis - elapsedMillis
            if (remainingMillis <= 0) {
                process.destroy()
                process.destroyForcibly()
                throw TimeoutException("compiler process output timeout")
            }
            try {
                return future.get(minOf(limits.pollMillis, remainingMillis), TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                continue
            }
        }
    }

    private class CallableCapture(
        private val input: InputStream,
        private val maxBytes: Int,
    ) : java.util.concurrent.Callable<CaptureResult> {
        override fun call(): CaptureResult {
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0L
            var overflowed = false
            input.use {
                while (true) {
                    val count = it.read(buffer)
                    if (count < 0) break
                    total += count.toLong()
                    if (total <= maxBytes) {
                        bytes.write(buffer, 0, count)
                    } else {
                        overflowed = true
                    }
                }
            }
            return CaptureResult(bytes.toString(StandardCharsets.UTF_8.name()), overflowed)
        }
    }

    private data class CaptureResult(val text: String, val overflowed: Boolean)

    private fun listStagedFiles(stagingDirectory: File): List<String> {
        val root = stagingDirectory.canonicalFile.toPath()
        val files = mutableListOf<String>()
        Files.walk(root).use { paths ->
            paths.filter { it != root }.forEach { path ->
                require(!Files.isSymbolicLink(path)) {
                    "Compiler process created a symbolic link: ${root.relativize(path)}"
                }
                require(Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) ||
                    Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                ) {
                    "Compiler process created an unsupported output entry: ${root.relativize(path)}"
                }
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    files += root.relativize(path).toString().replace('\\', '/')
                }
            }
        }
        return files.sorted()
    }
}

private fun normalizeArtifactPath(path: String): String {
    val normalized = path.replace('\\', '/')
    require(normalized.isNotBlank() && !normalized.startsWith('/') && !normalized.contains(':')) {
        "Expected compiler artifact must be a safe relative path: $path"
    }
    require(normalized.split('/').none { it.isBlank() || it == "." || it == ".." }) {
        "Expected compiler artifact contains an unsafe path segment: $path"
    }
    return normalized
}
