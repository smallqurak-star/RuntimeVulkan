package com.runtimevulkan.android.scripting

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScriptRuntimeArtifactVerifierTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val target = ScriptRuntimeDeploymentTarget("arm64-v8a")

    @Test
    fun verifiesActualBytesAtCanonicalTargetPath() {
        val root = temporaryFolder.newFolder("private")
        val artifact = File(root, "runtime-packages/arm64-v8a/coreclr.rvpackage").apply {
            parentFile!!.mkdirs()
            writeBytes("runtime-payload".toByteArray())
        }
        val result = ScriptRuntimeArtifactVerifier.verify(
            root,
            descriptor(artifact.relativeTo(root).invariantSeparatorsPath, sha256(artifact)),
            target,
            expectedScriptAbiVersion = 1,
        )

        assertEquals(ScriptRuntimeArtifactVerificationCode.CONTENT_VERIFIED, result.code)
        assertEquals(artifact.canonicalFile, result.canonicalFile)
        assertTrue(result.contentVerified)
        assertTrue(result.message.contains("signature is not checked"))
    }

    @Test
    fun missingArtifactIsNotContentVerified() {
        val root = temporaryFolder.newFolder("private")
        val result = ScriptRuntimeArtifactVerifier.verify(
            root,
            descriptor("runtime-packages/arm64-v8a/coreclr.rvpackage", "0".repeat(64)),
            target,
            expectedScriptAbiVersion = 1,
        )

        assertEquals(ScriptRuntimeArtifactVerificationCode.MISSING_FILE, result.code)
        assertFalse(result.contentVerified)
    }

    @Test
    fun rejectsHashMismatchAndOversizedArtifact() {
        val root = temporaryFolder.newFolder("private")
        val artifact = File(root, "runtime-packages/arm64-v8a/coreclr.rvpackage").apply {
            parentFile!!.mkdirs()
            writeBytes("actual".toByteArray())
        }
        val mismatch = ScriptRuntimeArtifactVerifier.verify(
            root,
            descriptor(artifact.relativeTo(root).invariantSeparatorsPath, "0".repeat(64)),
            target,
            expectedScriptAbiVersion = 1,
        )
        val oversized = ScriptRuntimeArtifactVerifier.verify(
            root,
            descriptor(artifact.relativeTo(root).invariantSeparatorsPath, sha256(artifact)),
            target,
            expectedScriptAbiVersion = 1,
            maximumArtifactBytes = 2,
        )

        assertEquals(ScriptRuntimeArtifactVerificationCode.HASH_MISMATCH, mismatch.code)
        assertEquals(ScriptRuntimeArtifactVerificationCode.SIZE_LIMIT_EXCEEDED, oversized.code)
    }

    @Test
    fun rejectsWrongTargetAbiAndCanonicalPathEscape() {
        val root = temporaryFolder.newFolder("private")
        val outside = temporaryFolder.newFile("external.rvpackage").apply { writeText("payload") }
        val abiMismatch = ScriptRuntimeArtifactVerifier.verify(
            root,
            descriptor("runtime-packages/x86_64/coreclr.rvpackage", "0".repeat(64)),
            target,
            expectedScriptAbiVersion = 1,
        )
        val targetDirectory = File(root, "runtime-packages/arm64-v8a").apply { mkdirs() }
        val linkedFile = File(targetDirectory, "coreclr.rvpackage")
        val symlinkCreated = runCatching {
            java.nio.file.Files.createSymbolicLink(linkedFile.toPath(), outside.toPath())
        }.isSuccess

        assertEquals(ScriptRuntimeArtifactVerificationCode.TARGET_PATH_MISMATCH, abiMismatch.code)
        if (symlinkCreated) {
            val escape = ScriptRuntimeArtifactVerifier.verify(
                root,
                descriptor("runtime-packages/arm64-v8a/coreclr.rvpackage", sha256(outside)),
                target,
                expectedScriptAbiVersion = 1,
            )
            assertEquals(ScriptRuntimeArtifactVerificationCode.PATH_ESCAPE, escape.code)
        }
    }

    @Test
    fun rejectsTargetAbiDirectorySymlinkOutsidePrivateRoot() {
        val root = temporaryFolder.newFolder("private")
        val outside = temporaryFolder.newFolder("outside")
        val artifact = File(outside, "coreclr.rvpackage").apply { writeText("payload") }
        val targetDirectory = File(root, "runtime-packages/arm64-v8a")
        targetDirectory.parentFile!!.mkdirs()
        assumeTrue(
            runCatching {
                java.nio.file.Files.createSymbolicLink(targetDirectory.toPath(), outside.toPath())
            }.isSuccess,
        )

        val result = ScriptRuntimeArtifactVerifier.verify(
            root,
            descriptor("runtime-packages/arm64-v8a/coreclr.rvpackage", sha256(artifact)),
            target,
            expectedScriptAbiVersion = 1,
        )

        assertEquals(ScriptRuntimeArtifactVerificationCode.PATH_ESCAPE, result.code)
    }

    @Test
    fun descriptorAbiMismatchIsRejectedBeforeFileRead() {
        val root = temporaryFolder.newFolder("private")
        val result = ScriptRuntimeArtifactVerifier.verify(
            root,
            descriptor("runtime-packages/arm64-v8a/coreclr.rvpackage", "0".repeat(64)).copy(scriptAbiVersion = 2),
            target,
            expectedScriptAbiVersion = 1,
        )

        assertEquals(ScriptRuntimeArtifactVerificationCode.INVALID_DESCRIPTOR, result.code)
    }

    private fun descriptor(path: String, hash: String) = ScriptRuntimePackageDescriptor(
        scriptAbiVersion = 1,
        runtimeId = "dotnet-coreclr-android",
        runtimeVersion = "11.0.1",
        compilerId = "dotnet-sdk",
        compilerVersion = "11.0.101",
        artifactSha256 = hash,
        licenseId = "MIT",
        artifactRelativePath = path,
        available = true,
    )

    private fun sha256(file: File): String = MessageDigest.getInstance("SHA-256")
        .digest(file.readBytes())
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
