package com.runtimevulkan.android.scripting

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

enum class ScriptBuildStatus {
    QUEUED,
    SCANNING,
    UP_TO_DATE,
    SUCCEEDED,
    CANCELLED,
    FAILED,
}

enum class ScriptDiagnosticSeverity { INFO, WARNING, ERROR }

data class ScriptDiagnostic(
    val severity: ScriptDiagnosticSeverity,
    val code: String,
    val relativePath: String? = null,
    val line: Int? = null,
    val column: Int? = null,
    val message: String,
)

data class ScriptSourceInput(
    val relativePath: String,
    val byteCount: Long,
    val sha256: String,
)

data class ScriptAssemblyInput(
    val relativePath: String,
    val byteCount: Long,
    val sha256: String,
)

data class ScriptBuildRequest(
    val projectRoot: File,
    val outputDirectory: File,
    val sourceDirectory: String = "Assets/Scripts",
    val assemblyDirectories: List<String> = listOf("Assets/Plugins", "Library/ScriptAssemblies"),
    val previousFingerprint: String? = null,
)

data class ScriptBuildPlan(
    val status: ScriptBuildStatus,
    val inputFingerprint: String? = null,
    val sources: List<ScriptSourceInput> = emptyList(),
    val assemblies: List<ScriptAssemblyInput> = emptyList(),
    val diagnostics: List<ScriptDiagnostic> = emptyList(),
)

interface ScriptBuildCancellation {
    val isCancelled: Boolean

    fun throwIfCancelled() {
        if (isCancelled) throw CancellationException("script build cancelled")
    }
}

class ScriptBuildCancellationSource : ScriptBuildCancellation {
    private val cancelled = AtomicBoolean(false)

    override val isCancelled: Boolean
        get() = cancelled.get()

    fun cancel() {
        cancelled.set(true)
    }
}

object NoScriptBuildCancellation : ScriptBuildCancellation {
    override val isCancelled: Boolean = false
}

/**
 * Deterministic planning only. This class does not compile or load managed code.
 */
object ScriptBuildPlanner {
    fun plan(
        request: ScriptBuildRequest,
        cancellation: ScriptBuildCancellation = NoScriptBuildCancellation,
    ): ScriptBuildPlan {
        return try {
            validateRoot(request.projectRoot)
            cancellation.throwIfCancelled()
            val sources = discoverFiles(request.projectRoot, request.sourceDirectory, ".cs", cancellation)
                .map { ScriptSourceInput(it.relativePath, it.byteCount, it.sha256) }
            val assemblies = request.assemblyDirectories
                .flatMap { discoverFiles(request.projectRoot, it, ".dll", cancellation) }
                .map { ScriptAssemblyInput(it.relativePath, it.byteCount, it.sha256) }
                .distinctBy { it.relativePath }
                .sortedBy { it.relativePath }
            val fingerprint = fingerprint(sources, assemblies)
            val status = if (request.previousFingerprint != null && request.previousFingerprint == fingerprint) {
                ScriptBuildStatus.UP_TO_DATE
            } else {
                ScriptBuildStatus.SUCCEEDED
            }
            ScriptBuildPlan(status, fingerprint, sources, assemblies)
        } catch (_: CancellationException) {
            ScriptBuildPlan(
                status = ScriptBuildStatus.CANCELLED,
                diagnostics = listOf(ScriptDiagnostic(ScriptDiagnosticSeverity.INFO, "SCRIPT_BUILD_CANCELLED", message = "Script build planning was cancelled.")),
            )
        } catch (error: IllegalArgumentException) {
            ScriptBuildPlan(
                status = ScriptBuildStatus.FAILED,
                diagnostics = listOf(ScriptDiagnostic(ScriptDiagnosticSeverity.ERROR, "SCRIPT_BUILD_INVALID_INPUT", message = error.message ?: "Invalid script build input.")),
            )
        } catch (error: Exception) {
            ScriptBuildPlan(
                status = ScriptBuildStatus.FAILED,
                diagnostics = listOf(ScriptDiagnostic(ScriptDiagnosticSeverity.ERROR, "SCRIPT_BUILD_SCAN_FAILED", message = error.message ?: "Script build scan failed.")),
            )
        }
    }

    private fun validateRoot(root: File) {
        require(root.isDirectory) { "Project root is not a directory: ${root.path}" }
        require(root.canonicalFile == root.absoluteFile.canonicalFile) { "Project root must resolve to a stable path." }
    }

    private data class DiscoveredFile(
        val relativePath: String,
        val byteCount: Long,
        val sha256: String,
    )

    private fun discoverFiles(
        projectRoot: File,
        relativeDirectory: String,
        extension: String,
        cancellation: ScriptBuildCancellation,
    ): List<DiscoveredFile> {
        val root = projectRoot.canonicalFile
        val directory = File(root, relativeDirectory).canonicalFile
        require(directory.path == root.path || directory.path.startsWith(root.path + File.separator)) {
            "Script build path escapes the project root: $relativeDirectory"
        }
        if (!directory.exists()) return emptyList()
        require(directory.isDirectory) { "Script build path is not a directory: $relativeDirectory" }
        return directory.walkTopDown()
            .onEnter {
                cancellation.throwIfCancelled()
                it.canonicalFile.path == it.path || it.canonicalFile.path.startsWith(root.path + File.separator)
            }
            .filter { file ->
                cancellation.throwIfCancelled()
                file.isFile && file.extension.equals(extension.removePrefix("."), ignoreCase = true)
            }
            .map { file ->
                cancellation.throwIfCancelled()
                val canonical = file.canonicalFile
                require(canonical.path.startsWith(root.path + File.separator)) {
                    "Script build file escapes the project root: ${file.path}"
                }
                val relative = canonical.relativeTo(root).invariantSeparatorsPath
                DiscoveredFile(relative, canonical.length(), sha256(canonical, cancellation))
            }
            .toList()
            .sortedBy { it.relativePath }
    }

    private fun fingerprint(
        sources: List<ScriptSourceInput>,
        assemblies: List<ScriptAssemblyInput>,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun append(kind: String, path: String, byteCount: Long, hash: String) {
            digest.update(kind.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(path.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(byteCount.toString().toByteArray(Charsets.US_ASCII))
            digest.update(0)
            digest.update(hash.toByteArray(Charsets.US_ASCII))
            digest.update('\n'.code.toByte())
        }
        sources.forEach { append("source", it.relativePath, it.byteCount, it.sha256) }
        assemblies.forEach { append("assembly", it.relativePath, it.byteCount, it.sha256) }
        return digest.digest().toHex()
    }

    private fun sha256(file: File, cancellation: ScriptBuildCancellation): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                cancellation.throwIfCancelled()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }
}
