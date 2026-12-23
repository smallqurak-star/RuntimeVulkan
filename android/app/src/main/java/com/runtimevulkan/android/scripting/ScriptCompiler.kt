package com.runtimevulkan.android.scripting

import java.io.File
import java.io.FileInputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException

enum class ScriptCompileStatus {
    SUCCEEDED,
    UP_TO_DATE,
    SKIPPED,
    CANCELLED,
    FAILED,
}

enum class ScriptCompilerDiagnosticPhase {
    VALIDATION,
    COMPILATION,
    OUTPUT_COMMIT,
}

data class ScriptCompilerDiagnostic(
    val severity: ScriptDiagnosticSeverity,
    val code: String,
    val phase: ScriptCompilerDiagnosticPhase,
    val relativePath: String? = null,
    val line: Int? = null,
    val column: Int? = null,
    val message: String,
)

data class ScriptCompilerDescriptor(
    val id: String,
    val version: String,
    val runtimeId: String,
    val target: String,
)

data class ScriptCompileRequest(
    val projectRoot: File,
    val outputDirectory: File,
    val plan: ScriptBuildPlan,
    val targetFramework: String = "netstandard2.1",
    val engineApiVersion: Int = 1,
)

data class ScriptCompilerArtifact(
    val relativePath: String,
    val byteCount: Long,
    val sha256: String,
)

data class ScriptCompilerOutput(
    val inputFingerprint: String,
    val artifacts: List<ScriptCompilerArtifact>,
)

data class ScriptCompileResult(
    val status: ScriptCompileStatus,
    val inputFingerprint: String? = null,
    val output: ScriptCompilerOutput? = null,
    val diagnostics: List<ScriptCompilerDiagnostic> = emptyList(),
    val committed: Boolean = false,
)

/**
 * Runtime-independent compiler seam. An adapter may only write into [transaction].
 * The runner owns commit/rollback and never exposes the final output directory to the adapter.
 */
interface ScriptCompilerAdapter {
    val descriptor: ScriptCompilerDescriptor

    fun compile(
        request: ScriptCompileRequest,
        transaction: ScriptOutputTransaction,
        cancellation: ScriptBuildCancellation = NoScriptBuildCancellation,
    ): ScriptCompileResult
}

/**
 * Stages compiler artifacts outside the published output directory.
 * A transaction is committed by swapping the complete directory, so readers see either
 * the previous complete output or the new complete output, never a partial assembly set.
 */
