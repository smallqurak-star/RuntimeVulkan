package com.runtimevulkan.android.scripting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptRuntimePackageTest {
    @Test
    fun validDescriptorRegistersAndSortsByRuntimeId() {
        val registry = ScriptRuntimePackageRegistry(expectedScriptAbiVersion = 1)
        registry.register(validPackage("z-runtime"))
        registry.register(validPackage("a-runtime"))

        assertEquals(listOf("a-runtime", "z-runtime"), registry.descriptors().map { it.runtimeId })
        assertTrue(registry.find("a-runtime")!!.available)
    }

    @Test
    fun packageAndScriptAbiMismatchesAreRejected() {
        val packageAbi = ScriptRuntimePackageValidator.validate(validPackage().copy(packageAbiVersion = 2), 1)
        val scriptAbi = ScriptRuntimePackageValidator.validate(validPackage().copy(scriptAbiVersion = 2), 1)

        assertEquals(ScriptRuntimePackageValidationCode.PACKAGE_ABI_MISMATCH, packageAbi.code)
        assertEquals(ScriptRuntimePackageValidationCode.SCRIPT_ABI_MISMATCH, scriptAbi.code)
    }

    @Test
    fun invalidHashAndTraversalPathAreRejected() {
        val invalidHash = ScriptRuntimePackageValidator.validate(validPackage().copy(artifactSha256 = "not-a-hash"), 1)
        val invalidPath = ScriptRuntimePackageValidator.validate(validPackage().copy(artifactRelativePath = "../escape.rvpackage"), 1)

        assertEquals(ScriptRuntimePackageValidationCode.INVALID_SHA256, invalidHash.code)
        assertEquals(ScriptRuntimePackageValidationCode.INVALID_PATH, invalidPath.code)
    }

    @Test
    fun missingIdentityIsRejected() {
        val result = ScriptRuntimePackageValidator.validate(validPackage().copy(licenseId = ""), 1)

        assertEquals(ScriptRuntimePackageValidationCode.MISSING_IDENTITY, result.code)
    }

    @Test(expected = IllegalStateException::class)
    fun duplicateRuntimeIdsAreRejected() {
        val registry = ScriptRuntimePackageRegistry(expectedScriptAbiVersion = 1)
        registry.register(validPackage("managed"))
        registry.register(validPackage("managed"))
    }

    private fun validPackage(runtimeId: String = "managed-adapter") = ScriptRuntimePackageDescriptor(
        scriptAbiVersion = 1,
        runtimeId = runtimeId,
        runtimeVersion = "0.1.0",
        compilerId = "pinned-compiler",
        compilerVersion = "0.1.0",
        artifactSha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
        licenseId = "MIT",
        artifactRelativePath = "runtime/$runtimeId.rvpackage",
        available = true,
    )
}
