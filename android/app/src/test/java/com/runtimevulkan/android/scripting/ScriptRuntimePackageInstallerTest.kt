package com.runtimevulkan.android.scripting

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScriptRuntimePackageInstallerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val keys: KeyPair by lazy {
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    }

    @Test
    fun installsOnlyVerifiedPayloadsAndWritesActivePointer() {
        val root = temporaryFolder.newFolder("private-packages")
        val artifact = "first-runtime-payload".toByteArray(StandardCharsets.UTF_8)
        val archive = packageArchive("valid.rvpackage", artifact)

        val result = installer(root).install(archive)

        assertEquals(RuntimePackageInstallCode.INSTALLED, result.code)
        assertTrue(result.succeeded)
        assertArrayEquals(artifact, result.artifact!!.readBytes())
        assertTrue(File(result.directory, "licenses/MIT.txt").isFile)
        val activePointer = pointerFile(root)
        assertTrue(activePointer.isFile)
        assertTrue(activePointer.readText().contains("current=installed/dotnet-coreclr-android/11.0.1/arm64-v8a/"))
        assertEquals(0, root.listFiles()!!.count { it.name.startsWith(".incoming-") || it.name.startsWith(".extract-") })
    }

    @Test
    fun installSwitchesActivePackageAndRollbackRestoresPreviousVersion() {
        val root = temporaryFolder.newFolder("private-packages")
        val firstBytes = "runtime-v1".toByteArray(StandardCharsets.UTF_8)
        val secondBytes = "runtime-v2".toByteArray(StandardCharsets.UTF_8)
        val first = installer(root).install(packageArchive("first.rvpackage", firstBytes))
        val firstPointer = pointerFile(root).readText()
        val second = installer(root).install(packageArchive("second.rvpackage", secondBytes))

        assertEquals(RuntimePackageInstallCode.INSTALLED, first.code)
        assertEquals(RuntimePackageInstallCode.INSTALLED, second.code)
        val firstDirectory = first.directory ?: error("First install did not return its directory.")
        val secondDirectory = second.directory ?: error("Second install did not return its directory.")
        val secondPointer = pointerFile(root).readText()
        assertTrue(secondPointer.contains("current=${secondDirectory.relativeTo(root).invariantSeparatorsPath}"))
        assertTrue(secondPointer.contains("previous=${firstDirectory.relativeTo(root).invariantSeparatorsPath}"))

        val rollback = installer(root).rollback()

        assertEquals(RuntimePackageInstallCode.ROLLED_BACK, rollback.code)
        val rollbackArtifact = rollback.artifact ?: error("Rollback did not return its artifact.")
        assertArrayEquals(firstBytes, rollbackArtifact.readBytes())
        val rolledBackPointer = pointerFile(root).readText()
        assertTrue(rolledBackPointer.contains("current=${firstDirectory.relativeTo(root).invariantSeparatorsPath}"))
        assertTrue(rolledBackPointer.contains("previous=${secondDirectory.relativeTo(root).invariantSeparatorsPath}"))
        assertFalse(rollbackArtifact.readBytes().contentEquals(secondBytes))
    }

    @Test
    fun pointerCommitFailurePreservesOldActivePackageAndCleansNewVersion() {
        val root = temporaryFolder.newFolder("private-packages")
        var failCommit = false
        val injectedWriter: (File, ByteArray) -> Unit = { pointer, bytes ->
            if (failCommit) throw IllegalStateException("injected pointer failure")
            val temp = File(pointer.parentFile, ".${pointer.name}-${UUID.randomUUID()}")
            temp.writeBytes(bytes)
            Files.move(temp.toPath(), pointer.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
        val packageInstaller = installer(root, injectedWriter)
        val first = packageInstaller.install(packageArchive("first.rvpackage", "old".toByteArray()))
        val pointerBeforeFailure = pointerFile(root).readBytes()
        failCommit = true

        val failed = packageInstaller.install(packageArchive("second.rvpackage", "new".toByteArray()))

        assertEquals(RuntimePackageInstallCode.ACTIVATION_FAILED, failed.code)
        assertArrayEquals(pointerBeforeFailure, pointerFile(root).readBytes())
        assertArrayEquals("old".toByteArray(), first.artifact!!.readBytes())
        assertEquals(1, File(root, "installed/dotnet-coreclr-android/11.0.1/arm64-v8a").listFiles()!!.size)
    }

    @Test
    fun invalidSignatureDoesNotCreateOrReplaceActivePointer() {
        val root = temporaryFolder.newFolder("private-packages")
        val valid = packageArchive("valid.rvpackage", "valid".toByteArray())
        val invalid = packageArchive("invalid.rvpackage", "invalid".toByteArray(), newKeyPair())
        val packageInstaller = installer(root)
        val first = packageInstaller.install(valid)
        val pointerBefore = pointerFile(root).readBytes()

        val rejected = packageInstaller.install(invalid)

        assertEquals(RuntimePackageInstallCode.VERIFICATION_FAILED, rejected.code)
        assertEquals(RuntimePackageArchiveVerificationCode.INVALID_SIGNATURE, rejected.verificationCode)
        assertArrayEquals(pointerBefore, pointerFile(root).readBytes())
        assertTrue(first.succeeded)
    }

    @Test
    fun scriptAbiChangeActivatesNewPackageWithoutIncompatibleRollbackTarget() {
        val root = temporaryFolder.newFolder("private-packages")
        val first = installer(root).install(packageArchive("abi1.rvpackage", "abi-one".toByteArray()))
        val pointerBefore = pointerFile(root).readBytes()
        val incompatible = installer(root, expectedScriptAbiVersion = 2)
            .install(packageArchive("abi2.rvpackage", "abi-two".toByteArray(), scriptAbiVersion = 2))

        assertEquals(RuntimePackageInstallCode.INSTALLED, incompatible.code)
        assertFalse(pointerBefore.contentEquals(pointerFile(root).readBytes()))
        assertArrayEquals("abi-one".toByteArray(), first.artifact!!.readBytes())
        assertArrayEquals("abi-two".toByteArray(), incompatible.artifact!!.readBytes())
        assertTrue(pointerFile(root).readText().contains("previous=\n"))
        assertEquals(RuntimePackageInstallCode.NO_ROLLBACK_TARGET, installer(root, expectedScriptAbiVersion = 2).rollback().code)
        assertEquals(2, File(root, "installed/dotnet-coreclr-android/11.0.1/arm64-v8a").listFiles()!!.size)
    }

    @Test
    fun rollbackRejectsActiveDirectorySymlink() {
        val root = temporaryFolder.newFolder("private-packages")
        val outside = temporaryFolder.newFolder("outside-active")
        assumeTrue(
            runCatching {
                Files.createSymbolicLink(File(root, "active").toPath(), outside.toPath())
            }.isSuccess,
        )

        val rollback = installer(root).rollback()

        assertEquals(RuntimePackageInstallCode.ACTIVATION_FAILED, rollback.code)
        assertEquals(0, outside.listFiles()!!.size)
    }

    @Test
    fun invalidPolicyPathIdentityDoesNotCreateStorage() {
        val root = temporaryFolder.newFolder("private-packages")
        val invalidPin = ScriptRuntimePins.dotnet11CoreClrAndroid.copy(runtimeId = "../outside")
        val packageInstaller = ScriptRuntimePackageInstaller(
            privateRoot = root,
            signingKey = keys.public,
            expectedPin = invalidPin,
            expectedAbi = "arm64-v8a",
            expectedScriptAbiVersion = 1,
            maximumPackageBytes = 1024 * 1024,
        )

        val result = packageInstaller.rollback()

        assertEquals(RuntimePackageInstallCode.INVALID_POLICY, result.code)
        assertEquals(0, root.listFiles()!!.size)
    }

    @Test
    fun v2InstallExtractsHostFilesAndPersistsHostReceiptRecords() {
        val root = temporaryFolder.newFolder("private-packages")
        val archive = v2PackageArchive("host.rvpackage")

        val result = installer(root).install(archive)

        assertEquals(RuntimePackageInstallCode.INSTALLED, result.code)
        val directory = result.directory ?: error("v2 install directory is missing")
        assertTrue(File(directory, "runtime-host/arm64-v8a/native/libcoreclr.so").isFile)
        assertTrue(File(directory, "runtime-host/arm64-v8a/native/System.Private.CoreLib.dll").isFile)
        assertTrue(File(directory, "runtime-host/arm64-v8a/framework/Microsoft.NETCore.App.deps.json").isFile)
        val receipt = File(directory, ".runtime-package-receipt").readText()
        assertTrue(receipt.startsWith("RVPKG-INSTALL-2\n"))
        assertTrue(receipt.contains("hostLayout=android-coreclr-v1"))
        assertTrue(receipt.contains("hostFileCount=9"))
    }

    @Test
    fun tamperedV2HostFileRejectsExistingVersionDirectory() {
        val root = temporaryFolder.newFolder("private-packages")
        val archive = v2PackageArchive("host-tamper.rvpackage")
        val installed = installer(root).install(archive)
        val directory = installed.directory ?: error("v2 install directory is missing")
        File(directory, "runtime-host/arm64-v8a/native/libcoreclr.so").writeBytes(byteArrayOf(9, 9, 9))

        val rejected = installer(root).install(archive)

        assertEquals(RuntimePackageInstallCode.EXTRACTION_FAILED, rejected.code)
    }

    @Test
    fun metadataOnlyInspectionReportsActivePackageWithoutTrustRootOrCodeExecution() {
        val root = temporaryFolder.newFolder("private-packages")
        val installed = installer(root).install(packageArchive("inspect.rvpackage", "inspect".toByteArray()))
        assertEquals(RuntimePackageInstallCode.INSTALLED, installed.code)

        val inspection = ScriptRuntimePackageInstaller(
            privateRoot = root,
            expectedPin = ScriptRuntimePins.dotnet11CoreClrAndroid,
            expectedAbi = "arm64-v8a",
            expectedScriptAbiVersion = 1,
            maximumPackageBytes = 1024 * 1024,
        ).inspectActive()

        assertEquals(RuntimePackageActiveInspectionCode.ACTIVE, inspection.code)
        assertEquals("dotnet-coreclr-android", inspection.manifest!!.runtimeId)
        assertFalse(inspection.manifest.hostFiles.isNotEmpty())
    }

    @Test
    fun metadataOnlyInspectionReportsNoActivePackageWithoutCreatingStorage() {
        val root = temporaryFolder.newFolder("private-packages")
        val storage = File(root, "missing-runtime-storage")

        val inspection = ScriptRuntimePackageInstaller(
            privateRoot = storage,
            expectedPin = ScriptRuntimePins.dotnet11CoreClrAndroid,
            expectedAbi = "arm64-v8a",
            expectedScriptAbiVersion = 1,
            maximumPackageBytes = 1024 * 1024,
        ).inspectActive()

        assertEquals(RuntimePackageActiveInspectionCode.NO_ACTIVE_PACKAGE, inspection.code)
        assertFalse(storage.exists())
    }

    private fun installer(
        root: File,
        pointerWriter: ((File, ByteArray) -> Unit)? = null,
        expectedScriptAbiVersion: Int = 1,
    ): ScriptRuntimePackageInstaller = if (pointerWriter == null) {
        ScriptRuntimePackageInstaller(
            privateRoot = root,
            signingKey = keys.public,
            expectedPin = ScriptRuntimePins.dotnet11CoreClrAndroid,
            expectedAbi = "arm64-v8a",
            expectedScriptAbiVersion = expectedScriptAbiVersion,
            maximumPackageBytes = 1024 * 1024,
        )
    } else {
        ScriptRuntimePackageInstaller(
            privateRoot = root,
            signingKey = keys.public,
            expectedPin = ScriptRuntimePins.dotnet11CoreClrAndroid,
            expectedAbi = "arm64-v8a",
            expectedScriptAbiVersion = expectedScriptAbiVersion,
            maximumPackageBytes = 1024 * 1024,
            pointerWriter = pointerWriter,
        )
    }

    private fun packageArchive(
        name: String,
        artifact: ByteArray,
        signer: KeyPair = keys,
        scriptAbiVersion: Int = 1,
    ): File {
        val license = "MIT notice".toByteArray(StandardCharsets.UTF_8)
        val artifactPath = "runtime-packages/arm64-v8a/coreclr.rvpackage"
        val artifactHash = sha256(artifact)
        val licenseHash = sha256(license)
        val manifest = (
            "RVPKG-MANIFEST-1\n" +
                "packageAbiVersion=1\n" +
                "scriptAbiVersion=$scriptAbiVersion\n" +
                "runtimeId=dotnet-coreclr-android\n" +
                "runtimeVersion=11.0.1\n" +
                "compilerId=dotnet-sdk\n" +
                "compilerVersion=11.0.101\n" +
                "abi=arm64-v8a\n" +
                "artifact=$artifactPath|${artifact.size}|$artifactHash\n" +
                "license=licenses/MIT.txt|${license.size}|$licenseHash\n"
            ).toByteArray(StandardCharsets.UTF_8)
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(signer.private)
            update(manifest)
            sign()
        }
        val file = temporaryFolder.newFile(name)
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            listOf(
                ScriptRuntimePackageArchiveVerifier.MANIFEST_ENTRY to manifest,
                ScriptRuntimePackageArchiveVerifier.SIGNATURE_ENTRY to signature,
                artifactPath to artifact,
                "licenses/MIT.txt" to license,
            ).forEach { (path, bytes) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    private fun v2PackageArchive(name: String): File {
        val artifact = "runtime-v2-payload".toByteArray(StandardCharsets.UTF_8)
        val hostBytes = "host-payload".toByteArray(StandardCharsets.UTF_8)
        val artifactPath = "runtime-packages/arm64-v8a/coreclr.rvpackage"
        val hostRecords = listOf(
            RuntimeHostFileRole.CORECLR to "runtime-host/arm64-v8a/native/libcoreclr.so",
            RuntimeHostFileRole.CORELIB to "runtime-host/arm64-v8a/native/System.Private.CoreLib.dll",
            RuntimeHostFileRole.NATIVE_DEPENDENCY to "runtime-host/arm64-v8a/native/libclrjit.so",
            RuntimeHostFileRole.NATIVE_DEPENDENCY to "runtime-host/arm64-v8a/native/libSystem.Native.so",
            RuntimeHostFileRole.NATIVE_DEPENDENCY to "runtime-host/arm64-v8a/native/libSystem.Globalization.Native.so",
            RuntimeHostFileRole.NATIVE_DEPENDENCY to "runtime-host/arm64-v8a/native/libSystem.IO.Compression.Native.so",
            RuntimeHostFileRole.NATIVE_DEPENDENCY to "runtime-host/arm64-v8a/native/libSystem.Security.Cryptography.Native.Android.so",
            RuntimeHostFileRole.FRAMEWORK to "runtime-host/arm64-v8a/framework/Microsoft.NETCore.App.deps.json",
            RuntimeHostFileRole.FRAMEWORK to "runtime-host/arm64-v8a/framework/System.Runtime.dll",
        ).sortedBy { it.second }
        val license = "MIT notice".toByteArray(StandardCharsets.UTF_8)
        val lines = mutableListOf(
            "RVPKG-MANIFEST-2",
            "packageAbiVersion=1",
            "scriptAbiVersion=1",
            "runtimeId=dotnet-coreclr-android",
            "runtimeVersion=11.0.1",
            "compilerId=dotnet-sdk",
            "compilerVersion=11.0.101",
            "abi=arm64-v8a",
            "artifact=$artifactPath|${artifact.size}|${sha256(artifact)}",
            "hostLayout=android-coreclr-v1",
        )
        lines += hostRecords.map { (role, path) ->
            "hostFile=$role|$path|${hostBytes.size}|${sha256(hostBytes)}"
        }
        lines += "license=licenses/MIT.txt|${license.size}|${sha256(license)}"
        val manifest = (lines.joinToString("\n") + "\n").toByteArray(StandardCharsets.UTF_8)
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keys.private)
            update(manifest)
            sign()
        }
        val file = temporaryFolder.newFile(name)
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            val entries = mutableListOf(
                ScriptRuntimePackageArchiveVerifier.MANIFEST_ENTRY to manifest,
                ScriptRuntimePackageArchiveVerifier.SIGNATURE_ENTRY to signature,
                artifactPath to artifact,
            )
            entries += hostRecords.map { (_, path) -> path to hostBytes }
            entries += "licenses/MIT.txt" to license
            entries.forEach { (path, bytes) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    private fun pointerFile(root: File): File =
        File(root, "active/dotnet-coreclr-android-dotnet-sdk-arm64-v8a.pointer")

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
}
