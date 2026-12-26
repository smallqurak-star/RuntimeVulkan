package com.runtimevulkan.android.scripting

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CompilerWorkerWireCodecTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val pin = ScriptRuntimePins.dotnet11CoreClrAndroid

    @Test
    fun requestRoundTripsThroughDeterministicWireEncoding() {
        val request = fixture().request
        val encoded = CompilerWorkerWireCodec.encodeRequest(request)

        assertArrayEquals(encoded, CompilerWorkerWireCodec.encodeRequest(request))
        assertEquals(request, CompilerWorkerWireCodec.decodeRequest(encoded))
    }

    @Test
    fun completionRoundTripsWithExplicitStableTags() {
        val completion = CompilerWorkerCompletion(
            requestId = UUID.randomUUID().toString(),
            status = CompilerWorkerCompletionStatus.FAILED,
            diagnostics = listOf(
                ScriptCompilerDiagnostic(
                    severity = ScriptDiagnosticSeverity.ERROR,
                    code = "CS1001",
                    phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                    relativePath = "Assets/Scripts/Game.cs",
                    line = 2,
                    column = 5,
                    message = "expected token",
                ),
            ),
        )

        val bytes = CompilerWorkerWireCodec.encodeCompletion(completion)
        val decoded = CompilerWorkerWireCodec.decodeCompletion(bytes)

        assertArrayEquals(bytes, CompilerWorkerWireCodec.encodeCompletion(decoded))
        assertEquals(completion, decoded)
    }

    @Test
    fun requestEncodingSortsRecordsCanonically() {
        val request = fixture().request
        val reversed = request.copy(inputs = request.inputs.reversed())

        assertArrayEquals(
            CompilerWorkerWireCodec.encodeRequest(request),
            CompilerWorkerWireCodec.encodeRequest(reversed),
        )
    }

    @Test
    fun completionRoundTripsDiagnosticsAndArtifacts() {
        val requestId = UUID.randomUUID().toString()
        val completion = CompilerWorkerCompletion(
            requestId = requestId,
            status = CompilerWorkerCompletionStatus.FAILED,
            diagnostics = listOf(
                ScriptCompilerDiagnostic(
                    severity = ScriptDiagnosticSeverity.ERROR,
                    code = "CS1001",
                    phase = ScriptCompilerDiagnosticPhase.COMPILATION,
                    relativePath = "Assets/Scripts/Game.cs",
                    line = 7,
                    column = 3,
                    message = "expected token",
                ),
            ),
        )

        val decoded = CompilerWorkerWireCodec.decodeCompletion(
            CompilerWorkerWireCodec.encodeCompletion(completion),
        )

        assertEquals(completion, decoded)
    }

    @Test
    fun decoderRejectsTruncationTrailingBytesAndBadEnvelope() {
        val requestBytes = CompilerWorkerWireCodec.encodeRequest(fixture().request)
        val truncated = requestBytes.copyOf(requestBytes.size - 1)
        val trailing = requestBytes + byteArrayOf(0)
        val wrongMagic = requestBytes.copyOf().also { it[0] = 0 }
        val wrongVersion = requestBytes.copyOf().also { it[5] = 2 }
        val wrongType = requestBytes.copyOf().also { it[6] = 2 }
        val reservedFlags = requestBytes.copyOf().also { it[8] = 1 }

        listOf(truncated, trailing, wrongMagic, wrongVersion, wrongType, reservedFlags).forEach { bytes ->
            assertThrowsIllegalArgument { CompilerWorkerWireCodec.decodeRequest(bytes) }
        }
    }

    @Test
    fun decoderRejectsOversizedAndMalformedUtf8FieldBeforeAllocation() {
        val encoded = CompilerWorkerWireCodec.encodeRequest(fixture().request)
        val oversizedField = encoded.copyOf().also {
            ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(17, Int.MAX_VALUE)
        }
        val malformedUtf8 = encoded.copyOf().also { it[21] = 0xc3.toByte() }

        assertThrowsIllegalArgument { CompilerWorkerWireCodec.decodeRequest(oversizedField) }
        assertThrowsIllegalArgument { CompilerWorkerWireCodec.decodeRequest(malformedUtf8) }
    }

    @Test
    fun decoderRejectsHugeInputCountAndUnknownInputTag() {
        val requestBytes = CompilerWorkerWireCodec.encodeRequest(fixture().request)
        val inputCountOffset = findInputCountOffset(requestBytes)
        val hugeCount = requestBytes.copyOf().also {
            ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(inputCountOffset, Int.MAX_VALUE)
        }
        val unknownTag = requestBytes.copyOf().also { it[inputCountOffset + 4] = 127 }

        assertThrowsIllegalArgument { CompilerWorkerWireCodec.decodeRequest(hugeCount) }
        assertThrowsIllegalArgument { CompilerWorkerWireCodec.decodeRequest(unknownTag) }
    }

    @Test
    fun requestEncodingCanonicalizesInputOrdering() {
        val request = fixture().request
        val assembly = request.projectRoot.resolve("Assets/Plugins/Plugin.dll").apply {
            parentFile!!.mkdirs()
            writeText("plugin")
        }
        val assemblyInput = CompilerWorkerInput(
            kind = CompilerWorkerInputKind.ASSEMBLY,
            relativePath = assembly.relativeTo(request.projectRoot).invariantSeparatorsPath,
            byteCount = assembly.length(),
            sha256 = sha256(assembly.readBytes()),
        )
        val sourceInput = request.inputs.single()
        val inputs = listOf(assemblyInput, sourceInput)
        val nonCanonical = request.copy(
            inputs = inputs,
            inputFingerprint = fingerprint(inputs),
        )
        val encoded = CompilerWorkerWireCodec.encodeRequest(nonCanonical)
        val canonical = nonCanonical.copy(inputs = listOf(sourceInput, assemblyInput))
        assertArrayEquals(encoded, CompilerWorkerWireCodec.encodeRequest(canonical))
        val decoded = CompilerWorkerWireCodec.decodeRequest(encoded)

        assertEquals(listOf(sourceInput, assemblyInput), decoded.inputs)
        assertTrue(decoded.validate(pin).isValid)
    }

    @Test
    fun requestEncodingRehashesInputsBeforeWritingWireMessage() {
        val fixture = fixture()
        fixture.request.projectRoot.resolve("Assets/Scripts/Game.cs").writeText("changed")

        assertThrowsIllegalArgument {
            CompilerWorkerWireCodec.encodeRequest(fixture.request)
        }
    }

    @Test
    fun requestEncodingAndDecodingUseTheExplicitRuntimePin() {
        val alternatePin = pin.copy(runtimeVersion = "11.0.2")
        val request = fixture().request.copy(runtimeVersion = alternatePin.runtimeVersion)

        val encoded = CompilerWorkerWireCodec.encodeRequest(request, alternatePin)

        assertEquals(request, CompilerWorkerWireCodec.decodeRequest(encoded, alternatePin))
        assertThrowsIllegalArgument { CompilerWorkerWireCodec.decodeRequest(encoded, pin) }
    }

    private fun fixture(): Fixture {
        val root = temporaryFolder.newFolder("project-${UUID.randomUUID()}")
        val source = root.resolve("Assets/Scripts/Game.cs").apply {
            parentFile!!.mkdirs()
            writeText("public class Game { public int Value = 1; }")
        }
        val staging = root.resolve("Library/.ScriptAssemblies.staging-${UUID.randomUUID()}").apply { mkdirs() }
        val input = CompilerWorkerInput(
            kind = CompilerWorkerInputKind.SOURCE,
            relativePath = source.relativeTo(root).invariantSeparatorsPath,
            byteCount = source.length(),
            sha256 = sha256(source.readBytes()),
        )
        val request = CompilerWorkerRequest(
            requestId = UUID.randomUUID().toString(),
            cancellationId = UUID.randomUUID().toString(),
            runtimeId = pin.runtimeId,
            runtimeVersion = pin.runtimeVersion,
            compilerId = pin.compilerId,
            compilerVersion = pin.compilerVersion,
            targetAbi = "arm64-v8a",
            targetFramework = pin.targetFramework,
            engineApiVersion = 1,
            projectRoot = root,
            stagingDirectory = staging,
            inputFingerprint = "0".repeat(64),
            inputs = listOf(input),
        )
        return Fixture(request.copy(inputFingerprint = fingerprint(listOf(input))))
    }

    private fun fingerprint(inputs: List<CompilerWorkerInput>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun append(kind: String, input: CompilerWorkerInput) {
            digest.update(kind.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(input.relativePath.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(input.byteCount.toString().toByteArray(Charsets.US_ASCII))
            digest.update(0)
            digest.update(input.sha256.toByteArray(Charsets.US_ASCII))
            digest.update('\n'.code.toByte())
        }
        inputs.filter { it.kind == CompilerWorkerInputKind.SOURCE }.sortedBy { it.relativePath }
            .forEach { append("source", it) }
        inputs.filter { it.kind == CompilerWorkerInputKind.ASSEMBLY }.sortedBy { it.relativePath }
            .forEach { append("assembly", it) }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun assertThrowsIllegalArgument(action: () -> Unit) {
        try {
            action()
            org.junit.Assert.fail("Expected malformed worker wire message to be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun findInputCountOffset(bytes: ByteArray): Int {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        var offset = 13 + 4
        repeat(8) {
            val length = buffer.getInt(offset)
            offset += 4 + length
        }
        offset += 4
        repeat(3) {
            val length = buffer.getInt(offset)
            offset += 4 + length
        }
        return offset
    }

    private data class Fixture(val request: CompilerWorkerRequest)
}
