package com.runtimevulkan.android.scripting

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.PublicKey
import java.util.UUID
import java.util.zip.ZipFile

enum class RuntimePackageInstallCode {
    INSTALLED,
    ROLLED_BACK,
    INVALID_POLICY,
    MISSING_PACKAGE,
    COPY_FAILED,
    VERIFICATION_FAILED,
    EXTRACTION_FAILED,
    ACTIVATION_FAILED,
    NO_ROLLBACK_TARGET,
}

data class RuntimePackageInstallResult(
    val code: RuntimePackageInstallCode,
    val message: String,
    val directory: File? = null,
    val artifact: File? = null,
    val verificationCode: RuntimePackageArchiveVerificationCode? = null,
) {
    val succeeded: Boolean
        get() = code == RuntimePackageInstallCode.INSTALLED || code == RuntimePackageInstallCode.ROLLED_BACK
}

enum class RuntimePackageActiveInspectionCode {
    ACTIVE,
    NO_ACTIVE_PACKAGE,
    INVALID_POLICY,
    INVALID_STORAGE,
    INTEGRITY_FAILURE,
}

data class RuntimePackageActiveInspection(
    val code: RuntimePackageActiveInspectionCode,
    val message: String,
    val directory: File? = null,
    val manifest: RuntimePackageArchiveManifest? = null,
) {
    val active: Boolean
        get() = code == RuntimePackageActiveInspectionCode.ACTIVE
}

/**
 * Installs signed runtime packages below an application-private root. Keep one
 * instance per app process so install/rollback operations are serialized.
 * Production callers must supply a public key pinned by the APK, never one
 * obtained from a package or user-selected document.
 */
