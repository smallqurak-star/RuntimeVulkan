package com.runtimevulkan.android.scripting

import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class RuntimePackageArchiveFile(
    val path: String,
    val size: Long,
    val sha256: String,
)

data class RuntimePackageHostFile(
    val role: RuntimeHostFileRole,
    val file: RuntimePackageArchiveFile,
)

data class RuntimePackageArchiveManifest(
    val packageAbiVersion: Int,
    val scriptAbiVersion: Int,
    val runtimeId: String,
    val runtimeVersion: String,
    val compilerId: String,
    val compilerVersion: String,
    val abi: String,
    val artifact: RuntimePackageArchiveFile,
    val licenseNotices: List<RuntimePackageArchiveFile>,
    val hostLayout: String? = null,
    val hostFiles: List<RuntimePackageHostFile> = emptyList(),
)

enum class RuntimePackageArchiveVerificationCode {
    VERIFIED,
    INVALID_ARGUMENT,
    MISSING_ARCHIVE,
    SIZE_LIMIT_EXCEEDED,
    INVALID_ARCHIVE,
    TOO_MANY_ENTRIES,
    DUPLICATE_ENTRY,
    INVALID_MANIFEST,
    INVALID_SIGNATURE,
    ABI_MISMATCH,
    SCRIPT_ABI_MISMATCH,
    IDENTITY_MISMATCH,
    ENTRY_SET_MISMATCH,
    PAYLOAD_SIZE_MISMATCH,
    PAYLOAD_HASH_MISMATCH,
    HOST_LAYOUT_MISMATCH,
}

data class RuntimePackageArchiveVerification(
    val code: RuntimePackageArchiveVerificationCode,
    val message: String,
    val manifest: RuntimePackageArchiveManifest? = null,
    val manifestSha256: String? = null,
) {
    val verified: Boolean
        get() = code == RuntimePackageArchiveVerificationCode.VERIFIED
}

/**
 * Verifies a read-only .rvpackage archive. It never extracts or loads package code.
 *
 * The UTF-8 manifest is ASCII-only (and therefore canonical UTF-8), has LF line
 * endings and a final LF, and uses this ordered line format:
 *
 * RVPKG-MANIFEST-1 (artifact and license notices only), or
 * RVPKG-MANIFEST-2 (adds a signed Android host layout):
 * packageAbiVersion=1
 * scriptAbiVersion=<positive integer>
 * runtimeId=<identifier>
 * runtimeVersion=<version>
 * compilerId=<identifier>
 * compilerVersion=<version>
 * abi=<ABI>
 * artifact=<path>|<size>|<lowercase SHA-256>
 * hostLayout=android-coreclr-v1
 * hostFile=<role>|<path>|<size>|<lowercase SHA-256>
 * license=<path>|<size>|<lowercase SHA-256>
 *
 * At least one license line is required; multiple license lines are sorted by
 * path. The exact archive entries are this manifest, its binary RSA signature,
 * the artifact, every listed host file, and every listed license notice. The signature covers the raw
 * canonical manifest bytes using SHA256withRSA. [maximumPackageBytes] limits
 * both the compressed archive file and the total expanded bytes of all entries.
 */
object ScriptRuntimePackageArchiveVerifier {
    const val MANIFEST_ENTRY = "META-INF/runtime-package.manifest"
    const val SIGNATURE_ENTRY = "META-INF/runtime-package.sig"

