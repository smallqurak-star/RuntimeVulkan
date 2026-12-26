package com.runtimevulkan.android.scripting

import java.io.File
import java.security.MessageDigest
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CompilerWorkerProtocolTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val pin = ScriptRuntimePins.dotnet11CoreClrAndroid

    @Test
    fun validRequestPinsRuntimeTargetAndInputSnapshot() {
        val fixture = fixture()

        val validation = fixture.request.validate(pin)
        val snapshot = fixture.request.verifyInputSnapshot()
        val planned = ScriptBuildPlanner.plan(
            ScriptBuildRequest(
                projectRoot = fixture.root,
                outputDirectory = fixture.root.resolve("Library/ScriptAssemblies"),
            ),
        )

        assertTrue(validation.isValid)
        assertTrue(snapshot.isValid)
        assertEquals(planned.inputFingerprint, fixture.request.inputFingerprint)
        assertEquals("COMPILER_WORKER_PROTOCOL_VALID", snapshot.code)
    }

    @Test
    fun requestRejectsRuntimeCompilerTargetAndProtocolMismatch() {
        val request = fixture().request
        val checks = listOf(
            request.copy(runtimeId = "other-runtime") to "COMPILER_WORKER_PIN_MISMATCH",
            request.copy(compilerVersion = "11.0.102") to "COMPILER_WORKER_PIN_MISMATCH",
            request.copy(targetAbi = "x86") to "COMPILER_WORKER_ABI_UNSUPPORTED",
            request.copy(targetFramework = "netstandard2.1") to "COMPILER_WORKER_TFM_MISMATCH",
            request.copy(protocolVersion = 2) to "COMPILER_WORKER_PROTOCOL_VERSION",
        )

        checks.forEach { (candidate, expectedCode) ->
            assertEquals(expectedCode, candidate.validate(pin).code)
        }
    }

    @Test
    fun requestRejectsInvalidIdsAndFingerprint() {
        val request = fixture().request

        assertEquals("COMPILER_WORKER_REQUEST_ID", request.copy(requestId = "not-a-uuid").validate(pin).code)
        assertEquals("COMPILER_WORKER_FINGERPRINT_INVALID", request.copy(inputFingerprint = "F".repeat(64)).validate(pin).code)
        assertEquals("COMPILER_WORKER_FINGERPRINT_MISMATCH", request.copy(inputFingerprint = "b".repeat(64)).validate(pin).code)
    }

    @Test
    fun requestRejectsUnsafeAndDuplicateInputDescriptors() {
        val request = fixture().request
        val input = request.inputs.single()

        assertEquals(
            "COMPILER_WORKER_INPUT_PATH_INVALID",
            request.copy(inputs = listOf(input.copy(relativePath = "../outside.cs"))).validate(pin).code,
        )
        assertEquals(
            "COMPILER_WORKER_INPUT_DUPLICATE",
            request.copy(inputs = listOf(input, input)).validate(pin).code,
        )
    }

    @Test
    fun requestRejectsNoncanonicalBackslashInputPath() {
        val request = fixture().request
        val input = request.inputs.single().copy(relativePath = "Assets\\Scripts\\Game.cs")
        val candidate = request.copy(inputs = listOf(input)).let {
            it.copy(inputFingerprint = it.computeInputFingerprint())
        }

        assertEquals("COMPILER_WORKER_INPUT_PATH_NONCANONICAL", candidate.validate(pin).code)
    }

    @Test
    fun requestRejectsInputsOutsideDeclaredScriptAndAssemblyRoots() {
        val request = fixture().request
        val input = request.inputs.single()

        assertEquals(
            "COMPILER_WORKER_INPUT_SCOPE",
            request.copy(inputs = listOf(input.copy(relativePath = "project.json"))).validate(pin).code,
        )
        assertEquals(
            "COMPILER_WORKER_INPUT_SCOPE",
            request.copy(inputs = listOf(input.copy(relativePath = "Assets/Plugins/Game.dll"))).validate(pin).code,
        )
    }

    @Test
    fun requestAndCompletionDtosShareWireRecordLimits() {
        val request = fixture().request
        val input = request.inputs.single()
        assertEquals(
            "COMPILER_WORKER_INPUT_COUNT_LIMIT",
            request.copy(inputs = List(MAX_COMPILER_WORKER_INPUTS + 1) { input }).validate(pin).code,
        )

        val requestId = UUID.randomUUID().toString()
        val artifact = CompilerWorkerArtifact("Game.dll", 1, "a".repeat(64))
        val completion = CompilerWorkerCompletion(
            requestId = requestId,
            status = CompilerWorkerCompletionStatus.SUCCEEDED,
            artifacts = listOf(artifact),
        )
        assertEquals(
            "COMPILER_WORKER_RESPONSE_LIMIT",
            completion.copy(artifacts = List(MAX_COMPILER_WORKER_ARTIFACTS + 1) { artifact })
                .validate(requestId, setOf("Game.dll")).code,
        )
        assertEquals(
            "COMPILER_WORKER_RESPONSE_LIMIT",
            completion.copy(
                status = CompilerWorkerCompletionStatus.FAILED,
                artifacts = emptyList(),
                diagnostics = List(MAX_COMPILER_WORKER_DIAGNOSTICS + 1) {
                    ScriptCompilerDiagnostic(
                        ScriptDiagnosticSeverity.INFO,
                        "INFO",
                        ScriptCompilerDiagnosticPhase.VALIDATION,
                        message = "ignored",
                    )
                },
            ).validate(requestId, emptySet()).code,
        )
    }

    @Test
    fun snapshotRehashDetectsChangedSourceBeforeWorkerCompiles() {
        val fixture = fixture()
        fixture.source.writeText("public class Game { public int Value = 2; }")

        val validation = fixture.request.verifyInputSnapshot()

        assertFalse(validation.isValid)
        assertEquals("COMPILER_WORKER_INPUT_CHANGED", validation.code)
    }

    @Test
    fun responseRequiresMatchingRequestAndExactSafeArtifacts() {
        val requestId = UUID.randomUUID().toString()
        val artifact = CompilerWorkerArtifact("Game.dll", 4, sha256("data"))
        val success = CompilerWorkerCompletion(
            requestId = requestId,
            status = CompilerWorkerCompletionStatus.SUCCEEDED,
            artifacts = listOf(artifact),
        )
        val wrongId = success.copy(requestId = UUID.randomUUID().toString())
        val failedWithOutput = success.copy(status = CompilerWorkerCompletionStatus.FAILED)
        val unsafe = success.copy(artifacts = listOf(artifact.copy(relativePath = "../Game.dll")))
        val backslash = success.copy(artifacts = listOf(artifact.copy(relativePath = "Folder\\Game.dll")))

        assertTrue(success.validate(requestId, setOf("Game.dll")).isValid)
        assertEquals("COMPILER_WORKER_RESPONSE_MISMATCH", wrongId.validate(requestId, setOf("Game.dll")).code)
        assertEquals("COMPILER_WORKER_RESPONSE_PARTIAL_OUTPUT", failedWithOutput.validate(requestId, setOf("Game.dll")).code)
        assertEquals("COMPILER_WORKER_RESPONSE_ARTIFACT_INVALID", unsafe.validate(requestId, setOf("Game.dll")).code)
        assertEquals("COMPILER_WORKER_RESPONSE_ARTIFACT_INVALID", backslash.validate(requestId, setOf("Game.dll")).code)
        assertEquals(
            "COMPILER_WORKER_RESPONSE_OUTPUT_SET_MISMATCH",
            success.validate(requestId, setOf("Game.dll", "Extra.pdb")).code,
        )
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
            sha256 = sha256(source.readText()),
        )
        val requestId = UUID.randomUUID().toString()
        val request = CompilerWorkerRequest(
            requestId = requestId,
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
            inputFingerprint = "a".repeat(64),
            inputs = listOf(input),
        )
        return Fixture(root, source, request.copy(inputFingerprint = request.computeInputFingerprint()))
    }

    private fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private data class Fixture(
        val root: File,
        val source: File,
        val request: CompilerWorkerRequest,
    )
}