class ScriptOutputTransaction private constructor(
    val outputDirectory: File,
    val stagingDirectory: File,
    private val directoryMover: (File, File) -> Unit,
) : AutoCloseable {
    private enum class State { OPEN, COMMITTED, ROLLED_BACK }

    private var state = State.OPEN
    private val registeredArtifacts = linkedMapOf<String, ScriptCompilerArtifact>()

    fun artifactFile(relativePath: String): File {
        checkOpen()
        val normalized = normalizeRelativePath(relativePath)
        val file = File(stagingDirectory, normalized)
        val stagingRoot = stagingDirectory.canonicalFile
        val canonicalParent = file.parentFile?.canonicalFile ?: stagingRoot
        require(canonicalParent.path == stagingRoot.path || canonicalParent.path.startsWith(stagingRoot.path + File.separator)) {
            "Compiler artifact path escapes the staging directory: $relativePath"
        }
        canonicalParent.mkdirs()
        return file
    }

    fun registerArtifact(relativePath: String): ScriptCompilerArtifact {
        checkOpen()
        val normalized = normalizeRelativePath(relativePath)
        val file = artifactFile(normalized).canonicalFile
        val stagingRoot = stagingDirectory.canonicalFile
        require(file.path.startsWith(stagingRoot.path + File.separator)) {
            "Compiler artifact path escapes the staging directory: $relativePath"
        }
        require(file.isFile) { "Compiler artifact is not a file: $relativePath" }
        val artifact = ScriptCompilerArtifact(normalized, file.length(), sha256(file))
        registeredArtifacts[normalized] = artifact
        return artifact
    }

    fun registeredArtifacts(): List<ScriptCompilerArtifact> =
        registeredArtifacts.values.sortedBy { it.relativePath }

    fun commit(inputFingerprint: String): ScriptCompilerOutput {
        checkOpen()
        require(inputFingerprint.isNotBlank()) { "Compiler output requires an input fingerprint." }
        val output = outputDirectory.canonicalFile
        require(!output.exists() || output.isDirectory) { "Compiler output path is not a directory: ${output.path}" }
        val staging = stagingDirectory.canonicalFile
        require(staging.isDirectory) { "Compiler staging directory is missing: ${staging.path}" }

        val parent = output.parentFile ?: error("Compiler output directory has no parent: ${output.path}")
        parent.mkdirs()
        val backup = File(parent, ".${output.name}.backup-${UUID.randomUUID()}")
        val hadPreviousOutput = output.exists()
        try {
            if (hadPreviousOutput) {
                directoryMover(output, backup)
            }
            directoryMover(staging, output)
            state = State.COMMITTED
            if (backup.exists()) backup.deleteRecursively()
            return ScriptCompilerOutput(inputFingerprint, registeredArtifacts())
        } catch (error: Exception) {
            if (backup.exists()) {
                if (output.exists()) output.deleteRecursively()
                runCatching { directoryMover(backup, output) }
            } else if (!hadPreviousOutput) {
                output.deleteRecursively()
            }
            throw IllegalStateException("Compiler output commit failed: ${error.message}", error)
        } finally {
            if (staging.exists()) staging.deleteRecursively()
            if (backup.exists() && state == State.COMMITTED) backup.deleteRecursively()
        }
    }

    fun rollback() {
        if (state == State.OPEN) {
            state = State.ROLLED_BACK
            stagingDirectory.deleteRecursively()
        }
    }

    override fun close() {
        rollback()
    }

    private fun checkOpen() {
        check(state == State.OPEN) { "Compiler output transaction is no longer open." }
    }

    private fun normalizeRelativePath(relativePath: String): String {
        val normalized = relativePath.replace('\\', '/')
        require(normalized.isNotBlank() && !normalized.startsWith('/') && !normalized.contains(':')) {
            "Compiler artifact path must be relative: $relativePath"
        }
        val parts = normalized.split('/')
        require(parts.none { it.isBlank() || it == "." || it == ".." }) {
            "Compiler artifact path contains an unsafe segment: $relativePath"
        }
        return parts.joinToString("/")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    companion object {
        fun begin(outputDirectory: File): ScriptOutputTransaction =
            begin(outputDirectory, ::moveDirectoryAtomically)

        internal fun begin(
            outputDirectory: File,
            directoryMover: (File, File) -> Unit,
        ): ScriptOutputTransaction {
            val output = outputDirectory.absoluteFile
            val parent = output.parentFile ?: error("Compiler output directory has no parent: ${output.path}")
            parent.mkdirs()
            require(!output.exists() || output.isDirectory) { "Compiler output path is not a directory: ${output.path}" }
            val staging = File(parent, ".${output.name}.staging-${UUID.randomUUID()}")
            require(staging.mkdirs()) { "Unable to create compiler staging directory: ${staging.path}" }
            return ScriptOutputTransaction(output, staging, directoryMover)
        }
    }
}

private fun moveDirectoryAtomically(source: File, target: File) {
    try {
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(source.toPath(), target.toPath())
    }
}

object ScriptCompilerRunner {
    fun run(
        adapter: ScriptCompilerAdapter,
        request: ScriptCompileRequest,
        cancellation: ScriptBuildCancellation = NoScriptBuildCancellation,
    ): ScriptCompileResult {
        val plan = request.plan
        if (plan.status == ScriptBuildStatus.UP_TO_DATE) {
            return ScriptCompileResult(
                status = ScriptCompileStatus.UP_TO_DATE,
                inputFingerprint = plan.inputFingerprint,
            )
        }
        if (plan.status != ScriptBuildStatus.SUCCEEDED || plan.inputFingerprint.isNullOrBlank()) {
            return ScriptCompileResult(
                status = ScriptCompileStatus.FAILED,
                diagnostics = listOf(
                    ScriptCompilerDiagnostic(
                        severity = ScriptDiagnosticSeverity.ERROR,
                        code = "SCRIPT_COMPILE_PLAN_FAILED",
                        phase = ScriptCompilerDiagnosticPhase.VALIDATION,
                        message = "Compilation requires a successful script build plan.",
                    ),
                ),
            )
        }

        return try {
            cancellation.throwIfCancelled()
            ScriptOutputTransaction.begin(request.outputDirectory).use { transaction ->
                val adapterResult = adapter.compile(request, transaction, cancellation)
                cancellation.throwIfCancelled()
                if (adapterResult.status != ScriptCompileStatus.SUCCEEDED) {
                    transaction.rollback()
                    adapterResult.copy(committed = false, output = null)
                } else {
                    val output = transaction.commit(plan.inputFingerprint)
                    adapterResult.copy(
                        status = ScriptCompileStatus.SUCCEEDED,
                        inputFingerprint = plan.inputFingerprint,
                        output = output,
                        committed = true,
                    )
                }
            }
        } catch (_: CancellationException) {
            ScriptCompileResult(
                status = ScriptCompileStatus.CANCELLED,
                inputFingerprint = plan.inputFingerprint,
                diagnostics = listOf(
                    ScriptCompilerDiagnostic(
                        severity = ScriptDiagnosticSeverity.INFO,
                        code = "SCRIPT_COMPILE_CANCELLED",
                        phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                        message = "Script compilation was cancelled before publication.",
                    ),
                ),
            )
        } catch (error: IllegalArgumentException) {
            ScriptCompileResult(
                status = ScriptCompileStatus.FAILED,
                inputFingerprint = plan.inputFingerprint,
                diagnostics = listOf(
                    ScriptCompilerDiagnostic(
                        severity = ScriptDiagnosticSeverity.ERROR,
                        code = "SCRIPT_COMPILE_INVALID_OUTPUT",
                        phase = ScriptCompilerDiagnosticPhase.OUTPUT_COMMIT,
                        message = error.message ?: "Compiler output is invalid.",
                    ),
                ),
            )
        } catch (error: Exception) {
            ScriptCompileResult(
                status = ScriptCompileStatus.FAILED,
                inputFingerprint = plan.inputFingerprint,
                diagnostics = listOf(
                    ScriptCompilerDiagnostic(
                        severity = ScriptDiagnosticSeverity.ERROR,
                        code = "SCRIPT_COMPILE_FAILED",
                        phase = ScriptCompilerDiagnosticPhase.OUTPUT_COMMIT,
                        message = error.message ?: "Script compilation failed before publication.",
                    ),
                ),
            )
        }
    }
}
