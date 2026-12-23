package com.runtimevulkan.android.scripting

import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScriptCompilerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val descriptor = ScriptCompilerDescriptor(
        id = "test-adapter",
        version = "0",
        runtimeId = "test",
        target = "unit-test",
    )

    @Test
    fun successfulAdapterPublishesCompleteOutputAndMetadata() {
        val root = temporaryFolder.newFolder("project")
        val output = root.resolve("Library/ScriptAssemblies")
        val plan = successfulPlan()
        val result = ScriptCompilerRunner.run(
            adapter = writingAdapter(descriptor, "Game.dll" to "assembly-bytes"),
            request = ScriptCompileRequest(root, output, plan),
        )

        assertEquals(ScriptCompileStatus.SUCCEEDED, result.status)
        assertTrue(result.committed)
        assertNotNull(result.output)
        assertEquals(listOf("Game.dll"), result.output!!.artifacts.map { it.relativePath })
        assertEquals("assembly-bytes", output.resolve("Game.dll").readText())
        assertFalse(root.listFiles()!!.any { it.name.startsWith(".ScriptAssemblies.staging-") })
    }

    @Test
    fun failedAdapterRollsBackAndPreservesPreviousPublishedOutput() {
        val root = temporaryFolder.newFolder("project")
        val output = root.resolve("Library/ScriptAssemblies").apply { mkdirs() }
        output.resolve("Game.dll").writeText("old-assembly")
        val plan = successfulPlan()
        val adapter = object : ScriptCompilerAdapter {
            override val descriptor = this@ScriptCompilerTest.descriptor

            override fun compile(
                request: ScriptCompileRequest,
                transaction: ScriptOutputTransaction,
                cancellation: ScriptBuildCancellation,
            ): ScriptCompileResult {
                transaction.artifactFile("Game.dll").writeText("new-assembly")
                return ScriptCompileResult(
                    status = ScriptCompileStatus.FAILED,
                    diagnostics = listOf(
                        ScriptCompilerDiagnostic(
                            ScriptDiagnosticSeverity.ERROR,
                            "CS1001",
                            ScriptCompilerDiagnosticPhase.COMPILATION,
                            relativePath = "Assets/Scripts/Game.cs",
                            line = 3,
                            column = 7,
                            message = "test compiler error",
                        ),
                    ),
                )
            }
        }

        val result = ScriptCompilerRunner.run(adapter, ScriptCompileRequest(root, output, plan))

        assertEquals(ScriptCompileStatus.FAILED, result.status)
        assertFalse(result.committed)
        assertEquals("old-assembly", output.resolve("Game.dll").readText())
        assertEquals("CS1001", result.diagnostics.single().code)
        assertEquals(ScriptCompilerDiagnosticPhase.COMPILATION, result.diagnostics.single().phase)
        assertFalse(root.listFiles()!!.any { it.name.startsWith(".ScriptAssemblies.staging-") })
    }

    @Test
    fun backupMoveFailurePreservesPreviousPublishedOutput() {
        val root = temporaryFolder.newFolder("project")
        val output = root.resolve("Library/ScriptAssemblies").apply { mkdirs() }
        output.resolve("Game.dll").writeText("old-assembly")
        val transaction = ScriptOutputTransaction.begin(output) { _, _ ->
            throw IOException("injected backup move failure")
        }

        try {
            transaction.artifactFile("Game.dll").writeText("new-assembly")

            val result = runCatching { transaction.commit("a".repeat(64)) }

            assertTrue(result.isFailure)
            assertEquals("old-assembly", output.resolve("Game.dll").readText())
            assertFalse(root.listFiles()!!.any {
                it.name.startsWith(".ScriptAssemblies.staging-") ||
                    it.name.startsWith(".ScriptAssemblies.backup-")
            })
        } finally {
            transaction.close()
        }
    }

    @Test
    fun stagingMoveFailureRestoresPreviousPublishedOutput() {
        val root = temporaryFolder.newFolder("project")
        val output = root.resolve("Library/ScriptAssemblies").apply { mkdirs() }
        output.resolve("Game.dll").writeText("old-assembly")
        var moveCount = 0
        val transaction = ScriptOutputTransaction.begin(output) { source, target ->
            moveCount++
            if (moveCount == 2) throw IOException("injected staging move failure")
            Files.move(source.toPath(), target.toPath())
        }

        try {
            transaction.artifactFile("Game.dll").writeText("new-assembly")

            val result = runCatching { transaction.commit("a".repeat(64)) }

            assertTrue(result.isFailure)
            assertEquals("old-assembly", output.resolve("Game.dll").readText())
            assertEquals(3, moveCount)
            assertFalse(root.listFiles()!!.any {
                it.name.startsWith(".ScriptAssemblies.staging-") ||
                    it.name.startsWith(".ScriptAssemblies.backup-")
            })
        } finally {
            transaction.close()
        }
    }

    @Test
    fun cancellationDoesNotPublishStagedArtifacts() {
        val root = temporaryFolder.newFolder("project")
        val output = root.resolve("Library/ScriptAssemblies")
        val plan = successfulPlan()
        val cancellation = ScriptBuildCancellationSource()
        val adapter = object : ScriptCompilerAdapter {
            override val descriptor = this@ScriptCompilerTest.descriptor

            override fun compile(
                request: ScriptCompileRequest,
                transaction: ScriptOutputTransaction,
                cancellation: ScriptBuildCancellation,
            ): ScriptCompileResult {
                transaction.artifactFile("Game.dll").writeText("partial")
                cancellationSource.cancel()
                cancellation.throwIfCancelled()
                error("unreachable")
            }

            private val cancellationSource = cancellation
        }

        val result = ScriptCompilerRunner.run(adapter, ScriptCompileRequest(root, output, plan), cancellation)

        assertEquals(ScriptCompileStatus.CANCELLED, result.status)
        assertFalse(result.committed)
        assertFalse(output.exists())
        assertFalse(root.listFiles()!!.any { it.name.startsWith(".ScriptAssemblies.staging-") })
    }

    @Test
    fun unsafeArtifactPathFailsWithoutPublishing() {
        val root = temporaryFolder.newFolder("project")
        val output = root.resolve("Library/ScriptAssemblies")
        val plan = successfulPlan()
        val adapter = writingAdapter(descriptor, "../escape.dll" to "bad")

        val result = ScriptCompilerRunner.run(adapter, ScriptCompileRequest(root, output, plan))

        assertEquals(ScriptCompileStatus.FAILED, result.status)
        assertFalse(result.committed)
        assertEquals("SCRIPT_COMPILE_INVALID_OUTPUT", result.diagnostics.single().code)
        assertFalse(root.resolve("Library/escape.dll").exists())
    }

    @Test
    fun upToDatePlanSkipsAdapterAndDoesNotTouchOutput() {
        val root = temporaryFolder.newFolder("project")
        val output = root.resolve("Library/ScriptAssemblies").apply { mkdirs() }
        output.resolve("Game.dll").writeText("existing")
        val plan = successfulPlan().copy(status = ScriptBuildStatus.UP_TO_DATE)
        var called = false
        val adapter = object : ScriptCompilerAdapter {
            override val descriptor = this@ScriptCompilerTest.descriptor

            override fun compile(
                request: ScriptCompileRequest,
                transaction: ScriptOutputTransaction,
                cancellation: ScriptBuildCancellation,
            ): ScriptCompileResult {
                called = true
                return ScriptCompileResult(ScriptCompileStatus.SUCCEEDED)
            }
        }

        val result = ScriptCompilerRunner.run(adapter, ScriptCompileRequest(root, output, plan))

        assertEquals(ScriptCompileStatus.UP_TO_DATE, result.status)
        assertFalse(called)
        assertFalse(result.committed)
        assertEquals("existing", output.resolve("Game.dll").readText())
    }

    private fun successfulPlan(): ScriptBuildPlan = ScriptBuildPlan(
        status = ScriptBuildStatus.SUCCEEDED,
        inputFingerprint = "a".repeat(64),
    )

    private fun writingAdapter(
        descriptor: ScriptCompilerDescriptor,
        artifact: Pair<String, String>,
    ): ScriptCompilerAdapter = object : ScriptCompilerAdapter {
        override val descriptor = descriptor

        override fun compile(
            request: ScriptCompileRequest,
            transaction: ScriptOutputTransaction,
            cancellation: ScriptBuildCancellation,
        ): ScriptCompileResult {
            transaction.artifactFile(artifact.first).writeText(artifact.second)
            transaction.registerArtifact(artifact.first)
            return ScriptCompileResult(ScriptCompileStatus.SUCCEEDED)
        }
    }
}
