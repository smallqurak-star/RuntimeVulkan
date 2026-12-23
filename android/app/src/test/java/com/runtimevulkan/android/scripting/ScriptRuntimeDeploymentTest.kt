package com.runtimevulkan.android.scripting

import com.runtimevulkan.android.model.ProjectScriptRuntime
import org.junit.Assert.assertEquals
import org.junit.Test

class ScriptRuntimeDeploymentTest {
    private val target = ScriptRuntimeDeploymentTarget("arm64-v8a")
    private val packageDescriptor = ScriptRuntimePackageDescriptor(
        scriptAbiVersion = 1,
        runtimeId = ScriptRuntimePins.dotnet11CoreClrAndroid.runtimeId,
        runtimeVersion = ScriptRuntimePins.dotnet11CoreClrAndroid.runtimeVersion,
        compilerId = ScriptRuntimePins.dotnet11CoreClrAndroid.compilerId,
        compilerVersion = ScriptRuntimePins.dotnet11CoreClrAndroid.compilerVersion,
        artifactSha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
        licenseId = "MIT",
        artifactRelativePath = ScriptRuntimePins.artifactPath(ScriptRuntimePins.dotnet11CoreClrAndroid, "arm64-v8a"),
        available = true,
    )
    private val compilerDescriptor = ScriptCompilerDescriptor(
        id = ScriptRuntimePins.dotnet11CoreClrAndroid.compilerId,
        version = ScriptRuntimePins.dotnet11CoreClrAndroid.compilerVersion,
        runtimeId = ScriptRuntimePins.dotnet11CoreClrAndroid.runtimeId,
        target = "android-arm64-v8a",
    )

    @Test
    fun nativeOnlyDoesNotRequireARegisteredPackage() {
        val plan = policy().resolve(
            ProjectScriptRuntime.NONE,
            ScriptRuntimePackageRegistry(1),
            ScriptCompilerRegistry(),
        )

        assertEquals(ScriptRuntimeDeploymentStatus.NATIVE_ONLY, plan.status)
        assertEquals("SCRIPT_RUNTIME_NATIVE_ONLY", plan.diagnostics.single().code)
    }

    @Test
    fun managedRuntimeNeedsBothPackageAndCompiler() {
        val packages = ScriptRuntimePackageRegistry(1)
        packages.register(packageDescriptor)

        val plan = policy().resolve(
            ProjectScriptRuntime.MANAGED_ADAPTER,
            packages,
            ScriptCompilerRegistry(),
        )

        assertEquals(ScriptRuntimeDeploymentStatus.COMPILER_UNAVAILABLE, plan.status)
        assertEquals("SCRIPT_RUNTIME_COMPILER_UNAVAILABLE", plan.diagnostics.single().code)
    }

    @Test
    fun targetPathAndRuntimeIdMustMatch() {
        val packages = ScriptRuntimePackageRegistry(1)
        packages.register(packageDescriptor.copy(artifactRelativePath = "runtime-packages/x86_64/managed-adapter.rvpackage"))
        val compiler = testCompiler()

        val plan = policy().resolve(
            ProjectScriptRuntime.MANAGED_ADAPTER,
            packages,
            ScriptCompilerRegistry(listOf(compiler)),
        )

        assertEquals(ScriptRuntimeDeploymentStatus.INVALID_PACKAGE, plan.status)
        assertEquals("SCRIPT_RUNTIME_TARGET_MISMATCH", plan.diagnostics.single().code)
    }

    @Test
    fun matchingPackageAndCompilerAreReady() {
        val packages = ScriptRuntimePackageRegistry(1)
        packages.register(packageDescriptor)

        val plan = policy().resolve(
            ProjectScriptRuntime.MANAGED_ADAPTER,
            packages,
            ScriptCompilerRegistry(listOf(testCompiler())),
        )

        assertEquals(ScriptRuntimeDeploymentStatus.READY, plan.status)
        assertEquals(packageDescriptor.artifactRelativePath, plan.artifactRelativePath)
        assertEquals(packageDescriptor.artifactSha256, plan.artifactSha256)
    }

    @Test
    fun compilerIdentityAndVersionMustMatchPackage() {
        val packages = ScriptRuntimePackageRegistry(1)
        packages.register(packageDescriptor)
        val mismatchedCompiler = object : ScriptCompilerAdapter {
            override val descriptor = compilerDescriptor.copy(version = "0.2.0")

            override fun compile(
                request: ScriptCompileRequest,
                transaction: ScriptOutputTransaction,
                cancellation: ScriptBuildCancellation,
            ): ScriptCompileResult = ScriptCompileResult(ScriptCompileStatus.SUCCEEDED)
        }

        val plan = policy().resolve(
            ProjectScriptRuntime.MANAGED_ADAPTER,
            packages,
            ScriptCompilerRegistry(listOf(mismatchedCompiler)),
        )

        assertEquals(ScriptRuntimeDeploymentStatus.INVALID_PACKAGE, plan.status)
        assertEquals("SCRIPT_RUNTIME_COMPILER_VERSION_MISMATCH", plan.diagnostics.single().code)
    }

    @Test
    fun compilerTargetMustMatchDeploymentAbi() {
        val packages = ScriptRuntimePackageRegistry(1)
        packages.register(packageDescriptor)
        val compiler = object : ScriptCompilerAdapter {
            override val descriptor = compilerDescriptor.copy(target = "android-x86_64")

            override fun compile(
                request: ScriptCompileRequest,
                transaction: ScriptOutputTransaction,
                cancellation: ScriptBuildCancellation,
            ): ScriptCompileResult = ScriptCompileResult(ScriptCompileStatus.SUCCEEDED)
        }

        val plan = policy().resolve(
            ProjectScriptRuntime.MANAGED_ADAPTER,
            packages,
            ScriptCompilerRegistry(listOf(compiler)),
        )

        assertEquals(ScriptRuntimeDeploymentStatus.INVALID_PACKAGE, plan.status)
        assertEquals("SCRIPT_RUNTIME_COMPILER_TARGET_MISMATCH", plan.diagnostics.single().code)
    }

    @Test
    fun packageMustMatchPinnedDotnetRuntimeTarget() {
        val packages = ScriptRuntimePackageRegistry(1)
        packages.register(packageDescriptor.copy(runtimeVersion = "10.0.0"))

        val plan = policy().resolve(
            ProjectScriptRuntime.MANAGED_ADAPTER,
            packages,
            ScriptCompilerRegistry(listOf(testCompiler())),
        )

        assertEquals(ScriptRuntimeDeploymentStatus.INVALID_PACKAGE, plan.status)
        assertEquals("SCRIPT_RUNTIME_PIN_MISMATCH", plan.diagnostics.single().code)
    }

    private fun policy() = ScriptRuntimeDeploymentPolicy(1, target)

    private fun testCompiler() = object : ScriptCompilerAdapter {
        override val descriptor = compilerDescriptor

        override fun compile(
            request: ScriptCompileRequest,
            transaction: ScriptOutputTransaction,
            cancellation: ScriptBuildCancellation,
        ): ScriptCompileResult = ScriptCompileResult(ScriptCompileStatus.SUCCEEDED)
    }
}
