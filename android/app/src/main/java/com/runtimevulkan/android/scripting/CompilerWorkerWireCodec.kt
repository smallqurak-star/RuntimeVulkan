package com.runtimevulkan.android.scripting

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.CharacterCodingException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.UUID

private const val WORKER_WIRE_MAGIC = 0x5256574B
private const val WORKER_WIRE_FORMAT_VERSION = 1
private const val WORKER_WIRE_REQUEST = 1
private const val WORKER_WIRE_COMPLETION = 2
private const val WORKER_WIRE_FLAGS = 0
private const val MAX_WORKER_WIRE_BYTES = 16 * 1024 * 1024
private const val MAX_WORKER_WIRE_STRING_BYTES = 8 * 1024

/**
 * Bounded, deterministic binary encoding for future Binder/service transport.
 * The codec does not start a worker or transfer source bytes; it transfers only
 * descriptors already validated by CompilerWorkerRequest.
 */
object CompilerWorkerWireCodec {
    fun encodeRequest(
        request: CompilerWorkerRequest,
        pin: ScriptRuntimePin = ScriptRuntimePins.dotnet11CoreClrAndroid,
    ): ByteArray {
        val snapshot = request.verifyInputSnapshot(pin = pin)
        require(snapshot.isValid) { snapshot.message }
        require(request.inputs.size <= MAX_COMPILER_WORKER_INPUTS) { "Compiler-worker request has too many input records." }
        val bytes = writePacket(WORKER_WIRE_REQUEST) { output ->
            output.writeInt(request.protocolVersion)
            output.writeString(request.requestId)
            output.writeString(request.cancellationId)
            output.writeString(request.runtimeId)
            output.writeString(request.runtimeVersion)
            output.writeString(request.compilerId)
            output.writeString(request.compilerVersion)
            output.writeString(request.targetAbi)
            output.writeString(request.targetFramework)
            output.writeInt(request.engineApiVersion)
            output.writeString(request.projectRoot.path)
            output.writeString(request.stagingDirectory.path)
            output.writeString(request.inputFingerprint)
            val orderedInputs = request.inputs.sortedWith(
                compareBy<CompilerWorkerInput> { it.kind.wireTag() }.thenBy { it.relativePath },
            )
            output.writeInt(orderedInputs.size)
            orderedInputs.forEach { input ->
                output.writeByte(input.kind.wireTag())
                output.writeString(input.relativePath)
                output.writeLong(input.byteCount)
                output.writeString(input.sha256)
            }
        }
        return bytes
    }

    fun decodeRequest(
        bytes: ByteArray,
        pin: ScriptRuntimePin = ScriptRuntimePins.dotnet11CoreClrAndroid,
    ): CompilerWorkerRequest {
        val request = readPacket(bytes, WORKER_WIRE_REQUEST) { input ->
            val protocolVersion = input.readInt()
            val requestId = input.readString(36)
            val cancellationId = input.readString(36)
            val runtimeId = input.readString(64)
            val runtimeVersion = input.readString(64)
            val compilerId = input.readString(64)
            val compilerVersion = input.readString(64)
            val targetAbi = input.readString(32)
            val targetFramework = input.readString(64)
            val engineApiVersion = input.readInt()
            val projectRoot = java.io.File(input.readString(4_096))
            val stagingDirectory = java.io.File(input.readString(4_096))
            val inputFingerprint = input.readString(64)
            val inputCount = input.readBoundedCount(MAX_COMPILER_WORKER_INPUTS, "input")
            val inputs = List(inputCount) {
                val kind = compilerWorkerInputKindFromWireTag(input.readUnsignedByte())
                CompilerWorkerInput(
                    kind = kind,
                    relativePath = input.readString(1_024),
                    byteCount = input.readLong(),
                    sha256 = input.readString(64),
                )
            }
            require(inputs == inputs.sortedWith(
                compareBy<CompilerWorkerInput> { it.kind.wireTag() }.thenBy { it.relativePath },
            )) { "Compiler-worker request inputs are not in canonical order." }
            CompilerWorkerRequest(
                protocolVersion = protocolVersion,
                requestId = requestId,
                cancellationId = cancellationId,
                runtimeId = runtimeId,
                runtimeVersion = runtimeVersion,
                compilerId = compilerId,
                compilerVersion = compilerVersion,
                targetAbi = targetAbi,
                targetFramework = targetFramework,
                engineApiVersion = engineApiVersion,
                projectRoot = projectRoot,
                stagingDirectory = stagingDirectory,
                inputFingerprint = inputFingerprint,
                inputs = inputs,
            )
        }
        val validation = request.validate(pin)
        require(validation.isValid) { validation.message }
        return request
    }

