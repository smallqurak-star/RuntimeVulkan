package com.runtimevulkan.android.scripting

import com.runtimevulkan.android.model.ProjectScriptRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScriptCompilerRegistryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val managedDescriptor = ScriptCompilerDescriptor(
        id = "pinned-test-adapter",
        version = "1",
        runtimeId = ProjectScriptRuntime.MANAGED_ADAPTER.wireValue,
        target = "unit-test",
    )

    @Test
    fun nativeOnlyProjectSkipsManagedCompilation() {
        val result = ScriptCompilerService.compile(
            registry = ScriptCompilerRegistry(),
            projectRuntime = ProjectScriptRuntime.NONE,
            request = request(),
        )

        assertEquals(ScriptCompileStatus.SKIPPED, result.status)
        assertFalse(result.committed)
        assertEquals("SCRIPT_COMPILER_SKIPPED_NATIVE_ONLY", result.diagnostics.single().code)
    }

    @Test
    fun managedProjectWithoutPinnedAdapterReturnsUnavailableDiagnostic() {
        val result = ScriptCompilerService.compile(
            registry = ScriptCompilerRegistry(),
            projectRuntime = ProjectScriptRuntime.MANAGED_ADAPTER,
            request = request(),
        )

        assertEquals(ScriptCompileStatus.FAILED, result.status)
        assertFalse(result.committed)
        assertEquals("SCRIPT_COMPILER_UNAVAILABLE", result.diagnostics.single().code)
        assertEquals(ScriptCompilerDiagnosticPhase.VALIDATION, result.diagnostics.single().phase)
    }

    @Test
    fun registeredAdapterIsSelectedByProjectRuntime() {
        val adapter = object : ScriptCompilerAdapter {
            override val descriptor = managedDescriptor

            override fun compile(
                request: ScriptCompileRequest,
                transaction: ScriptOutputTransaction,
                cancellation: ScriptBuildCancellation,
            ): ScriptCompileResult {
                transaction.artifactFile("Game.dll").writeText("compiled")
                transaction.registerArtifact("Game.dll")
                return ScriptCompileResult(ScriptCompileStatus.SUCCEEDED)
            }
        }
        val output = temporaryFolder.newFolder("project").resolve("Library/ScriptAssemblies")
        val result = ScriptCompilerService.compile(
            registry = ScriptCompilerRegistry(listOf(adapter)),
            projectRuntime = ProjectScriptRuntime.MANAGED_ADAPTER,
            request = request(output.parentFile.parentFile),
        )

        assertEquals(ScriptCompileStatus.SUCCEEDED, result.status)
        assertTrue(result.committed)
        assertTrue(output.resolve("Game.dll").isFile)
    }

    @Test(expected = IllegalStateException::class)
    fun duplicateRuntimeRegistrationIsRejected() {
        val first = object : ScriptCompilerAdapter {
            override val descriptor = managedDescriptor
            override fun compile(
                request: ScriptCompileRequest,
                transaction: ScriptOutputTransaction,
                cancellation: ScriptBuildCancellation,
            ): ScriptCompileResult = ScriptCompileResult(ScriptCompileStatus.FAILED)
        }
        val second = object : ScriptCompilerAdapter {
            override val descriptor = managedDescriptor.copy(id = "other")
            override fun compile(
                request: ScriptCompileRequest,
                transaction: ScriptOutputTransaction,
                cancellation: ScriptBuildCancellation,
            ): ScriptCompileResult = ScriptCompileResult(ScriptCompileStatus.FAILED)
        }

        ScriptCompilerRegistry(listOf(first, second))
    }

    private fun request(projectRoot: java.io.File = temporaryFolder.newFolder("project")): ScriptCompileRequest =
        ScriptCompileRequest(
            projectRoot = projectRoot,
            outputDirectory = projectRoot.resolve("Library/ScriptAssemblies"),
            plan = ScriptBuildPlan(
                status = ScriptBuildStatus.SUCCEEDED,
                inputFingerprint = "a".repeat(64),
            ),
        )
}
