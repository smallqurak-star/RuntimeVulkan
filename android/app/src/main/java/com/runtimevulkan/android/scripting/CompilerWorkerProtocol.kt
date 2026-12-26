package com.runtimevulkan.android.scripting

import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID

internal const val COMPILER_WORKER_PROTOCOL_VERSION = 1
internal const val MAX_COMPILER_WORKER_INPUTS = 4_096
internal const val MAX_COMPILER_WORKER_ARTIFACTS = 4_096
internal const val MAX_COMPILER_WORKER_DIAGNOSTICS = 256
private const val MAX_COMPILER_WORKER_INPUT_BYTES = 512L * 1024 * 1024
private val COMPILER_WORKER_SAFE_RELATIVE_PATH = Regex("[A-Za-z0-9_./-]{1,1024}")
private val COMPILER_WORKER_SHA256 = Regex("[0-9a-f]{64}")

enum class CompilerWorkerInputKind {
    SOURCE,
    ASSEMBLY,
}

data class CompilerWorkerInput(
    val kind: CompilerWorkerInputKind,
    val relativePath: String,
    val byteCount: Long,
    val sha256: String,
)

data class CompilerWorkerRequest(
    val protocolVersion: Int = COMPILER_WORKER_PROTOCOL_VERSION,
    val requestId: String,
    val cancellationId: String,
    val runtimeId: String,
    val runtimeVersion: String,
    val compilerId: String,
    val compilerVersion: String,
    val targetAbi: String,
    val targetFramework: String,
    val engineApiVersion: Int,
    val projectRoot: File,
    val stagingDirectory: File,
    val inputFingerprint: String,
    val inputs: List<CompilerWorkerInput>,
) {
    fun validate(pin: ScriptRuntimePin = ScriptRuntimePins.dotnet11CoreClrAndroid): CompilerWorkerProtocolValidation {
        if (protocolVersion != COMPILER_WORKER_PROTOCOL_VERSION) {
            return invalid("COMPILER_WORKER_PROTOCOL_VERSION", "Unsupported compiler-worker protocol version: $protocolVersion.")
        }
        if (!isCanonicalUuid(requestId) || !isCanonicalUuid(cancellationId)) {
            return invalid("COMPILER_WORKER_REQUEST_ID", "Compiler-worker request and cancellation IDs must be canonical UUIDs.")
        }
        if (runtimeId != pin.runtimeId || runtimeVersion != pin.runtimeVersion ||
            compilerId != pin.compilerId || compilerVersion != pin.compilerVersion
        ) {
            return invalid("COMPILER_WORKER_PIN_MISMATCH", "Compiler-worker request identity does not match the pinned runtime/compiler.")
        }
        if (targetAbi !in pin.supportedAbis) {
            return invalid("COMPILER_WORKER_ABI_UNSUPPORTED", "Compiler-worker request ABI is not supported by the runtime pin.")
        }
        if (targetFramework != pin.targetFramework) {
            return invalid("COMPILER_WORKER_TFM_MISMATCH", "Compiler-worker request TFM does not match the runtime pin.")
        }
        if (engineApiVersion <= 0) {
            return invalid("COMPILER_WORKER_ENGINE_API_INVALID", "Engine API version must be positive.")
        }
        if (!COMPILER_WORKER_SHA256.matches(inputFingerprint)) {
            return invalid("COMPILER_WORKER_FINGERPRINT_INVALID", "Input fingerprint must be lowercase SHA-256.")
        }
        if (!projectRoot.isAbsolute || !stagingDirectory.isAbsolute ||
            projectRoot.canonicalFile.path != projectRoot.path ||
            stagingDirectory.canonicalFile.path != stagingDirectory.path
        ) {
            return invalid("COMPILER_WORKER_PATH_NOT_CANONICAL", "Project and staging paths must be canonical absolute paths.")
        }
        if (!projectRoot.isDirectory || !stagingDirectory.isDirectory) {
            return invalid("COMPILER_WORKER_ROOT_UNAVAILABLE", "Project root and staging directory must already exist.")
        }
        val canonicalProject = projectRoot.canonicalFile
        val canonicalStaging = stagingDirectory.canonicalFile
        if (canonicalStaging.path == canonicalProject.path ||
            !canonicalStaging.path.startsWith(canonicalProject.path + File.separator)
        ) {
            return invalid("COMPILER_WORKER_STAGING_ESCAPE", "Compiler staging directory must be inside the project root.")
        }
        if (inputs.size > MAX_COMPILER_WORKER_INPUTS) {
            return invalid("COMPILER_WORKER_INPUT_COUNT_LIMIT", "Compiler-worker request has too many input files.")
        }
        var totalBytes = 0L
        val seen = hashSetOf<Pair<CompilerWorkerInputKind, String>>()
        for (input in inputs) {
            if (input.relativePath != input.relativePath.replace('\\', '/')) {
                return invalid("COMPILER_WORKER_INPUT_PATH_NONCANONICAL", "Compiler-worker input path must use canonical forward slashes.")
            }
            if (!isSafeRelativePath(input.relativePath)) {
                return invalid("COMPILER_WORKER_INPUT_PATH_INVALID", "Compiler-worker input path is unsafe: ${input.relativePath}")
            }
            if (!isAllowedInputLocation(input)) {
                return invalid("COMPILER_WORKER_INPUT_SCOPE", "Compiler-worker input is outside the declared script/assembly roots: ${input.relativePath}")
            }
            if (input.byteCount < 0 || input.byteCount > MAX_COMPILER_WORKER_INPUT_BYTES) {
                return invalid("COMPILER_WORKER_INPUT_SIZE_INVALID", "Compiler-worker input size is invalid: ${input.relativePath}")
            }
            if (!COMPILER_WORKER_SHA256.matches(input.sha256)) {
                return invalid("COMPILER_WORKER_INPUT_HASH_INVALID", "Compiler-worker input hash is invalid: ${input.relativePath}")
            }
            if (!seen.add(input.kind to input.relativePath)) {
                return invalid("COMPILER_WORKER_INPUT_DUPLICATE", "Compiler-worker request contains a duplicate input: ${input.relativePath}")
            }
            totalBytes += input.byteCount
            if (totalBytes > MAX_COMPILER_WORKER_INPUT_BYTES) {
                return invalid("COMPILER_WORKER_INPUT_TOTAL_LIMIT", "Compiler-worker input snapshot exceeds the byte limit.")
            }
            val file = File(canonicalProject, input.relativePath)
            val canonicalFile = file.canonicalFile
            if (!canonicalFile.path.startsWith(canonicalProject.path + File.separator) || !canonicalFile.isFile) {
                return invalid("COMPILER_WORKER_INPUT_MISSING", "Compiler-worker input is missing or escapes the project root: ${input.relativePath}")
            }
            var current = file.absoluteFile
            while (current.path.startsWith(canonicalProject.path + File.separator)) {
                if (Files.isSymbolicLink(current.toPath())) {
                    return invalid("COMPILER_WORKER_INPUT_SYMLINK", "Compiler-worker input path contains a symlink: ${input.relativePath}")
                }
                current = current.parentFile ?: break
            }
        }
        if (computeInputFingerprint() != inputFingerprint) {
            return invalid("COMPILER_WORKER_FINGERPRINT_MISMATCH", "Input fingerprint does not match the declared source/assembly snapshot.")
        }
        return CompilerWorkerProtocolValidation.valid()
    }

    /** Re-hashes the snapshot immediately before the worker compiles it. */
    fun verifyInputSnapshot(
        pin: ScriptRuntimePin = ScriptRuntimePins.dotnet11CoreClrAndroid,
        cancellation: ScriptBuildCancellation = NoScriptBuildCancellation,
    ): CompilerWorkerProtocolValidation {
        val requestValidation = validate(pin)
        if (!requestValidation.isValid) return requestValidation
        val root = projectRoot.canonicalFile
        for (input in inputs) {
            cancellation.throwIfCancelled()
            val file = File(root, input.relativePath).canonicalFile
            if (file.length() != input.byteCount) {
                return invalid("COMPILER_WORKER_INPUT_CHANGED", "Compiler-worker input size changed: ${input.relativePath}")
            }
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { stream ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    cancellation.throwIfCancelled()
                    val count = stream.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (hash != input.sha256) {
                return invalid("COMPILER_WORKER_INPUT_CHANGED", "Compiler-worker input content changed: ${input.relativePath}")
            }
        }
        return CompilerWorkerProtocolValidation.valid()
    }

    fun computeInputFingerprint(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun append(kindName: String, input: CompilerWorkerInput) {
            digest.update(kindName.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(input.relativePath.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(input.byteCount.toString().toByteArray(Charsets.US_ASCII))
            digest.update(0)
            digest.update(input.sha256.toByteArray(Charsets.US_ASCII))
            digest.update('\n'.code.toByte())
        }
        inputs.filter { it.kind == CompilerWorkerInputKind.SOURCE }
            .sortedBy { it.relativePath }
            .forEach { append("source", it) }
        inputs.filter { it.kind == CompilerWorkerInputKind.ASSEMBLY }
            .sortedBy { it.relativePath }
            .forEach { append("assembly", it) }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun isCanonicalUuid(value: String): Boolean =
        runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)

    private fun isSafeRelativePath(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        return COMPILER_WORKER_SAFE_RELATIVE_PATH.matches(normalized) &&
            !normalized.startsWith('/') &&
            normalized.split('/').none { it.isBlank() || it == "." || it == ".." }
    }

    private fun isAllowedInputLocation(input: CompilerWorkerInput): Boolean {
        val path = input.relativePath
        return when (input.kind) {
            CompilerWorkerInputKind.SOURCE ->
                path.startsWith("Assets/Scripts/") && path.endsWith(".cs", ignoreCase = true)
            CompilerWorkerInputKind.ASSEMBLY ->
                (path.startsWith("Assets/Plugins/") || path.startsWith("Library/ScriptAssemblies/")) &&
                    path.endsWith(".dll", ignoreCase = true)
        }
    }

    private fun invalid(code: String, message: String) = CompilerWorkerProtocolValidation(false, code, message)
}

data class CompilerWorkerArtifact(
    val relativePath: String,
    val byteCount: Long,
    val sha256: String,
)

data class CompilerWorkerCompletion(
    val protocolVersion: Int = COMPILER_WORKER_PROTOCOL_VERSION,
    val requestId: String,
    val status: CompilerWorkerCompletionStatus,
    val artifacts: List<CompilerWorkerArtifact> = emptyList(),
    val diagnostics: List<ScriptCompilerDiagnostic> = emptyList(),
) {
    fun validate(
        expectedRequestId: String,
        expectedArtifacts: Set<String>,
    ): CompilerWorkerProtocolValidation {
        if (protocolVersion != COMPILER_WORKER_PROTOCOL_VERSION || requestId != expectedRequestId) {
            return CompilerWorkerProtocolValidation(false, "COMPILER_WORKER_RESPONSE_MISMATCH", "Compiler-worker response version or request ID does not match.")
        }
        if (artifacts.size > MAX_COMPILER_WORKER_ARTIFACTS || diagnostics.size > MAX_COMPILER_WORKER_DIAGNOSTICS) {
            return CompilerWorkerProtocolValidation(false, "COMPILER_WORKER_RESPONSE_LIMIT", "Compiler-worker response contains too many records.")
        }
        val paths = hashSetOf<String>()
        for (artifact in artifacts) {
            if (artifact.relativePath != artifact.relativePath.replace('\\', '/') ||
                !isSafeRelativePath(artifact.relativePath) || artifact.byteCount < 0 ||
                !COMPILER_WORKER_SHA256.matches(artifact.sha256) || !paths.add(artifact.relativePath)
            ) {
                return CompilerWorkerProtocolValidation(false, "COMPILER_WORKER_RESPONSE_ARTIFACT_INVALID", "Compiler-worker response contains an invalid artifact descriptor.")
            }
        }
        if (status != CompilerWorkerCompletionStatus.SUCCEEDED && artifacts.isNotEmpty()) {
            return CompilerWorkerProtocolValidation(false, "COMPILER_WORKER_RESPONSE_PARTIAL_OUTPUT", "A failed or cancelled worker response must not claim publishable artifacts.")
        }
        if (status == CompilerWorkerCompletionStatus.SUCCEEDED && artifacts.map { it.relativePath }.toSet() != expectedArtifacts) {
            return CompilerWorkerProtocolValidation(false, "COMPILER_WORKER_RESPONSE_OUTPUT_SET_MISMATCH", "Compiler-worker response artifact set does not match the requested output set.")
        }
        diagnostics.forEach { diagnostic ->
            val path = diagnostic.relativePath ?: return@forEach
            if (path != path.replace('\\', '/') || !isSafeRelativePath(path)) {
                return CompilerWorkerProtocolValidation(false, "COMPILER_WORKER_RESPONSE_DIAGNOSTIC_PATH_INVALID", "Compiler-worker diagnostic path is unsafe or non-canonical.")
            }
        }
        return CompilerWorkerProtocolValidation.valid()
    }

    private fun isSafeRelativePath(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        return COMPILER_WORKER_SAFE_RELATIVE_PATH.matches(normalized) &&
            !normalized.startsWith('/') &&
            normalized.split('/').none { it.isBlank() || it == "." || it == ".." }
    }
}

enum class CompilerWorkerCompletionStatus {
    SUCCEEDED,
    FAILED,
    CANCELLED,
}

data class CompilerWorkerProtocolValidation(
    val isValid: Boolean,
    val code: String,
    val message: String,
) {
    companion object {
        fun valid() = CompilerWorkerProtocolValidation(true, "COMPILER_WORKER_PROTOCOL_VALID", "Compiler-worker message is valid.")
    }
}