    fun encodeCompletion(completion: CompilerWorkerCompletion): ByteArray {
        validateCompletionShape(completion)
        return writePacket(WORKER_WIRE_COMPLETION) { output ->
            output.writeInt(completion.protocolVersion)
            output.writeString(completion.requestId)
            output.writeByte(completion.status.wireTag())
            output.writeInt(completion.artifacts.size)
            completion.artifacts.sortedBy { it.relativePath }.forEach { artifact ->
                output.writeString(artifact.relativePath)
                output.writeLong(artifact.byteCount)
                output.writeString(artifact.sha256)
            }
            output.writeInt(completion.diagnostics.size)
            completion.diagnostics.forEach { diagnostic ->
                output.writeByte(diagnostic.severity.wireTag())
                output.writeString(diagnostic.code)
                output.writeByte(diagnostic.phase.wireTag())
                output.writeNullableString(diagnostic.relativePath)
                output.writeNullableInt(diagnostic.line)
                output.writeNullableInt(diagnostic.column)
                output.writeString(diagnostic.message)
            }
        }
    }

    fun decodeCompletion(bytes: ByteArray): CompilerWorkerCompletion {
        val completion = readPacket(bytes, WORKER_WIRE_COMPLETION) { input ->
            val protocolVersion = input.readInt()
            val requestId = input.readString(36)
            val status = compilerWorkerCompletionStatusFromWireTag(input.readUnsignedByte())
            val artifactCount = input.readBoundedCount(MAX_COMPILER_WORKER_ARTIFACTS, "artifact")
            val artifacts = List(artifactCount) {
                CompilerWorkerArtifact(
                    relativePath = input.readString(1_024),
                    byteCount = input.readLong(),
                    sha256 = input.readString(64),
                )
            }
            require(artifacts == artifacts.sortedBy { it.relativePath }) {
                "Compiler-worker completion artifacts are not in canonical order."
            }
            val diagnosticCount = input.readBoundedCount(MAX_COMPILER_WORKER_DIAGNOSTICS, "diagnostic")
            val diagnostics = List(diagnosticCount) {
                val severity = scriptDiagnosticSeverityFromWireTag(input.readUnsignedByte())
                val code = input.readString(256)
                val phase = scriptCompilerDiagnosticPhaseFromWireTag(input.readUnsignedByte())
                ScriptCompilerDiagnostic(
                    severity = severity,
                    code = code,
                    phase = phase,
                    relativePath = input.readNullableString(1_024),
                    line = input.readNullableInt(),
                    column = input.readNullableInt(),
                    message = input.readString(8_192),
                )
            }
            CompilerWorkerCompletion(
                protocolVersion = protocolVersion,
                requestId = requestId,
                status = status,
                artifacts = artifacts,
                diagnostics = diagnostics,
            )
        }
        validateCompletionShape(completion)
        return completion
    }