class ScriptRuntimePackageInstaller internal constructor(
    private val privateRoot: File,
    private val signingKey: PublicKey?,
    private val expectedPin: ScriptRuntimePin,
    private val expectedAbi: String,
    private val expectedScriptAbiVersion: Int,
    private val maximumPackageBytes: Long,
    private val pointerWriter: (File, ByteArray) -> Unit,
) {
    constructor(
        privateRoot: File,
        signingKey: PublicKey,
        expectedPin: ScriptRuntimePin,
        expectedAbi: String,
        expectedScriptAbiVersion: Int,
        maximumPackageBytes: Long,
    ) : this(
        privateRoot,
        signingKey,
        expectedPin,
        expectedAbi,
        expectedScriptAbiVersion,
        maximumPackageBytes,
        ::publishPointerAtomically,
    )

    /** Metadata-only constructor. It never verifies a new archive or loads code. */
    constructor(
        privateRoot: File,
        expectedPin: ScriptRuntimePin,
        expectedAbi: String,
        expectedScriptAbiVersion: Int,
        maximumPackageBytes: Long,
    ) : this(
        privateRoot,
        null,
        expectedPin,
        expectedAbi,
        expectedScriptAbiVersion,
        maximumPackageBytes,
        ::publishPointerAtomically,
    )

    @Synchronized
    fun install(sourceArchive: File): RuntimePackageInstallResult {
        if (!validPolicy(requireSigningKey = true)) {
            return result(RuntimePackageInstallCode.INVALID_POLICY, "Runtime package install policy is invalid.")
        }
        if (!sourceArchive.isFile) {
            return result(RuntimePackageInstallCode.MISSING_PACKAGE, "Runtime package source file is missing.")
        }

        val root = try {
            prepareRoot()
        } catch (error: Exception) {
            return result(RuntimePackageInstallCode.COPY_FAILED, error.message ?: "Unable to prepare private package storage.")
        }
        val stagedArchive = File(root, ".incoming-${UUID.randomUUID()}.rvpackage")
        var stagingDirectory: File? = null
        var newlyPublishedDirectory: File? = null
        var publishedByThisCall = false
        try {
            try {
                copyBoundedAndSync(sourceArchive, stagedArchive)
            } catch (error: Exception) {
                return result(RuntimePackageInstallCode.COPY_FAILED, error.message ?: "Unable to stage runtime package.")
            }

            var verification: RuntimePackageArchiveVerification? = null
            var installDirectory: File? = null
            var manifest: RuntimePackageArchiveManifest? = null
            var manifestHash: String? = null
            try {
                ZipFile(stagedArchive).use { zip ->
                    val verified = ScriptRuntimePackageArchiveVerifier.verifyOpenedArchive(
                        zip = zip,
                        compressedByteCount = stagedArchive.length(),
                        signingKey = checkNotNull(signingKey),
                        expectedPin = expectedPin,
                        expectedAbi = expectedAbi,
                        expectedScriptAbiVersion = expectedScriptAbiVersion,
                        maximumPackageBytes = maximumPackageBytes,
                    )
                    verification = verified
                    if (!verified.verified) return result(
                        RuntimePackageInstallCode.VERIFICATION_FAILED,
                        verified.message,
                        verificationCode = verified.code,
                    )
                    val acceptedManifest = verified.manifest
                        ?: return result(RuntimePackageInstallCode.VERIFICATION_FAILED, "Verified package manifest is unavailable.")
                    val acceptedHash = verified.manifestSha256
                        ?: return result(RuntimePackageInstallCode.VERIFICATION_FAILED, "Verified package manifest hash is unavailable.")
                    val relativeInstallPath = installRelativePath(acceptedManifest, acceptedHash)
                    val finalDirectory = resolveContained(root, relativeInstallPath)
                    manifest = acceptedManifest
                    manifestHash = acceptedHash
                    installDirectory = finalDirectory

                    if (finalDirectory.exists()) {
                        if (!validateInstalledDirectory(finalDirectory, acceptedManifest, acceptedHash)) {
                            return result(RuntimePackageInstallCode.EXTRACTION_FAILED, "Existing versioned package directory failed integrity checks.")
                        }
                    } else {
                        val temporaryDirectory = File(root, ".extract-${UUID.randomUUID()}")
                        if (!temporaryDirectory.mkdir()) {
                            return result(RuntimePackageInstallCode.EXTRACTION_FAILED, "Unable to create private extraction directory.")
                        }
                        stagingDirectory = temporaryDirectory
                        extractVerifiedPayloads(zip, temporaryDirectory, acceptedManifest)
                        writeReceipt(temporaryDirectory, acceptedManifest, acceptedHash)
                        ensureDirectoryChain(root, parentRelativePath(relativeInstallPath))
                        try {
                            Files.move(
                                temporaryDirectory.toPath(),
                                finalDirectory.toPath(),
                                StandardCopyOption.ATOMIC_MOVE,
                            )
                        } catch (error: AtomicMoveNotSupportedException) {
                            throw IllegalStateException("Filesystem does not support atomic package publication.", error)
                        }
                        stagingDirectory = null
                        newlyPublishedDirectory = finalDirectory
                        publishedByThisCall = true
                        if (!validateInstalledDirectory(finalDirectory, acceptedManifest, acceptedHash)) {
                            throw IllegalStateException("Published package failed post-move integrity checks.")
                        }
                    }
                }
            } catch (error: Exception) {
                if (publishedByThisCall) newlyPublishedDirectory?.deleteRecursively()
                return result(
                    RuntimePackageInstallCode.EXTRACTION_FAILED,
                    error.message ?: "Unable to extract runtime package.",
                    verificationCode = verification?.code,
                )
            }

            val acceptedManifest = manifest
                ?: return result(RuntimePackageInstallCode.EXTRACTION_FAILED, "Verified package manifest is unavailable.")
            val acceptedHash = manifestHash
                ?: return result(RuntimePackageInstallCode.EXTRACTION_FAILED, "Verified package manifest hash is unavailable.")
            val finalDirectory = installDirectory
                ?: return result(RuntimePackageInstallCode.EXTRACTION_FAILED, "Versioned package directory is unavailable.")
            val relativeInstallPath = installRelativePath(acceptedManifest, acceptedHash)
            try {
                ensureDirectoryChain(root, "active")
                val pointer = activePointerFile(root, acceptedManifest)
                val currentPointer = readPointer(pointer)
                var activeCanBeRollbackTarget = false
                if (currentPointer != null) {
                    val activeDirectory = resolveContained(root, currentPointer.current)
                    val activeReceipt = readReceipt(activeDirectory)
                    require(activeReceipt.manifest.runtimeId == expectedPin.runtimeId &&
                        activeReceipt.manifest.runtimeVersion == expectedPin.runtimeVersion &&
                        activeReceipt.manifest.compilerId == expectedPin.compilerId &&
                        activeReceipt.manifest.compilerVersion == expectedPin.compilerVersion &&
                        activeReceipt.manifest.abi == expectedAbi &&
                        validateInstalledDirectory(activeDirectory, activeReceipt.manifest, activeReceipt.manifestSha256)
                    ) { "Current runtime package failed integrity checks; refusing to replace its pointer." }
                    activeCanBeRollbackTarget = activeReceipt.manifest.packageAbiVersion == 1 &&
                        activeReceipt.manifest.scriptAbiVersion == expectedScriptAbiVersion
                }
                val previous = if (currentPointer?.current == relativeInstallPath) {
                    currentPointer.previous
                } else if (activeCanBeRollbackTarget) {
                    currentPointer?.current
                } else {
                    null
                }
                val pointerBytes = encodePointer(relativeInstallPath, previous)
                ensureDirectoryChain(root, "active")
                pointerWriter(activePointerFile(root, acceptedManifest), pointerBytes)
            } catch (error: Exception) {
                if (publishedByThisCall) newlyPublishedDirectory?.deleteRecursively()
                return result(
                    RuntimePackageInstallCode.ACTIVATION_FAILED,
                    error.message ?: "Unable to atomically activate runtime package.",
                )
            }
            return RuntimePackageInstallResult(
                RuntimePackageInstallCode.INSTALLED,
                "Verified runtime package was installed and activated.",
                finalDirectory,
                resolveContained(finalDirectory, acceptedManifest.artifact.path),
                verification?.code,
            )
        } finally {
            stagedArchive.delete()
            stagingDirectory?.deleteRecursively()
        }
    }

    @Synchronized
    fun rollback(): RuntimePackageInstallResult {
        if (!validPolicy(requireSigningKey = true)) {
            return result(RuntimePackageInstallCode.INVALID_POLICY, "Runtime package install policy is invalid.")
        }
        val root = try {
            prepareRoot()
        } catch (error: Exception) {
            return result(RuntimePackageInstallCode.ACTIVATION_FAILED, error.message ?: "Unable to prepare private package storage.")
        }
        val pointer = try {
            ensureDirectoryChain(root, "active")
            activePointerFile(root, expectedPin.runtimeId, expectedPin.compilerId, expectedAbi)
        } catch (error: Exception) {
            return result(RuntimePackageInstallCode.ACTIVATION_FAILED, error.message ?: "Active package storage path is unsafe.")
        }
        val current = try {
            readPointer(pointer)
        } catch (error: Exception) {
            return result(RuntimePackageInstallCode.ACTIVATION_FAILED, error.message ?: "Active package pointer is invalid.")
        } ?: return result(RuntimePackageInstallCode.NO_ROLLBACK_TARGET, "No active runtime package is installed.")
        val previousPath = current.previous
            ?: return result(RuntimePackageInstallCode.NO_ROLLBACK_TARGET, "No previous runtime package is available for rollback.")
        val previousDirectory = try {
            resolveContained(root, previousPath)
        } catch (error: Exception) {
            return result(RuntimePackageInstallCode.ACTIVATION_FAILED, error.message ?: "Previous package path is unsafe.")
        }
        val previousReceipt = try {
            readReceipt(previousDirectory)
        } catch (error: Exception) {
            return result(RuntimePackageInstallCode.EXTRACTION_FAILED, error.message ?: "Previous package receipt is invalid.")
        }
        if (previousReceipt.manifest.runtimeId != expectedPin.runtimeId ||
            previousReceipt.manifest.runtimeVersion != expectedPin.runtimeVersion ||
            previousReceipt.manifest.compilerId != expectedPin.compilerId ||
            previousReceipt.manifest.compilerVersion != expectedPin.compilerVersion ||
            previousReceipt.manifest.abi != expectedAbi ||
            previousReceipt.manifest.scriptAbiVersion != expectedScriptAbiVersion ||
            !validateInstalledDirectory(previousDirectory, previousReceipt.manifest, previousReceipt.manifestSha256)
        ) {
            return result(RuntimePackageInstallCode.EXTRACTION_FAILED, "Previous runtime package failed pin or content checks.")
        }
        return try {
            ensureDirectoryChain(root, "active")
            pointerWriter(activePointerFile(root, expectedPin.runtimeId, expectedPin.compilerId, expectedAbi), encodePointer(previousPath, current.current))
            RuntimePackageInstallResult(
                RuntimePackageInstallCode.ROLLED_BACK,
                "Active runtime package was rolled back.",
                previousDirectory,
                resolveContained(previousDirectory, previousReceipt.manifest.artifact.path),
            )
        } catch (error: Exception) {
            result(RuntimePackageInstallCode.ACTIVATION_FAILED, error.message ?: "Unable to atomically roll back runtime package.")
        }
    }

    /**
     * Reads and integrity-checks the active private package without a trust
     * root, extraction, native load, compiler start, or managed execution.
     * The receipt and payload hashes are checked so callers can distinguish
     * absent, corrupt, and structurally valid installed metadata.
     */
    @Synchronized
    fun inspectActive(): RuntimePackageActiveInspection {
        if (!validPolicy(requireSigningKey = false)) {
            return RuntimePackageActiveInspection(
                RuntimePackageActiveInspectionCode.INVALID_POLICY,
                "Runtime package metadata policy is invalid.",
            )
        }
        val absoluteRoot = privateRoot.absoluteFile
        if (!absoluteRoot.exists()) {
            return RuntimePackageActiveInspection(
                RuntimePackageActiveInspectionCode.NO_ACTIVE_PACKAGE,
                "Runtime package storage does not exist.",
            )
        }
        val root = try {
            prepareRoot()
        } catch (error: Exception) {
            return RuntimePackageActiveInspection(
                RuntimePackageActiveInspectionCode.INVALID_STORAGE,
                error.message ?: "Runtime package storage is invalid.",
            )
        }
        val pointer = try {
            activePointerFile(root, expectedPin.runtimeId, expectedPin.compilerId, expectedAbi)
        } catch (error: Exception) {
            return RuntimePackageActiveInspection(
                RuntimePackageActiveInspectionCode.INVALID_STORAGE,
                error.message ?: "Active runtime pointer path is invalid.",
            )
        }
        val activePointer = try {
            readPointer(pointer)
        } catch (error: Exception) {
            return RuntimePackageActiveInspection(
                RuntimePackageActiveInspectionCode.INTEGRITY_FAILURE,
                error.message ?: "Active runtime pointer is invalid.",
            )
        } ?: return RuntimePackageActiveInspection(
            RuntimePackageActiveInspectionCode.NO_ACTIVE_PACKAGE,
            "No active runtime package is installed.",
        )
        val directory = try {
            resolveContained(root, activePointer.current)
        } catch (error: Exception) {
            return RuntimePackageActiveInspection(
                RuntimePackageActiveInspectionCode.INTEGRITY_FAILURE,
                error.message ?: "Active runtime package path is invalid.",
            )
        }
        return try {
            val receipt = readReceipt(directory)
            require(receipt.manifest.runtimeId == expectedPin.runtimeId)
            require(receipt.manifest.runtimeVersion == expectedPin.runtimeVersion)
            require(receipt.manifest.compilerId == expectedPin.compilerId)
            require(receipt.manifest.compilerVersion == expectedPin.compilerVersion)
            require(receipt.manifest.abi == expectedAbi)
            require(validateInstalledDirectory(directory, receipt.manifest, receipt.manifestSha256))
            RuntimePackageActiveInspection(
                RuntimePackageActiveInspectionCode.ACTIVE,
                "Active runtime package metadata and payload hashes are valid.",
                directory,
                receipt.manifest,
            )
        } catch (error: Exception) {
            RuntimePackageActiveInspection(
                RuntimePackageActiveInspectionCode.INTEGRITY_FAILURE,
                error.message ?: "Active runtime package failed integrity checks.",
            )
        }
    }

    private fun validPolicy(requireSigningKey: Boolean): Boolean =
        (!requireSigningKey || signingKey != null) &&
        expectedAbi in expectedPin.supportedAbis &&
            expectedPin.supportedAbis.isNotEmpty() &&
            expectedPin.supportedAbis.all { it.matches(ABI_PATTERN) } &&
            expectedPin.runtimeId.matches(IDENTIFIER_PATTERN) &&
            expectedPin.runtimeVersion.length <= MAX_VERSION_LENGTH && VERSION_PATTERN.matches(expectedPin.runtimeVersion) &&
            expectedPin.compilerId.matches(IDENTIFIER_PATTERN) &&
            expectedPin.compilerVersion.length <= MAX_VERSION_LENGTH && VERSION_PATTERN.matches(expectedPin.compilerVersion) &&
            expectedPin.targetFramework.matches(SAFE_PATH_SEGMENT) &&
            expectedScriptAbiVersion > 0 && maximumPackageBytes > 0

    private fun prepareRoot(): File {
        val absolute = privateRoot.absoluteFile
        if (Files.isSymbolicLink(absolute.toPath())) throw IllegalStateException("Private package root cannot be a symbolic link.")
        if (!absolute.exists() && !absolute.mkdirs()) throw IllegalStateException("Unable to create private package root.")
        if (!absolute.isDirectory || Files.isSymbolicLink(absolute.toPath())) {
            throw IllegalStateException("Private package root is not a regular directory.")
        }
        return absolute.canonicalFile
    }

    private fun copyBoundedAndSync(source: File, target: File) {
        FileInputStream(source).use { input ->
            if (!target.createNewFile()) throw IllegalStateException("Unable to reserve private package staging file.")
            FileOutputStream(target, false).use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count.toLong() > maximumPackageBytes - total) {
                        throw IllegalStateException("Runtime package source exceeds the configured size limit.")
                    }
                    output.write(buffer, 0, count)
                    total += count
                }
                output.fd.sync()
            }
        }
    }

    private fun extractVerifiedPayloads(
        zip: ZipFile,
        destination: File,
        manifest: RuntimePackageArchiveManifest,
    ) {
        val entries = allPayloads(manifest)
        var expandedBytes = 0L
        for (payload in entries) {
            val outputFile = resolveContained(destination, payload.path)
            val parentPath = parentRelativePath(payload.path)
            if (parentPath.isNotEmpty()) ensureDirectoryChain(destination, parentPath)
            if (!outputFile.createNewFile()) throw IllegalStateException("Runtime package contains a duplicate output path.")
            val zipEntry = zip.getEntry(payload.path) ?: throw IllegalStateException("Verified package entry disappeared: ${payload.path}")
            val digest = MessageDigest.getInstance("SHA-256")
            var entryBytes = 0L
            zip.getInputStream(zipEntry).use { input ->
                FileOutputStream(outputFile, false).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count.toLong() > payload.size - entryBytes || count.toLong() > maximumPackageBytes - expandedBytes) {
                            throw IllegalStateException("Runtime package extraction exceeded the signed size limit.")
                        }
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        entryBytes += count
                        expandedBytes += count
                    }
                    output.fd.sync()
                }
            }
            val actualHash = digest.digest().toLowerHex()
            if (entryBytes != payload.size || actualHash != payload.sha256) {
                throw IllegalStateException("Runtime package payload changed during extraction: ${payload.path}")
            }
        }
    }

    private fun writeReceipt(directory: File, manifest: RuntimePackageArchiveManifest, manifestHash: String) {
        val receipt = File(directory, RECEIPT_FILE)
        if (!receipt.createNewFile()) throw IllegalStateException("Unable to create runtime package receipt.")
        FileOutputStream(receipt, false).use { output ->
            output.write(encodeReceipt(manifest, manifestHash))
            output.fd.sync()
        }
    }

    private fun validateInstalledDirectory(
        directory: File,
        expectedManifest: RuntimePackageArchiveManifest,
        expectedManifestHash: String,
    ): Boolean = try {
        val receipt = readReceipt(directory)
        if (directory.name != expectedManifestHash || receipt.manifestSha256 != expectedManifestHash ||
            receipt.manifest != expectedManifest
        ) return false
        allPayloads(expectedManifest).all { payload ->
            val file = resolveContained(directory, payload.path)
            !Files.isSymbolicLink(file.toPath()) && file.isFile && file.length() == payload.size && sha256(file) == payload.sha256
        }
    } catch (_: Exception) {
        false
    }

    private fun readReceipt(directory: File): InstallReceipt {
        require(directory.isDirectory && !Files.isSymbolicLink(directory.toPath())) { "Installed package directory is missing or unsafe." }
        val file = File(directory, RECEIPT_FILE)
        require(file.isFile && !Files.isSymbolicLink(file.toPath()) && file.length() in 1..MAX_RECEIPT_BYTES.toLong()) {
            "Installed package receipt is missing or oversized."
        }
        val text = file.readText(StandardCharsets.UTF_8)
        require(text.endsWith("\n") && !text.contains('\r') && text.all { it.code in 0x20..0x7e || it == '\n' }) {
            "Installed package receipt is not canonical."
        }
        val lines = text.dropLast(1).split('\n')
        val receiptVersion = lines[0]
        require(receiptVersion == RECEIPT_HEADER || receiptVersion == RECEIPT_HEADER_V2) {
            "Installed package receipt header is invalid."
        }
        fun field(index: Int, key: String): String {
            val prefix = "$key="
            require(lines[index].startsWith(prefix) && lines[index].length > prefix.length) { "Installed receipt field is invalid: $key." }
            return lines[index].substring(prefix.length)
        }
        val manifestHash = field(1, "manifestSha256")
        require(manifestHash.matches(Regex("[0-9a-f]{64}"))) { "Installed receipt manifest hash is invalid." }
        val runtimeId = field(2, "runtimeId")
        val runtimeVersion = field(3, "runtimeVersion")
        val compilerId = field(4, "compilerId")
        val compilerVersion = field(5, "compilerVersion")
        val abi = field(6, "abi")
        val scriptAbi = field(7, "scriptAbiVersion").toIntOrNull()
            ?: throw IllegalArgumentException("Installed receipt script ABI is invalid.")
        val artifact = parseReceiptRecord(field(8, "artifact"))
        var cursor = 9
        val hostLayout: String?
        val hostFiles: List<RuntimePackageHostFile>
        if (receiptVersion == RECEIPT_HEADER_V2) {
            hostLayout = field(cursor++, "hostLayout")
            val hostCount = field(cursor++, "hostFileCount").toIntOrNull()
                ?: throw IllegalArgumentException("Installed receipt host file count is invalid.")
            require(hostCount > 0 && hostCount <= MAX_HOST_FILE_COUNT && lines.size > cursor + hostCount) {
                "Installed receipt host file list is invalid."
            }
            hostFiles = (0 until hostCount).map {
                val line = lines[cursor++]
                require(line.startsWith("hostFile=") && line.length > "hostFile=".length) {
                    "Installed receipt host file record is invalid."
                }
                parseReceiptHostFile(line.substring("hostFile=".length), abi)
            }
            require(hostFiles.map { it.file.path } == hostFiles.map { it.file.path }.sorted()) {
                "Installed receipt host files are not sorted."
            }
            val validation = RuntimeHostLayoutValidator.validate(
                RuntimeHostLayout(
                    layoutId = hostLayout,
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
            require(validation.isValid) { validation.message }
        } else {
            hostLayout = null
            hostFiles = emptyList()
        }
        val licenseCount = field(cursor++, "licenseCount").toIntOrNull()
            ?: throw IllegalArgumentException("Installed receipt license count is invalid.")
        require(licenseCount > 0 && lines.size == cursor + licenseCount) { "Installed receipt license list is invalid." }
        val licenses = lines.drop(cursor).map { line ->
            require(line.startsWith("license=") && line.length > "license=".length) { "Installed receipt license record is invalid." }
            parseReceiptRecord(line.substring("license=".length))
        }
        require(licenses.map { it.path } == licenses.map { it.path }.sorted() &&
            artifact.path.startsWith("runtime-packages/$abi/") &&
            licenses.all { it.path.startsWith("licenses/") } &&
            (listOf(artifact.path) + hostFiles.map { it.file.path } + licenses.map { it.path }).toSet().size ==
                licenses.size + hostFiles.size + 1
        ) { "Installed receipt paths are not unique and sorted." }
        return InstallReceipt(
            manifestHash,
            RuntimePackageArchiveManifest(
                packageAbiVersion = 1,
                scriptAbiVersion = scriptAbi,
                runtimeId = runtimeId,
                runtimeVersion = runtimeVersion,
                compilerId = compilerId,
                compilerVersion = compilerVersion,
                abi = abi,
                artifact = artifact,
                licenseNotices = licenses,
                hostLayout = hostLayout,
                hostFiles = hostFiles,
            ),
        )
    }

    private fun parseReceiptRecord(value: String): RuntimePackageArchiveFile {
        val parts = value.split('|')
        require(parts.size == 3 && parts[1].matches(Regex("[1-9][0-9]*")) && parts[2].matches(Regex("[0-9a-f]{64}"))) {
            "Installed receipt file record is invalid."
        }
        val size = parts[1].toLongOrNull() ?: throw IllegalArgumentException("Installed receipt file size is invalid.")
        require(size > 0 && isSafeRelativePath(parts[0])) { "Installed receipt file path is invalid." }
        return RuntimePackageArchiveFile(parts[0], size, parts[2])
    }

    private fun parseReceiptHostFile(value: String, abi: String): RuntimePackageHostFile {
        val parts = value.split('|')
        require(parts.size == 4) { "Installed receipt host file record is invalid." }
        val role = runCatching { RuntimeHostFileRole.valueOf(parts[0]) }
            .getOrElse { throw IllegalArgumentException("Installed receipt host file role is invalid.") }
        val file = parseReceiptRecord(parts.drop(1).joinToString("|"))
        require(file.path.startsWith("runtime-host/$abi/")) { "Installed receipt host file ABI path is invalid." }
        return RuntimePackageHostFile(role, file)
    }

    private fun encodeReceipt(manifest: RuntimePackageArchiveManifest, manifestHash: String): ByteArray {
        val lines = mutableListOf(
            if (manifest.hostFiles.isEmpty()) RECEIPT_HEADER else RECEIPT_HEADER_V2,
            "manifestSha256=$manifestHash",
            "runtimeId=${manifest.runtimeId}",
            "runtimeVersion=${manifest.runtimeVersion}",
            "compilerId=${manifest.compilerId}",
            "compilerVersion=${manifest.compilerVersion}",
            "abi=${manifest.abi}",
            "scriptAbiVersion=${manifest.scriptAbiVersion}",
            "artifact=${encodeRecord(manifest.artifact)}",
        )
        if (manifest.hostFiles.isNotEmpty()) {
            lines += "hostLayout=${manifest.hostLayout ?: throw IllegalArgumentException("Host layout is missing.")}"
            lines += "hostFileCount=${manifest.hostFiles.size}"
            lines += manifest.hostFiles.sortedBy { it.file.path }.map {
                "hostFile=${it.role}|${encodeRecord(it.file)}"
            }
        }
        lines += "licenseCount=${manifest.licenseNotices.size}"
        lines += manifest.licenseNotices.sortedBy { it.path }.map { "license=${encodeRecord(it)}" }
        return (lines.joinToString("\n") + "\n").toByteArray(StandardCharsets.UTF_8)
    }

    private fun allPayloads(manifest: RuntimePackageArchiveManifest): List<RuntimePackageArchiveFile> =
        listOf(manifest.artifact) + manifest.hostFiles.map { it.file } + manifest.licenseNotices

    private fun encodeRecord(file: RuntimePackageArchiveFile): String = "${file.path}|${file.size}|${file.sha256}"

    private fun readPointer(file: File): ActivePointer? {
        if (!file.exists()) return null
        require(file.isFile && !Files.isSymbolicLink(file.toPath()) && file.length() in 1..MAX_POINTER_BYTES.toLong()) {
            "Active runtime package pointer is missing or oversized."
        }
        val text = file.readText(StandardCharsets.UTF_8)
        require(text.endsWith("\n") && !text.contains('\r') && text.all { it.code in 0x20..0x7e || it == '\n' }) {
            "Active runtime package pointer is not canonical."
        }
        val lines = text.dropLast(1).split('\n')
        require(lines.size == 3 && lines[0] == POINTER_HEADER) { "Active runtime package pointer format is invalid." }
        val current = lines[1].removePrefix("current=")
        val previousValue = lines[2].removePrefix("previous=")
        require(lines[1].startsWith("current=") && isExpectedInstallPath(current)) { "Active runtime package path is invalid." }
        require(lines[2].startsWith("previous=") && (previousValue.isEmpty() || isExpectedInstallPath(previousValue))) {
            "Previous runtime package path is invalid."
        }
        return ActivePointer(current, previousValue.ifEmpty { null })
    }

    private fun encodePointer(current: String, previous: String?): ByteArray =
        "$POINTER_HEADER\ncurrent=$current\nprevious=${previous.orEmpty()}\n".toByteArray(StandardCharsets.UTF_8)

    private fun activePointerFile(root: File, manifest: RuntimePackageArchiveManifest): File =
        activePointerFile(root, manifest.runtimeId, manifest.compilerId, manifest.abi)

    private fun activePointerFile(root: File, runtimeId: String, compilerId: String, abi: String): File =
        resolveContained(root, "active/$runtimeId-$compilerId-$abi.pointer")

    private fun installRelativePath(manifest: RuntimePackageArchiveManifest, manifestHash: String): String =
        "installed/${manifest.runtimeId}/${manifest.runtimeVersion}/${manifest.abi}/$manifestHash"

    private fun parentRelativePath(relativePath: String): String = relativePath.substringBeforeLast('/', "")

    private fun resolveContained(root: File, relativePath: String): File {
        require(isSafeRelativePath(relativePath)) { "Runtime package path is unsafe." }
        val base = root.canonicalFile
        var current = base
        for (segment in relativePath.split('/')) {
            current = File(current, segment)
            require(!Files.isSymbolicLink(current.toPath())) { "Runtime package path crosses a symbolic link." }
        }
        val file = File(base, relativePath).canonicalFile
        require(file.path.startsWith(base.path + File.separator)) { "Runtime package path escapes private storage." }
        return file
    }

    private fun ensureDirectoryChain(root: File, relativePath: String) {
        if (relativePath.isEmpty()) return
        var current = root
        for (segment in relativePath.split('/')) {
            val next = File(current, segment)
            if (Files.isSymbolicLink(next.toPath())) throw IllegalStateException("Package storage contains a symbolic link.")
            if (next.exists()) {
                if (!next.isDirectory) throw IllegalStateException("Package storage path is not a directory.")
            } else if (!next.mkdir()) {
                throw IllegalStateException("Unable to create package storage directory.")
            }
            current = next
        }
    }

    private fun isSafeRelativePath(path: String): Boolean {
        if (path.isEmpty() || path.startsWith('/') || path.contains('\\') || path.contains(':')) return false
        return path.split('/').all { it.isNotEmpty() && it != "." && it != ".." && it.matches(Regex("[A-Za-z0-9._+-]+")) }
    }

    private fun isExpectedInstallPath(path: String): Boolean {
        val parts = path.split('/')
        return parts.size == 5 && parts[0] == "installed" &&
            parts[1] == expectedPin.runtimeId && parts[2] == expectedPin.runtimeVersion &&
            parts[3] == expectedAbi && parts[4].matches(Regex("[0-9a-f]{64}"))
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toLowerHex()
    }

    private fun result(
        code: RuntimePackageInstallCode,
        message: String,
        verificationCode: RuntimePackageArchiveVerificationCode? = null,
    ) = RuntimePackageInstallResult(code, message, verificationCode = verificationCode)

    private data class InstallReceipt(val manifestSha256: String, val manifest: RuntimePackageArchiveManifest)

    private data class ActivePointer(val current: String, val previous: String?)

    companion object {
        private const val RECEIPT_FILE = ".runtime-package-receipt"
        private const val RECEIPT_HEADER = "RVPKG-INSTALL-1"
        private const val RECEIPT_HEADER_V2 = "RVPKG-INSTALL-2"
        private const val POINTER_HEADER = "RVPKG-ACTIVE-1"
        private const val MAX_RECEIPT_BYTES = 64 * 1024
        private const val MAX_HOST_FILE_COUNT = 512
        private const val MAX_POINTER_BYTES = 4096
        private const val MAX_VERSION_LENGTH = 64
        private val SAFE_PATH_SEGMENT = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
        private val IDENTIFIER_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,95}")
        private val VERSION_PATTERN = Regex("[0-9]+\\.[0-9]+\\.[0-9]+(?:[-+][A-Za-z0-9.-]+)?")
        private val ABI_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,31}")

        private fun publishPointerAtomically(pointer: File, bytes: ByteArray) {
            val temporary = File(pointer.parentFile, ".${pointer.name}.tmp-${UUID.randomUUID()}")
            try {
                if (!temporary.createNewFile()) throw IllegalStateException("Unable to reserve active pointer staging file.")
                FileOutputStream(temporary, false).use { output ->
                    output.write(bytes)
                    output.fd.sync()
                }
                Files.move(
                    temporary.toPath(),
                    pointer.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (error: AtomicMoveNotSupportedException) {
                throw IllegalStateException("Filesystem does not support atomic runtime package activation.", error)
            } finally {
                temporary.delete()
            }
        }
    }
}

private fun ByteArray.toLowerHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
