package com.runtimevulkan.android.scripting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScriptBuildTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun planDiscoversOnlyAllowedExtensionsAndProducesStableFingerprint() {
        val root = temporaryFolder.newFolder("project")
        val scripts = root.resolve("Assets/Scripts").apply { mkdirs() }
        val plugins = root.resolve("Assets/Plugins").apply { mkdirs() }
        scripts.resolve("Player.cs").writeText("class Player {}", Charsets.UTF_8)
        scripts.resolve("notes.txt").writeText("ignored", Charsets.UTF_8)
        plugins.resolve("Gameplay.dll").writeBytes(byteArrayOf(1, 2, 3))

        val request = ScriptBuildRequest(root, root.resolve("Library/ScriptBuild"))
        val first = ScriptBuildPlanner.plan(request)
        val second = ScriptBuildPlanner.plan(request.copy(previousFingerprint = first.inputFingerprint))

        assertEquals(ScriptBuildStatus.SUCCEEDED, first.status)
        assertEquals(listOf("Assets/Scripts/Player.cs"), first.sources.map { it.relativePath })
        assertEquals(listOf("Assets/Plugins/Gameplay.dll"), first.assemblies.map { it.relativePath })
        assertTrue(first.inputFingerprint!!.matches(Regex("[0-9a-f]{64}")))
        assertEquals(ScriptBuildStatus.UP_TO_DATE, second.status)
        assertEquals(first.inputFingerprint, second.inputFingerprint)
    }

    @Test
    fun fingerprintChangesWhenSourceBytesChange() {
        val root = temporaryFolder.newFolder("project")
        root.resolve("Assets/Scripts").mkdirs()
        val source = root.resolve("Assets/Scripts/Main.cs")
        source.writeText("class Main {}", Charsets.UTF_8)

        val before = ScriptBuildPlanner.plan(ScriptBuildRequest(root, root.resolve("out")))
        source.writeText("class Main { int value = 1; }", Charsets.UTF_8)
        val after = ScriptBuildPlanner.plan(ScriptBuildRequest(root, root.resolve("out")))

        assertNotEquals(before.inputFingerprint, after.inputFingerprint)
    }

    @Test
    fun cancellationReturnsStructuredCancelledResult() {
        val root = temporaryFolder.newFolder("project")
        root.resolve("Assets/Scripts").mkdirs()
        root.resolve("Assets/Scripts/Main.cs").writeText("class Main {}", Charsets.UTF_8)
        val cancellation = ScriptBuildCancellationSource().also { it.cancel() }

        val result = ScriptBuildPlanner.plan(ScriptBuildRequest(root, root.resolve("out")), cancellation)

        assertEquals(ScriptBuildStatus.CANCELLED, result.status)
        assertEquals("SCRIPT_BUILD_CANCELLED", result.diagnostics.single().code)
    }

    @Test
    fun pathsOutsideProjectRootAreRejected() {
        val root = temporaryFolder.newFolder("project")

        val result = ScriptBuildPlanner.plan(
            ScriptBuildRequest(root, root.resolve("out"), sourceDirectory = "../outside"),
        )

        assertEquals(ScriptBuildStatus.FAILED, result.status)
        assertEquals("SCRIPT_BUILD_INVALID_INPUT", result.diagnostics.single().code)
    }

    @Test
    fun missingProjectRootReturnsStructuredFailure() {
        val root = temporaryFolder.newFolder("project")
        val missing = root.resolve("does-not-exist")

        val result = ScriptBuildPlanner.plan(ScriptBuildRequest(missing, root.resolve("out")))

        assertEquals(ScriptBuildStatus.FAILED, result.status)
        assertEquals("SCRIPT_BUILD_INVALID_INPUT", result.diagnostics.single().code)
        assertTrue(result.diagnostics.single().message.contains("not a directory"))
    }

    @Test
    fun assemblyInputsAreDeduplicatedAndSortedAcrossConfiguredDirectories() {
        val root = temporaryFolder.newFolder("project")
        val plugins = root.resolve("Assets/Plugins").apply { mkdirs() }
        val generated = root.resolve("Library/ScriptAssemblies").apply { mkdirs() }
        plugins.resolve("zeta.dll").writeBytes(byteArrayOf(3))
        generated.resolve("alpha.dll").writeBytes(byteArrayOf(1))
        generated.resolve("zeta.dll").writeBytes(byteArrayOf(3))

        val result = ScriptBuildPlanner.plan(
            ScriptBuildRequest(
                projectRoot = root,
                outputDirectory = root.resolve("out"),
                assemblyDirectories = listOf("Assets/Plugins", "Library/ScriptAssemblies", "Assets/Plugins"),
            ),
        )

        assertEquals(ScriptBuildStatus.SUCCEEDED, result.status)
        assertEquals(
            listOf("Assets/Plugins/zeta.dll", "Library/ScriptAssemblies/alpha.dll", "Library/ScriptAssemblies/zeta.dll"),
            result.assemblies.map { it.relativePath },
        )
    }
}
