package com.runtimevulkan.android.scripting

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScriptCompilerProcessTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val descriptor = ScriptCompilerDescriptor(
        id = ScriptRuntimePins.dotnet11CoreClrAndroid.compilerId,
        version = ScriptRuntimePins.dotnet11CoreClrAndroid.compilerVersion,
        runtimeId = ScriptRuntimePins.dotnet11CoreClrAndroid.runtimeId,
        target = "android-arm64-v8a",
    )

    @Test
    fun processSpecPassesOnlyStagingOutputAndPinnedRequestFields() {
        val root = temporaryFolder.newFolder("project")
        val executable = temporaryFolder.newFile("compiler")
        val output = root.resolve("Library/ScriptAssemblies")
        ScriptOutputTransaction.begin(output).use { transaction ->
            val spec = ScriptCompilerProcessSpecBuilder.forRequest(
                executable = executable,
                request = request(root),
                transaction = transaction,
                additionalArguments = listOf("--deterministic"),
            )

            assertEquals(executable.canonicalFile, spec.executable)
            assertEquals(root.canonicalFile, spec.workingDirectory)
            assertTrue(spec.arguments.contains("--deterministic"))
            val outputIndex = spec.arguments.indexOf("--output-directory")
            assertTrue(outputIndex >= 0)
            assertEquals(transaction.stagingDirectory.canonicalPath, spec.arguments[outputIndex + 1])
            assertTrue(spec.arguments.contains("net11.0-android"))
            assertFalse(spec.arguments.contains(output.canonicalPath))
        }
    }

    @Test
    fun successfulProcessRegistersOnlyDeclaredArtifacts() {
        val root = temporaryFolder.newFolder("project")
        val output = root.resolve("Library/ScriptAssemblies")
        val executable = temporaryFolder.newFile("compiler")
        val adapter = adapter(
            executable = executable,
            expectedArtifacts = listOf("Game.dll"),
            processFactory = ScriptCompilerProcessFactory { spec ->
                staging(spec).resolve("Game.dll").writeText("compiled")
                FakeProcess(exitCode = 0)
            },
        )

        val result = ScriptCompilerRunner.run(adapter, request(root, output))

        assertEquals(ScriptCompileStatus.SUCCEEDED, result.status)
        assertTrue(result.committed)
        assertEquals("compiled", output.resolve("Game.dll").readText())
    }

    @Test
    fun nonzeroExitReturnsBoundedCompilerDiagnosticWithoutPublishing() {
        val root = temporaryFolder.newFolder("project")
        val output = root.resolve("Library/ScriptAssemblies").apply { mkdirs() }
        output.resolve("Game.dll").writeText("old")
        val adapter = adapter(
            executable = temporaryFolder.newFile("compiler"),
            expectedArtifacts = listOf("Game.dll"),
            processFactory = ScriptCompilerProcessFactory {
                FakeProcess(exitCode = 2, stderr = "CS1001: compiler failed")
            },
        )

        val result = ScriptCompilerRunner.run(adapter, request(root, output))

        assertEquals(ScriptCompileStatus.FAILED, result.status)
        assertEquals("SCRIPT_COMPILER_PROCESS_FAILED", result.diagnostics.single().code)
        assertEquals("old", output.resolve("Game.dll").readText())
    }

    @Test
    fun timeoutTerminatesProcessAndPreservesOutput() {
        val root = temporaryFolder.newFolder("project")
        val output = root.resolve("Library/ScriptAssemblies").apply { mkdirs() }
        output.resolve("Game.dll").writeText("old")
        val adapter = adapter(
            executable = temporaryFolder.newFile("compiler"),
            expectedArtifacts = listOf("Game.dll"),
            limits = ScriptCompilerProcessLimits(timeoutMillis = 5, pollMillis = 1),
            processFactory = ScriptCompilerProcessFactory { FakeProcess(exitCode = 0, pollsBeforeExit = Int.MAX_VALUE) },
        )

        val result = ScriptCompilerRunner.run(adapter, request(root, output))

        assertEquals(ScriptCompileStatus.FAILED, result.status)
        assertEquals("SCRIPT_COMPILER_PROCESS_TIMEOUT", result.diagnostics.single().code)
        assertEquals("old", output.resolve("Game.dll").readText())
    }

    @Test
    fun cancellationTerminatesProcessBeforePublication() {
        val root = temporaryFolder.newFolder("project")
        val cancellation = ScriptBuildCancellationSource()
        val adapter = adapter(
            executable = temporaryFolder.newFile("compiler"),
            expectedArtifacts = listOf("Game.dll"),
            processFactory = ScriptCompilerProcessFactory {
                cancellation.cancel()
                FakeProcess(exitCode = 0, pollsBeforeExit = Int.MAX_VALUE)
            },
        )

        val result = ScriptCompilerRunner.run(adapter, request(root), cancellation)

        assertEquals(ScriptCompileStatus.CANCELLED, result.status)
        assertFalse(result.committed)
        assertEquals("SCRIPT_COMPILE_CANCELLED", result.diagnostics.single().code)
    }

    @Test
    fun outputLimitFailsBeforePublishing() {
        val root = temporaryFolder.newFolder("project")
        val adapter = adapter(
            executable = temporaryFolder.newFile("compiler"),
            expectedArtifacts = listOf("Game.dll"),
            limits = ScriptCompilerProcessLimits(maxStdoutBytes = 4, maxStderrBytes = 4),
            processFactory = ScriptCompilerProcessFactory {
                FakeProcess(exitCode = 0, stdout = "too much output")
            },
        )

        val result = ScriptCompilerRunner.run(adapter, request(root), NoScriptBuildCancellation)

        assertEquals(ScriptCompileStatus.FAILED, result.status)
        assertEquals("SCRIPT_COMPILER_PROCESS_OUTPUT_LIMIT", result.diagnostics.single().code)
    }

    private fun adapter(
        executable: File,
        expectedArtifacts: List<String>,
        limits: ScriptCompilerProcessLimits = ScriptCompilerProcessLimits(),
        processFactory: ScriptCompilerProcessFactory,
    ) = ScriptCompilerProcessAdapter(
        descriptor = descriptor,
        executable = executable,
        expectedArtifacts = expectedArtifacts,
        limits = limits,
        processFactory = processFactory,
    )

    private fun request(
        root: File,
        output: File = root.resolve("Library/ScriptAssemblies"),
    ) = ScriptCompileRequest(
        projectRoot = root,
        outputDirectory = output,
        targetFramework = ScriptRuntimePins.dotnet11CoreClrAndroid.targetFramework,
        plan = ScriptBuildPlan(
            status = ScriptBuildStatus.SUCCEEDED,
            inputFingerprint = "a".repeat(64),
        ),
    )

    private fun staging(spec: ScriptCompilerProcessSpec): File {
        val index = spec.arguments.indexOf("--output-directory")
        return File(spec.arguments[index + 1])
    }

    private class FakeProcess(
        override val exitCode: Int,
        stdout: String = "",
        stderr: String = "",
        private val pollsBeforeExit: Int = 0,
    ) : ScriptCompilerProcess {
        override val stdout: InputStream = ByteArrayInputStream(stdout.toByteArray())
        override val stderr: InputStream = ByteArrayInputStream(stderr.toByteArray())
        private var polls = 0
        var destroyed = false
            private set

        override fun waitFor(timeoutMillis: Long): Boolean = polls++ >= pollsBeforeExit

        override fun destroy() {
            destroyed = true
        }

        override fun destroyForcibly() {
            destroyed = true
        }
    }
}