    private fun validateCompletionShape(completion: CompilerWorkerCompletion) {
        require(completion.protocolVersion == COMPILER_WORKER_PROTOCOL_VERSION) {
            "Unsupported compiler-worker protocol version: ${completion.protocolVersion}."
        }
        require(runCatching { UUID.fromString(completion.requestId).toString() == completion.requestId }.getOrDefault(false)) {
            "Compiler-worker completion request ID must be a canonical UUID."
        }
        require(completion.artifacts.size <= MAX_COMPILER_WORKER_ARTIFACTS) { "Compiler-worker completion has too many artifacts." }
        require(completion.diagnostics.size <= MAX_COMPILER_WORKER_DIAGNOSTICS) { "Compiler-worker completion has too many diagnostics." }
        val paths = HashSet<String>()
        completion.artifacts.forEach { artifact ->
            val normalized = artifact.relativePath.replace('\\', '/')
            require(artifact.relativePath == normalized && normalized.isNotBlank() && !normalized.startsWith('/') && !normalized.contains(':') &&
                normalized.split('/').none { it.isBlank() || it == "." || it == ".." }
            ) { "Compiler-worker artifact path is unsafe: ${artifact.relativePath}" }
            require(paths.add(normalized)) { "Compiler-worker completion contains duplicate artifacts." }
            require(artifact.byteCount >= 0 && artifact.sha256.matches(Regex("[0-9a-f]{64}"))) {
                "Compiler-worker artifact descriptor is invalid: ${artifact.relativePath}"
            }
        }
        if (completion.status != CompilerWorkerCompletionStatus.SUCCEEDED) {
            require(completion.artifacts.isEmpty()) { "A failed or cancelled completion cannot claim artifacts." }
        }
        completion.diagnostics.forEach { diagnostic ->
            require(diagnostic.code.isNotBlank() &&
                diagnostic.code.toByteArray(StandardCharsets.UTF_8).size <= 256 &&
                diagnostic.message.toByteArray(StandardCharsets.UTF_8).size <= 8_192
            ) {
                "Compiler-worker diagnostic is invalid or too long."
            }
            require(diagnostic.relativePath == null || diagnostic.relativePath.toByteArray(StandardCharsets.UTF_8).size <= 1_024) {
                "Compiler-worker diagnostic path is too long."
            }
            require((diagnostic.line == null || diagnostic.line > 0) &&
                (diagnostic.column == null || diagnostic.column > 0)
            ) { "Compiler-worker diagnostic location must be positive when present." }
            diagnostic.relativePath?.let { path ->
                val normalized = path.replace('\\', '/')
                require(path == normalized && normalized.isNotBlank() && !normalized.startsWith('/') &&
                    !normalized.contains(':') && normalized.split('/').none { it.isBlank() || it == "." || it == ".." }
                ) { "Compiler-worker diagnostic path is unsafe or non-canonical." }
            }
        }
    }

    private fun writePacket(type: Int, writePayload: (DataOutputStream) -> Unit): ByteArray {
        val payloadBuffer = ByteArrayOutputStream()
        DataOutputStream(payloadBuffer).use { output -> writePayload(output) }
        val payload = payloadBuffer.toByteArray()
        require(payload.size + 13 <= MAX_WORKER_WIRE_BYTES) {
            "Compiler-worker message exceeds $MAX_WORKER_WIRE_BYTES bytes."
        }
        val buffer = ByteArrayOutputStream(payload.size + 13)
        DataOutputStream(buffer).use { output ->
            output.writeInt(WORKER_WIRE_MAGIC)
            output.writeShort(WORKER_WIRE_FORMAT_VERSION)
            output.writeByte(type)
            output.writeShort(WORKER_WIRE_FLAGS)
            output.writeInt(payload.size)
            output.write(payload)
        }
        val bytes = buffer.toByteArray()
        return bytes
    }

    private fun <T> readPacket(bytes: ByteArray, expectedType: Int, readPayload: (DataInputStream) -> T): T {
        require(bytes.size <= MAX_WORKER_WIRE_BYTES) { "Compiler-worker message exceeds $MAX_WORKER_WIRE_BYTES bytes." }
        require(bytes.size >= 13) { "Compiler-worker message is truncated." }
        val buffer = ByteArrayInputStream(bytes)
        try {
            DataInputStream(buffer).use { input ->
                require(input.readInt() == WORKER_WIRE_MAGIC) { "Compiler-worker message magic is invalid." }
                require(input.readUnsignedShort() == WORKER_WIRE_FORMAT_VERSION) { "Compiler-worker wire format version is unsupported." }
                require(input.readUnsignedByte() == expectedType) { "Compiler-worker message type is invalid." }
                require(input.readUnsignedShort() == WORKER_WIRE_FLAGS) { "Compiler-worker message flags are unsupported." }
                val payloadLength = input.readInt()
                require(payloadLength >= 0 && payloadLength == bytes.size - 13) {
                    "Compiler-worker message payload length is invalid."
                }
                val value = readPayload(input)
                require(buffer.available() == 0) { "Compiler-worker message contains trailing bytes." }
                return value
            }
        } catch (error: java.io.EOFException) {
            throw IllegalArgumentException("Compiler-worker message is truncated.", error)
        }
    }