    private const val MANIFEST_V1_HEADER = "RVPKG-MANIFEST-1"
    private const val MANIFEST_V2_HEADER = "RVPKG-MANIFEST-2"
    private const val HOST_LAYOUT_ID = "android-coreclr-v1"
    private const val PACKAGE_ABI_VERSION = 1
    private const val MAX_MANIFEST_BYTES = 64 * 1024
    private const val MAX_ENTRY_COUNT = 128
    private const val MAX_PATH_LENGTH = 512
    private const val MAX_IDENTITY_LENGTH = 128
    private const val MAX_VERSION_LENGTH = 64
    private val identifierPattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,$MAX_IDENTITY_LENGTH}")
    private val versionPattern = Regex("[0-9]+\\.[0-9]+\\.[0-9]+(?:[-+][A-Za-z0-9.-]+)?")
    private val abiPattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,31}")
    private val sha256Pattern = Regex("[0-9a-f]{64}")

    fun verify(
        archive: File,
        signingKey: PublicKey,
        expectedPin: ScriptRuntimePin,
        expectedAbi: String,
        expectedScriptAbiVersion: Int,
        maximumPackageBytes: Long,
    ): RuntimePackageArchiveVerification {
        if (signingKey !is RSAPublicKey || signingKey.modulus.bitLength() < 2048 || !abiPattern.matches(expectedAbi) ||
            expectedScriptAbiVersion <= 0 || maximumPackageBytes <= 0 || expectedAbi !in expectedPin.supportedAbis
        ) {
            return failure(
                RuntimePackageArchiveVerificationCode.INVALID_ARGUMENT,
                "An RSA public key, safe ABI, positive script ABI, and positive size limit are required.",
            )
        }
        if (!archive.isFile) {
            return failure(RuntimePackageArchiveVerificationCode.MISSING_ARCHIVE, "Runtime package archive is missing.")
        }
        return try {
            ZipFile(archive).use { zip ->
                verifyOpenedArchive(
                    zip,
                    archive.length(),
                    signingKey,
                    expectedPin,
                    expectedAbi,
                    expectedScriptAbiVersion,
                    maximumPackageBytes,
                )
            }
        } catch (rejection: VerificationFailure) {
            failure(rejection.code, rejection.message)
        } catch (error: Exception) {
            failure(
                RuntimePackageArchiveVerificationCode.INVALID_ARCHIVE,
                error.message ?: "Unable to read runtime package archive.",
            )
        }
    }

    /** Verifies an already-open archive so installers can extract from the same file handle. */
    internal fun verifyOpenedArchive(
        zip: ZipFile,
        compressedByteCount: Long,
        signingKey: PublicKey,
        expectedPin: ScriptRuntimePin,
        expectedAbi: String,
        expectedScriptAbiVersion: Int,
        maximumPackageBytes: Long,
    ): RuntimePackageArchiveVerification {
        if (signingKey !is RSAPublicKey || signingKey.modulus.bitLength() < 2048 ||
            !abiPattern.matches(expectedAbi) || expectedScriptAbiVersion <= 0 || maximumPackageBytes <= 0 ||
            expectedAbi !in expectedPin.supportedAbis || compressedByteCount < 0
        ) {
            return failure(RuntimePackageArchiveVerificationCode.INVALID_ARGUMENT, "Invalid runtime package verification policy.")
        }
        if (compressedByteCount > maximumPackageBytes) {
            return failure(
                RuntimePackageArchiveVerificationCode.SIZE_LIMIT_EXCEEDED,
                "Runtime package archive exceeds the configured size limit.",
            )
        }
        return try {
            verifyOpenedArchiveContents(zip, signingKey, expectedPin, expectedAbi, expectedScriptAbiVersion, maximumPackageBytes)
        } catch (rejection: VerificationFailure) {
            failure(rejection.code, rejection.message)
        } catch (error: Exception) {
            failure(
                RuntimePackageArchiveVerificationCode.INVALID_ARCHIVE,
                error.message ?: "Unable to read runtime package archive.",
            )
        }
    }

    private fun verifyOpenedArchiveContents(
        zip: ZipFile,
        signingKey: RSAPublicKey,
        expectedPin: ScriptRuntimePin,
        expectedAbi: String,
        expectedScriptAbiVersion: Int,
        maximumPackageBytes: Long,
    ): RuntimePackageArchiveVerification {
            val entries = linkedMapOf<String, ZipEntry>()
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                if (entry.name.length > MAX_PATH_LENGTH) {
                    reject(RuntimePackageArchiveVerificationCode.ENTRY_SET_MISMATCH, "Runtime package entry path is too long.")
                }
                if (entries.size >= MAX_ENTRY_COUNT) {
                    reject(RuntimePackageArchiveVerificationCode.TOO_MANY_ENTRIES, "Runtime package has too many entries.")
                }
                if (entry.isDirectory) {
                    reject(RuntimePackageArchiveVerificationCode.ENTRY_SET_MISMATCH, "Directory entries are not allowed in runtime packages.")
                }
                if (entry.method != ZipEntry.STORED && entry.method != ZipEntry.DEFLATED) {
                    reject(RuntimePackageArchiveVerificationCode.ENTRY_SET_MISMATCH, "Runtime package uses an unsupported ZIP method.")
                }
                if (entries.putIfAbsent(entry.name, entry) != null) {
                    reject(RuntimePackageArchiveVerificationCode.DUPLICATE_ENTRY, "Duplicate runtime package entry: ${entry.name}.")
                }
            }
            val manifestEntry = entries[MANIFEST_ENTRY]
                ?: reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package manifest is missing.")
            val signatureEntry = entries[SIGNATURE_ENTRY]
                ?: reject(RuntimePackageArchiveVerificationCode.INVALID_SIGNATURE, "Runtime package signature is missing.")

            val manifestBytes = zip.getInputStream(manifestEntry).use { readBounded(it, MAX_MANIFEST_BYTES) }
            val signatureLength = (signingKey.modulus.bitLength() + 7) / 8
            val signatureBytes = zip.getInputStream(signatureEntry).use { readBounded(it, signatureLength) }
            if (signatureBytes.size != signatureLength) {
                reject(RuntimePackageArchiveVerificationCode.INVALID_SIGNATURE, "Runtime package signature length is invalid.")
            }
            if (manifestBytes.size.toLong() + signatureBytes.size > maximumPackageBytes) {
                reject(RuntimePackageArchiveVerificationCode.SIZE_LIMIT_EXCEEDED, "Runtime package metadata exceeds the configured size limit.")
            }

            val manifest = parseManifest(manifestBytes)
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(signingKey)
            verifier.update(manifestBytes)
            if (!verifier.verify(signatureBytes)) {
                reject(RuntimePackageArchiveVerificationCode.INVALID_SIGNATURE, "Runtime package signature is invalid.")
            }
            if (manifest.abi != expectedAbi) {
                reject(RuntimePackageArchiveVerificationCode.ABI_MISMATCH, "Runtime package ABI does not match the requested target.")
            }
            if (manifest.scriptAbiVersion != expectedScriptAbiVersion) {
                reject(
                    RuntimePackageArchiveVerificationCode.SCRIPT_ABI_MISMATCH,
                    "Runtime package script ABI does not match the requested target.",
                )
            }
            if (manifest.runtimeId != expectedPin.runtimeId ||
                manifest.runtimeVersion != expectedPin.runtimeVersion ||
                manifest.compilerId != expectedPin.compilerId ||
                manifest.compilerVersion != expectedPin.compilerVersion
            ) {
                reject(
                    RuntimePackageArchiveVerificationCode.IDENTITY_MISMATCH,
                    "Runtime package identity does not match the configured pin.",
                )
            }

            val expectedPaths = buildSet {
                add(MANIFEST_ENTRY)
                add(SIGNATURE_ENTRY)
                add(manifest.artifact.path)
                manifest.hostFiles.forEach { add(it.file.path) }
                manifest.licenseNotices.forEach { add(it.path) }
            }
            if (entries.keys != expectedPaths) {
                reject(
                    RuntimePackageArchiveVerificationCode.ENTRY_SET_MISMATCH,
                    "Runtime package entries do not exactly match the signed manifest.",
                )
            }

            var expandedBytes = manifestBytes.size.toLong() + signatureBytes.size
            val payloads = listOf(manifest.artifact) +
                manifest.hostFiles.map { it.file } + manifest.licenseNotices
            for (payload in payloads) {
                if (payload.size > maximumPackageBytes - expandedBytes) {
                    reject(RuntimePackageArchiveVerificationCode.SIZE_LIMIT_EXCEEDED, "Runtime package payload exceeds the configured size limit.")
                }
                val actual = hashEntry(zip, entries.getValue(payload.path), maximumPackageBytes - expandedBytes)
                expandedBytes += actual.first
                if (actual.first != payload.size) {
                    reject(RuntimePackageArchiveVerificationCode.PAYLOAD_SIZE_MISMATCH, "Runtime package entry size does not match the manifest: ${payload.path}.")
                }
                if (actual.second != payload.sha256) {
                    reject(RuntimePackageArchiveVerificationCode.PAYLOAD_HASH_MISMATCH, "Runtime package entry hash does not match the manifest: ${payload.path}.")
                }
            }
            return RuntimePackageArchiveVerification(
                RuntimePackageArchiveVerificationCode.VERIFIED,
                "Runtime package signature, manifest, and payloads are valid.",
                manifest,
                sha256(manifestBytes),
            )
    }

    private fun parseManifest(bytes: ByteArray): RuntimePackageArchiveManifest {
        val decoded = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: Exception) {
            reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package manifest is not valid UTF-8.")
        }
        if (decoded.isEmpty() || !decoded.endsWith("\n") || decoded.contains('\r') || decoded.startsWith('\uFEFF') ||
            decoded.any { it.code !in 0x20..0x7e && it != '\n' }
        ) {
            reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package manifest is not in canonical UTF-8 form.")
        }
        val lines = decoded.dropLast(1).split('\n')
        val manifestVersion = when (lines.firstOrNull()) {
            MANIFEST_V1_HEADER -> 1
            MANIFEST_V2_HEADER -> 2
            else -> 0
        }
        if (lines.size < 10 || manifestVersion == 0) {
            reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package manifest header or required fields are missing.")
        }
        val fields = listOf(
            "packageAbiVersion",
            "scriptAbiVersion",
            "runtimeId",
            "runtimeVersion",
            "compilerId",
            "compilerVersion",
            "abi",
        )
        val values = fields.mapIndexed { index, key -> fieldValue(lines[index + 1], key) }
        val packageAbiVersion = values[0].takeIf { it == PACKAGE_ABI_VERSION.toString() }?.toIntOrNull()
        val scriptAbiVersion = values[1].takeIf(::isCanonicalPositiveInteger)?.toIntOrNull()
        val runtimeId = values[2]
        val runtimeVersion = values[3]
        val compilerId = values[4]
        val compilerVersion = values[5]
        val abi = values[6]
        if (packageAbiVersion != PACKAGE_ABI_VERSION || scriptAbiVersion == null || scriptAbiVersion <= 0 ||
            !identifierPattern.matches(runtimeId) || runtimeId.length > MAX_IDENTITY_LENGTH ||
            !identifierPattern.matches(compilerId) || compilerId.length > MAX_IDENTITY_LENGTH ||
            runtimeVersion.length > MAX_VERSION_LENGTH || !versionPattern.matches(runtimeVersion) ||
            compilerVersion.length > MAX_VERSION_LENGTH || !versionPattern.matches(compilerVersion) ||
            !abiPattern.matches(abi)
        ) {
            reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package identity or ABI fields are invalid.")
        }

        val artifact = parseRecord(fieldValue(lines[8], "artifact"), "runtime-packages/$abi/")
        var cursor = 9
        val hostLayout = if (manifestVersion == 2) {
            val layout = fieldValue(lines.getOrNull(cursor++) ?: "", "hostLayout")
            if (layout != HOST_LAYOUT_ID) {
                reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Unsupported runtime host layout: $layout")
            }
            layout
        } else {
            null
        }
        val hostFiles = mutableListOf<RuntimePackageHostFile>()
        while (manifestVersion == 2 && cursor < lines.size && lines[cursor].startsWith("hostFile=")) {
            hostFiles += parseHostFile(fieldValue(lines[cursor++], "hostFile"), abi)
        }
        if (manifestVersion == 2 && hostFiles.isEmpty()) {
            reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package host layout must list host files.")
        }
        if (hostFiles.map { it.file.path } != hostFiles.map { it.file.path }.sorted()) {
            reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package host files must be sorted by path.")
        }
        if (manifestVersion == 2) {
            val validation = RuntimeHostLayoutValidator.validate(
                RuntimeHostLayout(
                    layoutId = hostLayout!!,
                    abi = abi,
                    files = hostFiles.map { hostFile ->
                        RuntimeHostFile(
                            role = hostFile.role,
                            relativePath = hostFile.file.path,
                            size = hostFile.file.size,
                            sha256 = hostFile.file.sha256,
                        )
                    },
                ),
            )
            if (!validation.isValid) {
                reject(RuntimePackageArchiveVerificationCode.HOST_LAYOUT_MISMATCH, validation.message)
            }
        }
        val licenses = lines.drop(cursor).map { line ->
            parseRecord(fieldValue(line, "license"), "licenses/")
        }
        if (licenses.isEmpty() || licenses.size + hostFiles.size + 2 > MAX_ENTRY_COUNT ||
            licenses.map { it.path } != licenses.map { it.path }.sorted() ||
            (listOf(artifact.path) + hostFiles.map { it.file.path } + licenses.map { it.path }).toSet().size !=
            licenses.size + hostFiles.size + 1
        ) {
            reject(
                RuntimePackageArchiveVerificationCode.INVALID_MANIFEST,
                "Runtime package must list unique license notices in sorted path order.",
            )
        }
        return RuntimePackageArchiveManifest(
            packageAbiVersion = packageAbiVersion,
            scriptAbiVersion = scriptAbiVersion,
            runtimeId = runtimeId,
            runtimeVersion = runtimeVersion,
            compilerId = compilerId,
            compilerVersion = compilerVersion,
            abi = abi,
            artifact = artifact,
            licenseNotices = licenses,
            hostLayout = hostLayout,
            hostFiles = hostFiles,
        )
    }

    private fun fieldValue(line: String, key: String): String {
        val prefix = "$key="
        if (!line.startsWith(prefix) || line.length == prefix.length) {
            reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package manifest field is missing or out of order: $key.")
        }
        return line.substring(prefix.length)
    }

    private fun parseRecord(value: String, requiredPrefix: String): RuntimePackageArchiveFile {
        val parts = value.split('|')
        if (parts.size != 3) {
            reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package manifest entry record is invalid.")
        }
        val path = parts[0]
        val size = parts[1].takeIf(::isCanonicalPositiveInteger)?.toLongOrNull()
        val hash = parts[2]
        if (!isSafePath(path) || !path.startsWith(requiredPrefix) || path.length <= requiredPrefix.length ||
            size == null || size <= 0 || !sha256Pattern.matches(hash)
        ) {
            reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package manifest path, size, or hash is invalid.")
        }
        return RuntimePackageArchiveFile(path, size, hash)
    }

    private fun parseHostFile(value: String, abi: String): RuntimePackageHostFile {
        val parts = value.split('|')
        if (parts.size != 4) {
            reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package host file record is invalid.")
        }
        val role = try {
            RuntimeHostFileRole.valueOf(parts[0])
        } catch (_: IllegalArgumentException) {
            reject(RuntimePackageArchiveVerificationCode.INVALID_MANIFEST, "Runtime package host file role is invalid.")
        }
        val file = parseRecord(parts.drop(1).joinToString("|"), "runtime-host/$abi/")
        return RuntimePackageHostFile(role, file)
    }

    private fun isSafePath(path: String): Boolean {
        if (path.length > MAX_PATH_LENGTH || path.startsWith('/') || path.contains('\\') || path.contains(':')) return false
        val segments = path.split('/')
        return segments.none { it.isEmpty() || it == "." || it == ".." } &&
            segments.all { it.matches(Regex("[A-Za-z0-9._+-]+")) }
    }

    private fun isCanonicalPositiveInteger(value: String): Boolean =
        value.matches(Regex("[1-9][0-9]*"))

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun hashEntry(zip: ZipFile, entry: ZipEntry, remainingLimit: Long): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        zip.getInputStream(entry).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count.toLong() > remainingLimit - total) {
                    reject(RuntimePackageArchiveVerificationCode.SIZE_LIMIT_EXCEEDED, "Runtime package expanded payload exceeds the configured size limit.")
                }
                total += count
                digest.update(buffer, 0, count)
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return total to hash
    }

    private fun readBounded(input: InputStream, maximum: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream(minOf(maximum, 4096))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count > maximum - total) {
                reject(RuntimePackageArchiveVerificationCode.SIZE_LIMIT_EXCEEDED, "Runtime package metadata entry exceeds its size limit.")
            }
            total += count
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun failure(code: RuntimePackageArchiveVerificationCode, message: String) =
        RuntimePackageArchiveVerification(code, message)

    private fun reject(code: RuntimePackageArchiveVerificationCode, message: String): Nothing =
        throw VerificationFailure(code, message)

    private class VerificationFailure(
        val code: RuntimePackageArchiveVerificationCode,
        override val message: String,
    ) : Exception(message)
}
