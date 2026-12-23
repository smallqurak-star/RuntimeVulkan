package com.runtimevulkan.android.scripting

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScriptRuntimePackageArchiveVerifierTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()
    private val packageSequence = AtomicInteger()

    @Test
    fun verifiesSignedManifestArtifactAndMultipleLicenseNotices() {
        val keys = newKeyPair()
        val archive = packageArchive(keys)

        val result = verify(archive, keys)

        assertEquals(RuntimePackageArchiveVerificationCode.VERIFIED, result.code)
        assertTrue(result.verified)
        assertEquals("dotnet-coreclr-android", result.manifest!!.runtimeId)
        assertEquals("11.0.1", result.manifest.runtimeVersion)
        assertEquals("runtime-packages/arm64-v8a/coreclr.rvpackage", result.manifest.artifact.path)
        assertEquals(2, result.manifest.licenseNotices.size)
    }

    @Test
    fun rejectsChangedManifestAndWrongSigningKey() {
        val keys = newKeyPair()
        val parts = packageParts(keys)
        val changedManifest = parts.entries.map { (name, bytes) ->
            if (name == ScriptRuntimePackageArchiveVerifier.MANIFEST_ENTRY) {
                name to String(bytes, StandardCharsets.UTF_8).replace("11.0.1", "11.0.2").toByteArray(StandardCharsets.UTF_8)
            } else {
                name to bytes
            }
        }
        val changedArchive = writeZip("changed-manifest.rvpackage", changedManifest)
        val wrongKeyArchive = writeZip("wrong-key.rvpackage", parts.entries)

        assertEquals(RuntimePackageArchiveVerificationCode.INVALID_SIGNATURE, verify(changedArchive, keys).code)
        assertEquals(RuntimePackageArchiveVerificationCode.INVALID_SIGNATURE, verify(wrongKeyArchive, newKeyPair()).code)
    }

    @Test
    fun rejectsUnknownEntryAndDuplicateEntry() {
        val keys = newKeyPair()
        val parts = packageParts(keys)
        val withExtra = writeZip("extra-entry.rvpackage", parts.entries + ("extra.bin" to byteArrayOf(1)))
        val duplicateEntries = parts.entries + parts.entries.single { it.first == parts.artifactPath }
        val duplicateArchive = writeRawZip("duplicate-entry.rvpackage", duplicateEntries)

        assertEquals(RuntimePackageArchiveVerificationCode.ENTRY_SET_MISMATCH, verify(withExtra, keys).code)
        assertEquals(RuntimePackageArchiveVerificationCode.DUPLICATE_ENTRY, verify(duplicateArchive, keys).code)
    }

    @Test
    fun rejectsPathEscapeAndMalformedIdentity() {
        val keys = newKeyPair()
        val escaped = packageArchive(
            keys,
            artifactPath = "runtime-packages/arm64-v8a/../outside.rvpackage",
        )
        val malformedIdentity = packageArchive(keys, runtimeId = "bad runtime")

        assertEquals(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, verify(escaped, keys).code)
        assertEquals(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, verify(malformedIdentity, keys).code)
    }

    @Test
    fun rejectsAbiAndScriptAbiMismatch() {
        val keys = newKeyPair()
        val archive = packageArchive(keys)

        assertEquals(
            RuntimePackageArchiveVerificationCode.ABI_MISMATCH,
            verify(archive, keys, expectedAbi = "x86_64").code,
        )
        assertEquals(
            RuntimePackageArchiveVerificationCode.SCRIPT_ABI_MISMATCH,
            verify(archive, keys, expectedScriptAbiVersion = 2).code,
        )
    }

    @Test
    fun rejectsRuntimeOrCompilerIdentityThatDoesNotMatchThePin() {
        val keys = newKeyPair()
        val archive = packageArchive(keys)
        val wrongRuntimePin = ScriptRuntimePins.dotnet11CoreClrAndroid.copy(runtimeVersion = "11.0.2")

        assertEquals(
            RuntimePackageArchiveVerificationCode.IDENTITY_MISMATCH,
            verify(archive, keys, expectedPin = wrongRuntimePin).code,
        )
        val wrongCompilerPin = ScriptRuntimePins.dotnet11CoreClrAndroid.copy(compilerVersion = "11.0.102")
        assertEquals(
            RuntimePackageArchiveVerificationCode.IDENTITY_MISMATCH,
            verify(archive, keys, expectedPin = wrongCompilerPin).code,
        )
    }

    @Test
    fun rejectsPayloadSizeAndHashMismatch() {
        val keys = newKeyPair()
        val sizeMismatch = packageArchive(keys, artifactDeclaredSize = 11)
        val hashMismatch = packageArchive(keys, artifactDeclaredHash = "0".repeat(64))

        assertEquals(RuntimePackageArchiveVerificationCode.PAYLOAD_SIZE_MISMATCH, verify(sizeMismatch, keys).code)
        assertEquals(RuntimePackageArchiveVerificationCode.PAYLOAD_HASH_MISMATCH, verify(hashMismatch, keys).code)
    }

    @Test
    fun boundsArchiveAndExpandedPayloadSizes() {
        val keys = newKeyPair()
        val archive = packageArchive(keys)
        val archiveLimit = verify(archive, keys, maximumPackageBytes = archive.length() - 1)
        val oversizedManifestDeclaration = packageArchive(keys, artifactDeclaredSize = 16 * 1024 + 1L)
        val expandedBytes = ByteArray(64 * 1024)
        val expandedArchive = packageArchive(
            keys,
            artifactBytes = expandedBytes,
            artifactDeclaredSize = 1,
            artifactDeclaredHash = "0".repeat(64),
        )

        assertEquals(RuntimePackageArchiveVerificationCode.SIZE_LIMIT_EXCEEDED, archiveLimit.code)
        assertEquals(
            RuntimePackageArchiveVerificationCode.SIZE_LIMIT_EXCEEDED,
            verify(oversizedManifestDeclaration, keys, maximumPackageBytes = 16 * 1024).code,
        )
        assertEquals(
            RuntimePackageArchiveVerificationCode.SIZE_LIMIT_EXCEEDED,
            verify(expandedArchive, keys, maximumPackageBytes = 8 * 1024).code,
        )
    }

    @Test
    fun rejectsNonCanonicalManifestEncodingAndMissingLicenseNotice() {
        val keys = newKeyPair()
        val parts = packageParts(keys)
        val manifest = parts.entries.single { it.first == ScriptRuntimePackageArchiveVerifier.MANIFEST_ENTRY }.second
        val nonCanonical = writeZip(
            "crlf.rvpackage",
            parts.entries.map { (name, bytes) ->
                if (name == ScriptRuntimePackageArchiveVerifier.MANIFEST_ENTRY) {
                    name to String(manifest, StandardCharsets.UTF_8).replace("\n", "\r\n").toByteArray(StandardCharsets.UTF_8)
                } else {
                    name to bytes
                }
            },
        )
        val noLicenseManifest = buildManifest(
            abi = "arm64-v8a",
            scriptAbiVersion = 1,
            artifactPath = parts.artifactPath,
            artifactDeclaredSize = parts.artifactBytes.size.toLong(),
            artifactDeclaredHash = sha256(parts.artifactBytes),
            licenseNotices = emptyList(),
        )
        val missingNotice = writeZip(
            "no-license.rvpackage",
            listOf(
                ScriptRuntimePackageArchiveVerifier.MANIFEST_ENTRY to noLicenseManifest,
                ScriptRuntimePackageArchiveVerifier.SIGNATURE_ENTRY to sign(keys, noLicenseManifest),
                parts.artifactPath to parts.artifactBytes,
            ),
        )

        assertEquals(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, verify(nonCanonical, keys).code)
        assertEquals(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, verify(missingNotice, keys).code)
    }

    @Test
    fun verifiesV2SignedHostLayoutAndPayloads() {
        val keys = newKeyPair()
        val archive = v2PackageArchive(keys)

        val result = verify(archive, keys, maximumPackageBytes = 2 * 1024 * 1024)

        assertEquals(RuntimePackageArchiveVerificationCode.VERIFIED, result.code)
        assertEquals("android-coreclr-v1", result.manifest!!.hostLayout)
        assertEquals(9, result.manifest.hostFiles.size)
    }

    @Test
    fun rejectsV2HostLayoutWithoutAdjacentCoreLib() {
        val keys = newKeyPair()
        val archive = v2PackageArchive(
            keys,
            coreLibPath = "runtime-host/arm64-v8a/framework/System.Private.CoreLib.dll",
        )

        assertEquals(RuntimePackageArchiveVerificationCode.HOST_LAYOUT_MISMATCH, verify(archive, keys).code)
    }

    @Test
    fun rejectsV2HostLayoutWithMissingNativeDependency() {
        val keys = newKeyPair()
        val archive = v2PackageArchive(keys, omitNativeDependency = "libSystem.Native.so")

        assertEquals(RuntimePackageArchiveVerificationCode.HOST_LAYOUT_MISMATCH, verify(archive, keys).code)
    }

    @Test
    fun rejectsV2UnknownHostEntryThroughExactEntrySet() {
        val keys = newKeyPair()
        val valid = v2PackageParts(keys)
        val changed = valid.entries + ("runtime-host/arm64-v8a/native/unlisted.so" to byteArrayOf(1))
        val archive = writeZip("v2-extra-host-entry.rvpackage", changed)

        assertEquals(RuntimePackageArchiveVerificationCode.ENTRY_SET_MISMATCH, verify(archive, keys).code)
    }

    private fun verify(
        archive: File,
        keys: KeyPair,
        expectedPin: ScriptRuntimePin = ScriptRuntimePins.dotnet11CoreClrAndroid,
        expectedAbi: String = "arm64-v8a",
        expectedScriptAbiVersion: Int = 1,
        maximumPackageBytes: Long = 4 * 1024 * 1024,
    ) = ScriptRuntimePackageArchiveVerifier.verify(
        archive = archive,
        signingKey = keys.public,
        expectedPin = expectedPin,
        expectedAbi = expectedAbi,
        expectedScriptAbiVersion = expectedScriptAbiVersion,
        maximumPackageBytes = maximumPackageBytes,
    )

    private fun packageArchive(
        keys: KeyPair,
        abi: String = "arm64-v8a",
        scriptAbiVersion: Int = 1,
        runtimeId: String = "dotnet-coreclr-android",
        artifactPath: String = "runtime-packages/$abi/coreclr.rvpackage",
        artifactBytes: ByteArray = "runtime-payload".toByteArray(StandardCharsets.UTF_8),
        artifactDeclaredSize: Long = artifactBytes.size.toLong(),
        artifactDeclaredHash: String = sha256(artifactBytes),
    ): File {
        val parts = packageParts(
            keys,
            abi,
            scriptAbiVersion,
            runtimeId,
            artifactPath,
            artifactBytes,
            artifactDeclaredSize,
            artifactDeclaredHash,
        )
        return writeZip("package-${packageSequence.incrementAndGet()}.rvpackage", parts.entries)
    }

    private fun v2PackageArchive(
        keys: KeyPair,
        coreLibPath: String = "runtime-host/arm64-v8a/native/System.Private.CoreLib.dll",
        omitNativeDependency: String? = null,
    ): File = writeZip(
        "v2-package-${packageSequence.incrementAndGet()}.rvpackage",
        v2PackageParts(keys, coreLibPath, omitNativeDependency).entries,
    )

    private fun v2PackageParts(
        keys: KeyPair,
        coreLibPath: String = "runtime-host/arm64-v8a/native/System.Private.CoreLib.dll",
        omitNativeDependency: String? = null,
    ): PackageParts {
        val artifactPath = "runtime-packages/arm64-v8a/coreclr.rvpackage"
        val artifactBytes = "runtime-payload".toByteArray(StandardCharsets.UTF_8)
        val hostFiles = listOf(
            "CORECLR|runtime-host/arm64-v8a/native/libcoreclr.so",
            "CORELIB|$coreLibPath",
            "NATIVE_DEPENDENCY|runtime-host/arm64-v8a/native/libclrjit.so",
            "NATIVE_DEPENDENCY|runtime-host/arm64-v8a/native/libSystem.Native.so",
            "NATIVE_DEPENDENCY|runtime-host/arm64-v8a/native/libSystem.Globalization.Native.so",
            "NATIVE_DEPENDENCY|runtime-host/arm64-v8a/native/libSystem.IO.Compression.Native.so",
            "NATIVE_DEPENDENCY|runtime-host/arm64-v8a/native/libSystem.Security.Cryptography.Native.Android.so",
            "FRAMEWORK|runtime-host/arm64-v8a/framework/Microsoft.NETCore.App.deps.json",
            "FRAMEWORK|runtime-host/arm64-v8a/framework/System.Runtime.dll",
        ).filterNot { omitNativeDependency != null && it.endsWith("|runtime-host/arm64-v8a/native/$omitNativeDependency") }
            .map { it to "host-payload".toByteArray(StandardCharsets.UTF_8) }
            .sortedBy { it.first.substringAfter('|') }
        val licenses = listOf(
            "licenses/MIT.txt" to "MIT license text".toByteArray(StandardCharsets.UTF_8),
            "licenses/THIRD-PARTY-NOTICES.txt" to "Third-party notices".toByteArray(StandardCharsets.UTF_8),
        )
        val manifestLines = mutableListOf(
            "RVPKG-MANIFEST-2",
            "packageAbiVersion=1",
            "scriptAbiVersion=1",
            "runtimeId=dotnet-coreclr-android",
            "runtimeVersion=11.0.1",
            "compilerId=dotnet-sdk",
            "compilerVersion=11.0.101",
            "abi=arm64-v8a",
            "artifact=$artifactPath|${artifactBytes.size}|${sha256(artifactBytes)}",
            "hostLayout=android-coreclr-v1",
        )
        manifestLines += hostFiles.map { (record, bytes) ->
            val (role, path) = record.split('|')
            "hostFile=$role|$path|${bytes.size}|${sha256(bytes)}"
        }
        manifestLines += licenses.sortedBy { it.first }.map { (path, bytes) ->
            "license=$path|${bytes.size}|${sha256(bytes)}"
        }
        val manifest = (manifestLines.joinToString("\n") + "\n").toByteArray(StandardCharsets.UTF_8)
        val entries = listOf(
            ScriptRuntimePackageArchiveVerifier.MANIFEST_ENTRY to manifest,
            ScriptRuntimePackageArchiveVerifier.SIGNATURE_ENTRY to sign(keys, manifest),
            artifactPath to artifactBytes,
        ) + hostFiles.map { (record, bytes) -> record.substringAfter('|') to bytes } + licenses
        return PackageParts(entries, artifactPath, artifactBytes)
    }

    private fun packageParts(
        keys: KeyPair,
        abi: String = "arm64-v8a",
        scriptAbiVersion: Int = 1,
        runtimeId: String = "dotnet-coreclr-android",
        artifactPath: String = "runtime-packages/$abi/coreclr.rvpackage",
        artifactBytes: ByteArray = "runtime-payload".toByteArray(StandardCharsets.UTF_8),
        artifactDeclaredSize: Long = artifactBytes.size.toLong(),
        artifactDeclaredHash: String = sha256(artifactBytes),
    ): PackageParts {
        val licenseNotices = listOf(
            "licenses/MIT.txt" to "MIT license text".toByteArray(StandardCharsets.UTF_8),
            "licenses/THIRD-PARTY-NOTICES.txt" to "Third-party notices".toByteArray(StandardCharsets.UTF_8),
        )
        val manifest = buildManifest(
            abi = abi,
            scriptAbiVersion = scriptAbiVersion,
            artifactPath = artifactPath,
            artifactDeclaredSize = artifactDeclaredSize,
            artifactDeclaredHash = artifactDeclaredHash,
            runtimeId = runtimeId,
            licenseNotices = licenseNotices,
        )
        val entries = listOf(
            ScriptRuntimePackageArchiveVerifier.MANIFEST_ENTRY to manifest,
            ScriptRuntimePackageArchiveVerifier.SIGNATURE_ENTRY to sign(keys, manifest),
            artifactPath to artifactBytes,
        ) + licenseNotices
        return PackageParts(entries, artifactPath, artifactBytes)
    }

    private fun buildManifest(
        abi: String,
        scriptAbiVersion: Int,
        artifactPath: String,
        artifactDeclaredSize: Long,
        artifactDeclaredHash: String,
        runtimeId: String = "dotnet-coreclr-android",
        licenseNotices: List<Pair<String, ByteArray>>,
    ): ByteArray {
        val lines = mutableListOf(
            "RVPKG-MANIFEST-1",
            "packageAbiVersion=1",
            "scriptAbiVersion=$scriptAbiVersion",
            "runtimeId=$runtimeId",
            "runtimeVersion=11.0.1",
            "compilerId=dotnet-sdk",
            "compilerVersion=11.0.101",
            "abi=$abi",
            "artifact=$artifactPath|$artifactDeclaredSize|$artifactDeclaredHash",
        )
        lines += licenseNotices.sortedBy { it.first }.map { (path, bytes) ->
            "license=$path|${bytes.size}|${sha256(bytes)}"
        }
        return (lines.joinToString("\n") + "\n").toByteArray(StandardCharsets.UTF_8)
    }

    private fun writeZip(name: String, entries: List<Pair<String, ByteArray>>): File {
        val file = temporaryFolder.newFile(name)
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            entries.forEach { (path, bytes) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    private fun writeRawZip(name: String, entries: List<Pair<String, ByteArray>>): File {
        val file = temporaryFolder.newFile(name)
        val localEntries = ByteArrayOutputStream()
        val centralDirectory = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        DataOutputStream(localEntries).use { localOutput ->
            entries.forEach { (entryName, content) ->
                val nameBytes = entryName.toByteArray(StandardCharsets.UTF_8)
                val crc = CRC32().apply { update(content) }.value.toInt()
                offsets += localEntries.size()
                writeLeInt(localOutput, 0x04034b50)
                writeLeShort(localOutput, 20)
                writeLeShort(localOutput, 0)
                writeLeShort(localOutput, 0)
                writeLeShort(localOutput, 0)
                writeLeShort(localOutput, 0)
                writeLeInt(localOutput, crc)
                writeLeInt(localOutput, content.size)
                writeLeInt(localOutput, content.size)
                writeLeShort(localOutput, nameBytes.size)
                writeLeShort(localOutput, 0)
                localOutput.write(nameBytes)
                localOutput.write(content)
            }
        }
        val centralStart = localEntries.size()
        DataOutputStream(centralDirectory).use { directoryOutput ->
            entries.forEachIndexed { index, (name, content) ->
                val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
                val crc = CRC32().apply { update(content) }.value.toInt()
                writeLeInt(directoryOutput, 0x02014b50)
                writeLeShort(directoryOutput, 20)
                writeLeShort(directoryOutput, 20)
                writeLeShort(directoryOutput, 0)
                writeLeShort(directoryOutput, 0)
                writeLeShort(directoryOutput, 0)
                writeLeShort(directoryOutput, 0)
                writeLeInt(directoryOutput, crc)
                writeLeInt(directoryOutput, content.size)
                writeLeInt(directoryOutput, content.size)
                writeLeShort(directoryOutput, nameBytes.size)
                writeLeShort(directoryOutput, 0)
                writeLeShort(directoryOutput, 0)
                writeLeShort(directoryOutput, 0)
                writeLeShort(directoryOutput, 0)
                writeLeInt(directoryOutput, 0)
                writeLeInt(directoryOutput, offsets[index])
                directoryOutput.write(nameBytes)
            }
        }
        val centralBytes = centralDirectory.toByteArray()
        DataOutputStream(file.outputStream().buffered()).use { output ->
            output.write(localEntries.toByteArray())
            output.write(centralBytes)
            writeLeInt(output, 0x06054b50)
            writeLeShort(output, 0)
            writeLeShort(output, 0)
            writeLeShort(output, entries.size)
            writeLeShort(output, entries.size)
            writeLeInt(output, centralBytes.size)
            writeLeInt(output, centralStart)
            writeLeShort(output, 0)
        }
        return file
    }

    private fun writeLeShort(output: DataOutputStream, value: Int) {
        output.write(value and 0xff)
        output.write((value ushr 8) and 0xff)
    }

    private fun writeLeInt(output: DataOutputStream, value: Int) {
        output.write(value and 0xff)
        output.write((value ushr 8) and 0xff)
        output.write((value ushr 16) and 0xff)
        output.write((value ushr 24) and 0xff)
    }

    private fun sign(keys: KeyPair, manifest: ByteArray): ByteArray =
        Signature.getInstance("SHA256withRSA").run {
            initSign(keys.private)
            update(manifest)
            sign()
        }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private data class PackageParts(
        val entries: List<Pair<String, ByteArray>>,
        val artifactPath: String,
        val artifactBytes: ByteArray,
    )
}