    private fun DataOutputStream.writeString(value: String) {
        require(!value.contains('\u0000')) { "Compiler-worker strings must not contain NUL." }
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= MAX_WORKER_WIRE_STRING_BYTES) { "Compiler-worker string exceeds the wire field limit." }
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataOutputStream.writeNullableString(value: String?) {
        writeBoolean(value != null)
        if (value != null) writeString(value)
    }

    private fun DataOutputStream.writeNullableInt(value: Int?) {
        writeBoolean(value != null)
        if (value != null) writeInt(value)
    }

    private fun DataInputStream.readString(maxBytes: Int): String {
        val length = readInt()
        require(length in 0..minOf(maxBytes, MAX_WORKER_WIRE_STRING_BYTES)) { "Compiler-worker string length is invalid." }
        val bytes = ByteArray(length)
        readFully(bytes)
        val value = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (error: CharacterCodingException) {
            throw IllegalArgumentException("Compiler-worker string is not valid UTF-8.", error)
        }
        require(!value.contains('\u0000')) { "Compiler-worker strings must not contain NUL." }
        return value
    }

    private fun DataInputStream.readNullableString(maxBytes: Int): String? =
        if (readBoolean()) readString(maxBytes) else null

    private fun DataInputStream.readNullableInt(): Int? = if (readBoolean()) readInt() else null

    private fun DataInputStream.readBoundedCount(maximum: Int, kind: String): Int {
        val count = readInt()
        require(count in 0..maximum) { "Compiler-worker $kind count is invalid." }
        return count
    }
}

private fun CompilerWorkerInputKind.wireTag(): Int = when (this) {
    CompilerWorkerInputKind.SOURCE -> 1
    CompilerWorkerInputKind.ASSEMBLY -> 2
}

private fun compilerWorkerInputKindFromWireTag(tag: Int): CompilerWorkerInputKind = when (tag) {
    1 -> CompilerWorkerInputKind.SOURCE
    2 -> CompilerWorkerInputKind.ASSEMBLY
    else -> throw IllegalArgumentException("Compiler-worker input kind is invalid.")
}

private fun CompilerWorkerCompletionStatus.wireTag(): Int = when (this) {
    CompilerWorkerCompletionStatus.SUCCEEDED -> 1
    CompilerWorkerCompletionStatus.FAILED -> 2
    CompilerWorkerCompletionStatus.CANCELLED -> 3
}

private fun compilerWorkerCompletionStatusFromWireTag(tag: Int): CompilerWorkerCompletionStatus = when (tag) {
    1 -> CompilerWorkerCompletionStatus.SUCCEEDED
    2 -> CompilerWorkerCompletionStatus.FAILED
    3 -> CompilerWorkerCompletionStatus.CANCELLED
    else -> throw IllegalArgumentException("Compiler-worker completion status is invalid.")
}

private fun ScriptDiagnosticSeverity.wireTag(): Int = when (this) {
    ScriptDiagnosticSeverity.INFO -> 1
    ScriptDiagnosticSeverity.WARNING -> 2
    ScriptDiagnosticSeverity.ERROR -> 3
}

private fun scriptDiagnosticSeverityFromWireTag(tag: Int): ScriptDiagnosticSeverity = when (tag) {
    1 -> ScriptDiagnosticSeverity.INFO
    2 -> ScriptDiagnosticSeverity.WARNING
    3 -> ScriptDiagnosticSeverity.ERROR
    else -> throw IllegalArgumentException("Compiler-worker diagnostic severity is invalid.")
}

private fun ScriptCompilerDiagnosticPhase.wireTag(): Int = when (this) {
    ScriptCompilerDiagnosticPhase.VALIDATION -> 1
    ScriptCompilerDiagnosticPhase.COMPILATION -> 2
    ScriptCompilerDiagnosticPhase.OUTPUT_COMMIT -> 3
}

private fun scriptCompilerDiagnosticPhaseFromWireTag(tag: Int): ScriptCompilerDiagnosticPhase = when (tag) {
    1 -> ScriptCompilerDiagnosticPhase.VALIDATION
    2 -> ScriptCompilerDiagnosticPhase.COMPILATION
    3 -> ScriptCompilerDiagnosticPhase.OUTPUT_COMMIT
    else -> throw IllegalArgumentException("Compiler-worker diagnostic phase is invalid.")
}
