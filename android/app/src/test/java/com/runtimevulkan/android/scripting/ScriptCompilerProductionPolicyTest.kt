package com.runtimevulkan.android.scripting

import com.runtimevulkan.android.model.ProjectScriptRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScriptCompilerProductionPolicyTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val pin = ScriptRuntimePins.dotnet11CoreClrAndroid
    private val policy = ScriptCompilerProductionPolicy(pin, "arm64-v8a")

    @Test
    fun nativeOnlyProjectIsSkippedWithoutLookingForAnAdapter() {
        val result = policy.resolve(ProjectScriptRuntime.NONE, ScriptCompilerRegistry())

        assertEquals(ScriptCompilerResolutionStatus.SKIPPED, result.status)
        assertEquals("SCRIPT_COMPILER_SKIPPED_NATIVE_ONLY", result.diagnostics.single().code)
    }

    @Test
    fun managedProjectWithoutPinnedAdapterIsUnavailable() {
        val result = policy.resolve(ProjectScriptRuntime.MANAGED_ADAPTER, ScriptCompilerRegistry())

        assertEquals(ScriptCompilerResolutionStatus.UNAVAILABLE, result.status)
        assertEquals("SCRIPT_COMPILER_PRODUCTION_UNAVAILABLE", result.diagnostics.single().code)
    }

    @Test
    fun adapterMustMatchAllPinnedIdentityFieldsAndTarget() {
        val mismatches = listOf(
            testDescriptor().copy(runtimeId = "other-runtime"),
            testDescriptor().copy(id = "other-compiler"),
            testDescriptor().copy(version = "11.0.102"),
            testDescriptor().copy(target = "android-x86_64"),
        )

        mismatches.forEachIndexed { index, descriptor ->
            val result = policy.resolve(
                ProjectScriptRuntime.MANAGED_ADAPTER,
                ScriptCompilerRegistry(listOf(testAdapter(descriptor))),
            )

            assertEquals(ScriptCompilerResolutionStatus.UNAVAILABLE, result.status)
            val expectedCode = if (index == 0) {
                "SCRIPT_COMPILER_PRODUCTION_UNAVAILABLE"
            } else {
                "SCRIPT_COMPILER_PRODUCTION_PIN_MISMATCH"
            }
            assertEquals(expectedCode, result.diagnostics.single().code)
        }
    }

    @Test
    fun matchingPinnedAdapterResolvesReady() {
        val result = policy.resolve(
            ProjectScriptRuntime.MANAGED_ADAPTER,
            ScriptCompilerRegistry(listOf(testAdapter(testDescriptor()))),
        )

        assertEquals(ScriptCompilerResolutionStatus.READY, result.status)
        assertEquals(pin.runtimeId, result.adapter!!.descriptor.runtimeId)
    }

    @Test
    fun compileRejectsUnpinnedTargetFrameworkBeforeAdapterRuns() {
        var invoked = false
        val adapter = object : ScriptCompilerAdapter {
            override val descriptor = testDescriptor()

            override fun compile(
                request: ScriptCompileRequest,
                transaction: ScriptOutputTransaction,
                cancellation: ScriptBuildCancellation,
            ): ScriptCompileResult {
                invoked = true
                return ScriptCompileResult(ScriptCompileStatus.SUCCEEDED)
            }
        }
        val root = temporaryFolder.newFolder("project")
        val result = policy.compile(
            projectRuntime = ProjectScriptRuntime.MANAGED_ADAPTER,
            registry = ScriptCompilerRegistry(listOf(adapter)),
            request = request(root, targetFramework = "netstandard2.1"),
        )

        assertEquals(ScriptCompileStatus.FAILED, result.status)
        assertEquals("SCRIPT_COMPILER_TARGET_FRAMEWORK_MISMATCH", result.diagnostics.single().code)
        assertTrue(!invoked)
    }

    @Test
    fun compileUsesPinnedFrameworkAndPublishesThroughRunner() {
        val root = temporaryFolder.newFolder("project")
        val result = policy.compile(
            projectRuntime = ProjectScriptRuntime.MANAGED_ADAPTER,
            registry = ScriptCompilerRegistry(listOf(testAdapter(testDescriptor()))),
            request = request(root, targetFramework = pin.targetFramework),
        )

        assertEquals(ScriptCompileStatus.SUCCEEDED, result.status)
        assertTrue(result.committed)
        assertTrue(root.resolve("Library/ScriptAssemblies/Game.dll").isFile)
    }

    private fun testDescriptor() = ScriptCompilerDescriptor(
        id = pin.compilerId,
        version = pin.compilerVersion,
        runtimeId = pin.runtimeId,
        target = "android-arm64-v8a",
    )

    private fun testAdapter(descriptor: ScriptCompilerDescriptor) = object : ScriptCompilerAdapter {
        override val descriptor = descriptor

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

    private fun request(root: java.io.File, targetFramework: String) = ScriptCompileRequest(
        projectRoot = root,
        outputDirectory = root.resolve("Library/ScriptAssemblies"),
        plan = ScriptBuildPlan(
            status = ScriptBuildStatus.SUCCEEDED,
            inputFingerprint = "a".repeat(64),
        ),
        targetFramework = targetFramework,
    )
}
