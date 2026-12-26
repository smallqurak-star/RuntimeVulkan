package com.runtimevulkan.android.scripting

import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.OpenOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException

data class CompilerWorkerInputSnapshot(
    val requestId: String,
    val snapshotDirectory: File,
    val inputsDirectory: File,
    val inputs: List<CompilerWorkerInput>,
    val inputFingerprint: String,
)

data class CompilerWorkerSnapshotResult(
    val snapshot: CompilerWorkerInputSnapshot?,
    val validation: CompilerWorkerProtocolValidation,
)

/** Copies validated project inputs away from mutable project paths before worker IPC. */
object CompilerWorkerInputSnapshotStore {
    private const val BUFFER_BYTES = 64 * 1024

    fun create(
        request: CompilerWorkerRequest,
        snapshotHome: File,
        pin: ScriptRuntimePin = ScriptRuntimePins.dotnet11CoreClrAndroid,
        cancellation: ScriptBuildCancellation = NoScriptBuildCancellation,
    ): CompilerWorkerSnapshotResult {
        val sourceValidation = try {
            request.validate(pin)
        } catch (error: Exception) {
            return failure(
                "COMPILER_WORKER_SNAPSHOT_REQUEST_INVALID",
                error.message ?: "Compiler input snapshot request is invalid.",
            )
        }
        if (!sourceValidation.isValid) return CompilerWorkerSnapshotResult(null, sourceValidation)

        val home = snapshotHome.absoluteFile.toPath().normalize().toFile()
        if (!home.isDirectory || home.canonicalFile.path != home.path) {
            return failure("COMPILER_WORKER_SNAPSHOT_HOME_INVALID", "Compiler snapshot home must be an existing canonical directory.")
        }
        val projectRoot = request.projectRoot.canonicalFile
        val canonicalHome = home.canonicalFile
        if (canonicalHome.path == projectRoot.path ||
            canonicalHome.path.startsWith(projectRoot.path + File.separator)
        ) {
            return failure("COMPILER_WORKER_SNAPSHOT_HOME_INVALID", "Compiler snapshot home must be outside the project root.")
        }

        val finalDirectory = File(canonicalHome, request.requestId)
        if (Files.exists(finalDirectory.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            return failure("COMPILER_WORKER_SNAPSHOT_EXISTS", "A compiler snapshot already exists for this request.")
        }
        var ownsRequestDirectory = false
        val temporaryDirectory = File(finalDirectory, ".inputs.staging-${UUID.randomUUID()}")
        try {
            try {
                Files.createDirectory(finalDirectory.toPath())
                ownsRequestDirectory = true
            } catch (_: java.nio.file.FileAlreadyExistsException) {
                return failure("COMPILER_WORKER_SNAPSHOT_EXISTS", "A compiler snapshot already exists for this request.")
            }
            Files.createDirectory(temporaryDirectory.toPath())
            val stagedInputs = File(temporaryDirectory, "inputs")
            Files.createDirectory(stagedInputs.toPath())
            for (input in request.inputs) {
                cancellation.throwIfCancelled()
                copyAndVerifyInput(projectRoot, stagedInputs, input, cancellation)
            }
            cancellation.throwIfCancelled()
            val publishedInputs = File(finalDirectory, "inputs")
            try {
                Files.move(
                    stagedInputs.toPath(),
                    publishedInputs.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (error: AtomicMoveNotSupportedException) {
                throw IllegalStateException("Snapshot home does not support atomic publication.", error)
            }
            deleteTree(temporaryDirectory)
            File(finalDirectory, "READY").writeText(
                "RVWK-SNAPSHOT-1\n${request.requestId}\n${request.inputFingerprint}\n",
                Charsets.US_ASCII,
            )
            return CompilerWorkerSnapshotResult(
                snapshot = CompilerWorkerInputSnapshot(
                    requestId = request.requestId,
                    snapshotDirectory = finalDirectory,
                    inputsDirectory = publishedInputs,
                    inputs = request.inputs.toList(),
                    inputFingerprint = request.inputFingerprint,
                ),
                validation = CompilerWorkerProtocolValidation.valid(),
            )
        } catch (_: CancellationException) {
            if (ownsRequestDirectory) deleteTreeIfOwned(canonicalHome, finalDirectory, request.requestId)
            return failure("COMPILER_WORKER_SNAPSHOT_CANCELLED", "Compiler input snapshot was cancelled.")
        } catch (error: Exception) {
            if (ownsRequestDirectory) deleteTreeIfOwned(canonicalHome, finalDirectory, request.requestId)
            return failure(
                "COMPILER_WORKER_SNAPSHOT_FAILED",
                error.message ?: "Compiler input snapshot could not be published.",
            )
        }
    }

    fun delete(snapshotHome: File, snapshot: CompilerWorkerInputSnapshot): CompilerWorkerProtocolValidation {
        val home = snapshotHome.canonicalFile
        val directory = snapshot.snapshotDirectory.absoluteFile
        if (directory.parentFile?.canonicalFile != home ||
            directory.name != snapshot.requestId ||
            directory.canonicalFile != directory ||
            !isReady(snapshot)
        ) {
            return invalid("COMPILER_WORKER_SNAPSHOT_DELETE_SCOPE", "Compiler snapshot is outside its owned request directory.")
        }
        return try {
            deleteTree(directory)
            CompilerWorkerProtocolValidation.valid()
        } catch (error: Exception) {
            invalid("COMPILER_WORKER_SNAPSHOT_DELETE_FAILED", error.message ?: "Compiler snapshot cleanup failed.")
        }
    }

    private fun copyAndVerifyInput(
        projectRoot: File,
        inputsDirectory: File,
        input: CompilerWorkerInput,
        cancellation: ScriptBuildCancellation,
    ) {
        val source = File(projectRoot, input.relativePath)
        val destination = File(inputsDirectory, input.relativePath)
        val inputRootPath = inputsDirectory.canonicalFile.toPath()
        val destinationPath = destination.absoluteFile.toPath().normalize()
        require(destinationPath.startsWith(inputRootPath)) { "Snapshot input escaped its private directory." }
        val destinationParent = destination.parentFile ?: error("Snapshot input parent is invalid.")
        Files.createDirectories(destinationParent.toPath())
        require(destinationParent.canonicalFile.toPath().startsWith(inputRootPath)) {
            "Snapshot input parent escaped its private directory."
        }
        var directory: File = destinationParent
        while (directory.toPath() != inputRootPath) {
            require(!Files.isSymbolicLink(directory.toPath())) { "Snapshot input path contains a symlink." }
            val parent = directory.parentFile ?: error("Snapshot input parent is invalid.")
            directory = parent
        }

        val readOptions: Set<OpenOption> = setOf(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)
        val writeOptions: Set<OpenOption> = setOf(
            StandardOpenOption.CREATE_NEW,
            StandardOpenOption.WRITE,
            LinkOption.NOFOLLOW_LINKS,
        )
        val digest = MessageDigest.getInstance("SHA-256")
        var copiedBytes = 0L
        FileChannel.open(source.toPath(), readOptions).use { sourceChannel ->
            FileChannel.open(destinationPath, writeOptions).use { destinationChannel ->
                val buffer = ByteBuffer.allocate(BUFFER_BYTES)
                while (true) {
                    cancellation.throwIfCancelled()
                    buffer.clear()
                    val count = sourceChannel.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    copiedBytes += count
                    require(copiedBytes <= input.byteCount) { "Compiler input grew while snapshotting: ${input.relativePath}" }
                    buffer.flip()
                    digest.update(buffer.duplicate())
                    while (buffer.hasRemaining()) destinationChannel.write(buffer)
                }
            }
        }
        val hash = digest.digest().toLowerHex()
        require(copiedBytes == input.byteCount && hash == input.sha256) {
            "Compiler input changed while snapshotting: ${input.relativePath}"
        }
    }

    private fun deleteTreeIfOwned(home: File, directory: File, requestId: String) {
        if (directory.parentFile?.canonicalFile == home && directory.name == requestId) {
            deleteTree(directory)
        }
    }

    private fun isReady(snapshot: CompilerWorkerInputSnapshot): Boolean {
        val marker = File(snapshot.snapshotDirectory, "READY")
        if (!marker.isFile || Files.isSymbolicLink(marker.toPath())) return false
        val expected = "RVWK-SNAPSHOT-1\n${snapshot.requestId}\n${snapshot.inputFingerprint}\n"
        return runCatching { marker.readText(Charsets.US_ASCII) == expected }.getOrDefault(false) &&
            snapshot.inputsDirectory.canonicalFile == snapshot.inputsDirectory &&
            snapshot.inputsDirectory.isDirectory
    }

    private fun deleteTree(directory: File) {
        val root = directory.toPath()
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(root, object : java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
            override fun visitFile(
                file: java.nio.file.Path,
                attributes: java.nio.file.attribute.BasicFileAttributes,
            ): java.nio.file.FileVisitResult {
                Files.deleteIfExists(file)
                return java.nio.file.FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(
                dir: java.nio.file.Path,
                error: java.io.IOException?,
            ): java.nio.file.FileVisitResult {
                if (error != null) throw error
                Files.deleteIfExists(dir)
                return java.nio.file.FileVisitResult.CONTINUE
            }
        })
    }

    private fun ByteArray.toLowerHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun failure(code: String, message: String) = CompilerWorkerSnapshotResult(
        snapshot = null,
        validation = invalid(code, message),
    )

    private fun invalid(code: String, message: String) =
        CompilerWorkerProtocolValidation(false, code, message)
}
