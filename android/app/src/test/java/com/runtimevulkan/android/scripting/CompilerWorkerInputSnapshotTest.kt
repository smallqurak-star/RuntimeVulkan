package com.runtimevulkan.android.scripting

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CompilerWorkerInputSnapshotTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val pin = ScriptRuntimePins.dotnet11CoreClrAndroid

    @Test
    fun publishesVerifiedInputsOutsideTheProjectAndDetachesFromLaterEdits() {
        val fixture = fixture()
        val plugin = fixture.root.resolve("Assets/Plugins/Plugin.dll").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        val pluginInput = input(CompilerWorkerInputKind.ASSEMBLY, plugin, fixture.root)
        val inputs = fixture.request.inputs + pluginInput
        val request = fixture.request.copy(inputs = inputs).withFingerprint()
        val home = temporaryFolder.newFolder("snapshots-${UUID.randomUUID()}")

        val result = CompilerWorkerInputSnapshotStore.create(request, home, pin)

        assertTrue(result.validation.message, result.validation.isValid)
        val snapshot = assertNotNullAndReturn(result.snapshot)
        assertEquals(request.requestId, snapshot.requestId)
        assertEquals(request.inputFingerprint, snapshot.inputFingerprint)
        assertEquals(2, snapshot.inputs.size)
        assertArrayEquals(
            fixture.source.readBytes(),
            snapshot.inputsDirectory.resolve("Assets/Scripts/Game.cs").readBytes(),
        )
        assertArrayEquals(plugin.readBytes(), snapshot.inputsDirectory.resolve("Assets/Plugins/Plugin.dll").readBytes())

        fixture.source.writeText("changed after snapshot publication")
        assertEquals(
            "public class Game { public int Value = 1; }",
            snapshot.inputsDirectory.resolve("Assets/Scripts/Game.cs").readText(),
        )

        assertTrue(CompilerWorkerInputSnapshotStore.delete(home, snapshot).isValid)
        assertFalse(snapshot.snapshotDirectory.exists())
    }

    @Test
    fun rejectsChangedInputWithoutPublishingARequestDirectory() {
        val fixture = fixture()
        val home = temporaryFolder.newFolder("snapshots-${UUID.randomUUID()}")
        fixture.source.writeText("content changed after planning")

        val result = CompilerWorkerInputSnapshotStore.create(fixture.request, home, pin)

        assertFalse(result.validation.isValid)
        assertEquals("COMPILER_WORKER_SNAPSHOT_FAILED", result.validation.code)
        assertNull(result.snapshot)
        assertEquals(0, home.listFiles().orEmpty().size)
    }

    @Test
    fun cancellationRemovesOnlyTheUniqueTemporaryDirectory() {
        val fixture = fixture()
        fixture.source.writeBytes(ByteArray(128 * 1024) { it.toByte() })
        val input = input(CompilerWorkerInputKind.SOURCE, fixture.source, fixture.root)
        val request = fixture.request.copy(inputs = listOf(input)).withFingerprint()
        val home = temporaryFolder.newFolder("snapshots-${UUID.randomUUID()}")
        val cancellation = object : ScriptBuildCancellation {
            private var checks = 0
            override val isCancelled: Boolean
                get() = ++checks >= 3
        }

        val result = CompilerWorkerInputSnapshotStore.create(request, home, pin, cancellation)

        assertFalse(result.validation.isValid)
        assertEquals("COMPILER_WORKER_SNAPSHOT_CANCELLED", result.validation.code)
        assertNull(result.snapshot)
        assertEquals(0, home.listFiles().orEmpty().size)
    }

    @Test
    fun existingRequestSnapshotIsNeverReplaced() {
        val fixture = fixture()
        val home = temporaryFolder.newFolder("snapshots-${UUID.randomUUID()}")
        val first = CompilerWorkerInputSnapshotStore.create(fixture.request, home, pin)
        val snapshot = assertNotNullAndReturn(first.snapshot)
        val savedBytes = snapshot.inputsDirectory.resolve("Assets/Scripts/Game.cs").readBytes()
        fixture.source.writeText("new project version")

        val second = CompilerWorkerInputSnapshotStore.create(fixture.request, home, pin)

        assertEquals("COMPILER_WORKER_SNAPSHOT_EXISTS", second.validation.code)
        assertNull(second.snapshot)
        assertArrayEquals(savedBytes, snapshot.inputsDirectory.resolve("Assets/Scripts/Game.cs").readBytes())
        assertTrue(CompilerWorkerInputSnapshotStore.delete(home, snapshot).isValid)
    }

    @Test
    fun snapshotHomeInsideProjectIsRejected() {
        val fixture = fixture()
        val home = fixture.root.resolve("Library/WorkerSnapshots").apply { mkdirs() }

        val result = CompilerWorkerInputSnapshotStore.create(fixture.request, home, pin)

        assertEquals("COMPILER_WORKER_SNAPSHOT_HOME_INVALID", result.validation.code)
        assertNull(result.snapshot)
    }

    @Test
    fun snapshotHomeSymlinkIsRejected() {
        val fixture = fixture()
        val target = temporaryFolder.newFolder("snapshot-target-${UUID.randomUUID()}")
        val link = temporaryFolder.root.toPath().resolve("snapshot-link-${UUID.randomUUID()}")
        try {
            Files.createSymbolicLink(link, target.toPath())
        } catch (error: Exception) {
            assumeNoException(error)
        }

        val result = CompilerWorkerInputSnapshotStore.create(fixture.request, link.toFile(), pin)

        assertEquals("COMPILER_WORKER_SNAPSHOT_HOME_INVALID", result.validation.code)
        assertEquals(0, target.listFiles().orEmpty().size)
        Files.deleteIfExists(link)
    }

    private fun fixture(): Fixture {
        val root = temporaryFolder.newFolder("project-${UUID.randomUUID()}")
        val source = root.resolve("Assets/Scripts/Game.cs").apply {
            parentFile!!.mkdirs()
            writeText("public class Game { public int Value = 1; }")
        }
        val staging = root.resolve("Library/.ScriptAssemblies.staging-${UUID.randomUUID()}").apply { mkdirs() }
        val request = CompilerWorkerRequest(
            requestId = UUID.randomUUID().toString(),
            cancellationId = UUID.randomUUID().toString(),
            runtimeId = pin.runtimeId,
            runtimeVersion = pin.runtimeVersion,
            compilerId = pin.compilerId,
            compilerVersion = pin.compilerVersion,
            targetAbi = "arm64-v8a",
            targetFramework = pin.targetFramework,
            engineApiVersion = 1,
            projectRoot = root,
            stagingDirectory = staging,
            inputFingerprint = "0".repeat(64),
            inputs = listOf(input(CompilerWorkerInputKind.SOURCE, source, root)),
        ).withFingerprint()
        return Fixture(root, source, request)
    }

    private fun input(kind: CompilerWorkerInputKind, file: File, root: File) = CompilerWorkerInput(
        kind = kind,
        relativePath = file.relativeTo(root).invariantSeparatorsPath,
        byteCount = file.length(),
        sha256 = sha256(file.readBytes()),
    )

    private fun CompilerWorkerRequest.withFingerprint() = copy(inputFingerprint = computeInputFingerprint())

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun assertNotNullAndReturn(snapshot: CompilerWorkerInputSnapshot?): CompilerWorkerInputSnapshot {
        assertNotNull(snapshot)
        return snapshot!!
    }

    private data class Fixture(
        val root: File,
        val source: File,
        val request: CompilerWorkerRequest,
    )
}
