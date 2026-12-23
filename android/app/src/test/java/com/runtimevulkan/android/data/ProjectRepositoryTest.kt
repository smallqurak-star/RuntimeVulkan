package com.runtimevulkan.android.data

import com.runtimevulkan.android.model.GameAspectMode
import com.runtimevulkan.android.model.ProjectMode
import com.runtimevulkan.android.model.ProjectRecord
import com.runtimevulkan.android.model.ProjectSortOrder
import com.runtimevulkan.android.model.ProjectTemplate
import com.runtimevulkan.android.model.ProjectScriptRuntime
import com.runtimevulkan.android.model.SceneDocument
import com.runtimevulkan.android.model.SceneObject
import com.runtimevulkan.android.model.sortProjectRecords
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProjectRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun createDuplicateRenameAndDeleteStayInsideProjectLibrary() {
        val root = temporaryFolder.newFolder("projects")
        val repository = ProjectRepository(root, forTests = true)
        val original = repository.createProject(
            "Physics Project",
            "com.studio.physics",
            ProjectMode.ANDROID_ONLY,
            ProjectTemplate.PHYSICS,
            GameAspectMode.LETTERBOX_16_9,
        )

        assertTrue(repository.loadScene(original.id).objects.any { it.name == "Box A" })
        val duplicate = repository.duplicateProject(original.id)
        assertNotEquals(original.id, duplicate.id)
        assertEquals("Physics Project Copy", duplicate.name)
        assertEquals(original.aspectMode, duplicate.aspectMode)

        val renamed = repository.renameProject(duplicate.id, "Physics Copy")
        assertEquals("Physics Copy", renamed.name)
        repository.deleteProject(duplicate.id)
        assertFalse(java.io.File(root, duplicate.id).exists())
        assertEquals(listOf(original.id), repository.listProjects().map { it.id })
    }

    @Test
    fun customRenderPipelineChoicePersistsThroughDuplicateAndProjectImport() {
        val source = ProjectRepository(temporaryFolder.newFolder("pipeline-source"), forTests = true)
        val target = ProjectRepository(temporaryFolder.newFolder("pipeline-target"), forTests = true)
        val project = source.createProject(
            "Custom Pipeline",
            "com.studio.pipeline",
            ProjectMode.ANDROID_ONLY,
            ProjectTemplate.BLANK,
            customRenderPipeline = true,
        )
        assertTrue(project.customRenderPipeline)
        assertTrue(File(project.rootPath, ProjectRepository.PROJECT_FILE).readText().contains("\"customRenderPipeline\": true"))

        val duplicate = source.duplicateProject(project.id)
        assertTrue(duplicate.customRenderPipeline)

        val archive = ByteArrayOutputStream()
        source.exportProject(project.id, archive)
        val imported = target.importProject(ByteArrayInputStream(archive.toByteArray()))
        assertTrue(imported.customRenderPipeline)
        assertFalse(target.createProject("Default Pipeline", "com.studio.defaultpipeline", ProjectMode.ANDROID_ONLY, ProjectTemplate.BLANK).customRenderPipeline)
    }

    @Test
    fun scriptRuntimeChoicePersistsThroughDuplicateAndProjectImport() {
        val source = ProjectRepository(temporaryFolder.newFolder("script-source"), forTests = true)
        val target = ProjectRepository(temporaryFolder.newFolder("script-target"), forTests = true)
        val project = source.createProject(
            "Managed Scripts",
            "com.studio.managedscripts",
            ProjectMode.ANDROID_ONLY,
            ProjectTemplate.BLANK,
            scriptRuntime = ProjectScriptRuntime.MANAGED_ADAPTER,
        )
        assertEquals(ProjectScriptRuntime.MANAGED_ADAPTER, project.scriptRuntime)
        val manifest = JSONObject(File(project.rootPath, ProjectRepository.PROJECT_FILE).readText())
        assertEquals(3, manifest.getInt("schemaVersion"))
        assertEquals("managed-adapter", manifest.getString("scriptRuntime"))

        val duplicate = source.duplicateProject(project.id)
        assertEquals(ProjectScriptRuntime.MANAGED_ADAPTER, duplicate.scriptRuntime)

        val archive = ByteArrayOutputStream()
        source.exportProject(project.id, archive)
        val imported = target.importProject(ByteArrayInputStream(archive.toByteArray()))
        assertEquals(ProjectScriptRuntime.MANAGED_ADAPTER, imported.scriptRuntime)
        assertEquals(ProjectScriptRuntime.NONE, target.createProject(
            "Native Only",
            "com.studio.nativeonly",
            ProjectMode.ANDROID_ONLY,
            ProjectTemplate.BLANK,
        ).scriptRuntime)
    }

    @Test
    fun projectManifestV3RecordsScriptRuntimeAndMigratesV1AndV2() {
        val root = temporaryFolder.newFolder("manifest-projects")
        val repository = ProjectRepository(root, forTests = true)
        val project = repository.createProject(
            "Shared Project",
            "com.studio.sharedmanifest",
            ProjectMode.ANDROID_WINDOWS,
            ProjectTemplate.CHARACTER,
            engineVersion = "0.1.20",
        )
        val manifestFile = File(project.rootPath, ProjectRepository.PROJECT_FILE)
        val created = JSONObject(manifestFile.readText())
        assertEquals(3, created.getInt("schemaVersion"))
        assertEquals("0.1.20", created.getString("engineVersion"))
        assertEquals(1, created.getInt("templateVersion"))
        assertEquals("none", created.getString("scriptRuntime"))
        assertEquals(setOf("android", "windows"), (0 until created.getJSONArray("platformCapabilities").length())
            .map { created.getJSONArray("platformCapabilities").getString(it) }.toSet())
        assertEquals(31, created.getJSONObject("platformSettings").getJSONObject("android").getInt("minSdk"))
        assertTrue(created.getJSONObject("platformSettings").getJSONObject("windows").getBoolean("enabled"))

        val legacy = JSONObject(created.toString()).put("schemaVersion", 1)
        listOf("engineVersion", "templateVersion", "platformCapabilities", "platformSettings", "lastOpenedAt")
            .forEach(legacy::remove)
        manifestFile.writeText(legacy.toString(2))

        val migrated = repository.listProjects().single()
        val migratedManifest = JSONObject(manifestFile.readText())
        assertEquals("unknown", migrated.engineVersion)
        assertEquals(1, migrated.templateVersion)
        assertEquals(setOf("android", "windows"), migrated.platformCapabilities)
        assertEquals(migrated.modifiedAt, migrated.lastOpenedAt)
        assertEquals(3, migratedManifest.getInt("schemaVersion"))
        assertTrue(migratedManifest.has("platformSettings"))
        assertEquals("none", migratedManifest.getString("scriptRuntime"))

        val schemaTwo = JSONObject(created.toString()).put("schemaVersion", 2).also {
            it.remove("scriptRuntime")
        }
        manifestFile.writeText(schemaTwo.toString(2))
        val migratedV2 = repository.listProjects().single()
        assertEquals(ProjectScriptRuntime.NONE, migratedV2.scriptRuntime)
        assertEquals(3, JSONObject(manifestFile.readText()).getInt("schemaVersion"))
    }

    @Test
    fun projectSortingUsesDistinctRecentOpenAndModifiedTimes() {
        val first = ProjectRecord(
            id = "first", name = "zeta", packageId = "com.studio.zeta", mode = ProjectMode.ANDROID_ONLY,
            template = ProjectTemplate.BLANK, createdAt = 10L, modifiedAt = 90L, rootPath = "/first", lastOpenedAt = 20L,
        )
        val second = first.copy(
            id = "second", name = "Alpha", packageId = "com.studio.alpha", createdAt = 30L, modifiedAt = 40L, lastOpenedAt = 80L,
        )
        val third = first.copy(
            id = "third", name = "beta", packageId = "com.studio.beta", createdAt = 50L, modifiedAt = 60L, lastOpenedAt = 50L,
        )
        val input = listOf(first, second, third)

        assertEquals(listOf("second", "third", "first"), sortProjectRecords(input, ProjectSortOrder.RECENTLY_OPENED).map { it.id })
        assertEquals(listOf("first", "third", "second"), sortProjectRecords(input, ProjectSortOrder.RECENTLY_MODIFIED).map { it.id })
        assertEquals(listOf("second", "third", "first"), sortProjectRecords(input, ProjectSortOrder.NAME_ASCENDING).map { it.id })
        assertEquals(listOf("third", "second", "first"), sortProjectRecords(input, ProjectSortOrder.CREATED_NEWEST).map { it.id })
        assertEquals(ProjectSortOrder.RECENTLY_OPENED, ProjectSortOrder.fromWire("unknown"))
    }

    @Test
    fun markingProjectOpenedDoesNotChangeItsModifiedTime() {
        val repository = ProjectRepository(temporaryFolder.newFolder("recent-projects"), forTests = true)
        val project = repository.createProject("Recent", "com.studio.recent", ProjectMode.ANDROID_ONLY, ProjectTemplate.BLANK)
        val opened = repository.markOpened(project.id)

        assertEquals(project.modifiedAt, opened.modifiedAt)
        assertTrue(opened.lastOpenedAt >= project.lastOpenedAt)
        assertEquals(opened, repository.listProjects().single())
    }

    @Test
    fun generatedTemplatesDoNotCreateOrReopenDefaultGround() {
        val repository = ProjectRepository(temporaryFolder.newFolder("template-projects"), forTests = true)
        listOf(ProjectTemplate.TOUCH, ProjectTemplate.PHYSICS, ProjectTemplate.CHARACTER).forEach { template ->
            val project = repository.createProject(template.wireValue, "com.studio.template" + template.ordinal, ProjectMode.ANDROID_ONLY, template)
            assertFalse(repository.loadScene(project.id).objects.any { it.name == "Ground" })
        }
    }

    @Test
    fun openingAndSavingAV2ProjectMigratesItToV3AndKeepsAssignedIdentity() {
        val repository = ProjectRepository(temporaryFolder.newFolder("legacy-v2-projects"), forTests = true)
        val project = repository.createProject("Legacy V2", "com.studio.legacy", ProjectMode.ANDROID_ONLY, ProjectTemplate.BLANK)
        val fixture = checkNotNull(javaClass.classLoader?.getResourceAsStream("v2-basic.scene")) {
            "Shared scene fixture v2-basic.scene is missing."
        }.use { it.readBytes() }
        val scenePath = File(project.rootPath, "Scenes/Main.scene")
        scenePath.writeBytes(fixture)

        val opened = repository.loadScene(project.id)
        val assignedId = opened.objects.single().id
        assertEquals("Golden Cube", opened.objects.single().name)
        assertTrue(assignedId.isNotBlank())

        repository.saveScene(project.id, opened)

        assertTrue(scenePath.readText().startsWith("RUNTIME_SCENE 3\n"))
        val reopened = repository.loadScene(project.id)
        assertEquals(assignedId, reopened.objects.single().id)
        assertEquals(opened.objects.single().boxCollider, reopened.objects.single().boxCollider)
        assertEquals(opened.objects.single().rigidbodyMass, reopened.objects.single().rigidbodyMass)

        val archive = ByteArrayOutputStream()
        repository.exportProject(project.id, archive)
        val exportedScene = ZipInputStream(ByteArrayInputStream(archive.toByteArray())).use { zip ->
            var contents: String? = null
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "Scenes/Main.scene") contents = zip.readBytes().toString(Charsets.UTF_8)
                zip.closeEntry()
            }
            checkNotNull(contents) { "Exported project package is missing Scenes/Main.scene." }
        }
        assertTrue(exportedScene.startsWith("RUNTIME_SCENE 3\n"))
        assertEquals(assignedId, SceneCodec.decode(exportedScene.toByteArray()).objects.single().id)
    }

    @Test
    fun renameRejectsNamesThatProjectCreationWouldReject() {
        val repository = ProjectRepository(temporaryFolder.newFolder("rename-projects"), forTests = true)
        val project = repository.createProject("Valid", "com.studio.valid", ProjectMode.ANDROID_ONLY, ProjectTemplate.BLANK)

        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { repository.renameProject(project.id, "../nested") }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { repository.renameProject(project.id, "x".repeat(121)) }
        assertEquals("Valid", repository.listProjects().single().name)
    }

    @Test
    fun sceneExportIncludesSceneAssetSupersetAndManifest() {
        val root = temporaryFolder.newFolder("scene-projects")
        val repository = ProjectRepository(root, forTests = true)
        val project = repository.createProject(
            "Touch Project",
            "com.studio.touch",
            ProjectMode.ANDROID_ONLY,
            ProjectTemplate.TOUCH,
        )
        repository.saveScene(project.id, SceneDocument(listOf(SceneObject(name = "Saved Cube"))))

        val output = ByteArrayOutputStream()
        repository.exportScenePackage(project.id, output)
        val entries = ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            buildMap {
                while (true) {
                    val entry = zip.nextEntry ?: break
                    put(entry.name, zip.readBytes().toString(Charsets.UTF_8))
                    zip.closeEntry()
                }
            }
        }

        assertTrue(entries.getValue("Scenes/Main.scene").contains("Saved Cube"))
        assertTrue(entries.containsKey("Assets/Materials/Default.material"))
        assertTrue(entries.getValue("scene-export.json").contains("all-project-assets"))
        assertTrue(entries.getValue("scene-export.json").contains("Default.material"))
    }

    @Test
    fun projectExportImportsIntoAnotherLibraryWithSettingsAndScene() {
        val sourceRoot = temporaryFolder.newFolder("source-projects")
        val targetRoot = temporaryFolder.newFolder("target-projects")
        val source = ProjectRepository(sourceRoot, forTests = true)
        val target = ProjectRepository(targetRoot, forTests = true)
        val project = source.createProject(
            "Shared Project",
            "com.studio.shared",
            ProjectMode.ANDROID_WINDOWS,
            ProjectTemplate.CHARACTER,
            GameAspectMode.LETTERBOX_16_9,
        )
        val archive = ByteArrayOutputStream()
        source.exportProject(project.id, archive)

        val imported = target.importProject(ByteArrayInputStream(archive.toByteArray()))
        assertEquals("Shared Project", imported.name)
        assertEquals(ProjectMode.ANDROID_WINDOWS, imported.mode)
        assertEquals(GameAspectMode.LETTERBOX_16_9, imported.aspectMode)
        assertTrue(target.loadScene(imported.id).objects.any { it.name == "Character" })
    }

    @Test
    fun projectNameConflictCanBeReplacedWithoutChangingLibraryIdentity() {
        val source = ProjectRepository(temporaryFolder.newFolder("conflict-source"), forTests = true)
        val targetRoot = temporaryFolder.newFolder("conflict-target")
        val target = ProjectRepository(targetRoot, forTests = true)
        val existing = target.createProject(
            "Same Name",
            "com.studio.same",
            ProjectMode.ANDROID_ONLY,
            ProjectTemplate.BLANK,
        )
        val incoming = source.createProject(
            "Same Name",
            "com.studio.same",
            ProjectMode.ANDROID_ONLY,
            ProjectTemplate.TOUCH,
        )
        val archive = ByteArrayOutputStream()
        source.exportProject(incoming.id, archive)

        org.junit.Assert.assertThrows(ProjectNameConflict::class.java) {
            target.importProject(ByteArrayInputStream(archive.toByteArray()))
        }
        java.io.File(targetRoot, ".replace-${existing.id}").mkdirs()
        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            target.importProject(ByteArrayInputStream(archive.toByteArray()), replaceId = existing.id)
        }
        assertTrue(target.loadScene(existing.id).objects.isEmpty())
        java.io.File(targetRoot, ".replace-${existing.id}").deleteRecursively()
        val replaced = target.importProject(ByteArrayInputStream(archive.toByteArray()), replaceId = existing.id)

        assertEquals(existing.id, replaced.id)
        assertEquals("Same Name", replaced.name)
        assertTrue(target.loadScene(existing.id).objects.any { it.name == "Touch Cube" })
        assertEquals(1, target.listProjects().size)
    }

    @Test
    fun repositoryStartupRecoversInterruptedReplacementAndClearsImportWorkspace() {
        val root = temporaryFolder.newFolder("recovery-projects")
        val repository = ProjectRepository(root, forTests = true)
        val project = repository.createProject("Recover Me", "com.studio.recover", ProjectMode.ANDROID_ONLY, ProjectTemplate.BLANK)
        val projectDirectory = File(root, project.id)
        val backupDirectory = File(root, ".replace-${project.id}")
        assertTrue(projectDirectory.renameTo(backupDirectory))
        val importWorkspace = File(root, ".import-pending")
        assertTrue(importWorkspace.mkdirs())
        File(importWorkspace, "partial.rvproj").writeText("partial")

        val recovered = ProjectRepository(root, forTests = true)

        assertEquals(listOf(project.id), recovered.listProjects().map { it.id })
        assertTrue(File(root, project.id).isDirectory)
        assertFalse(backupDirectory.exists())
        assertFalse(importWorkspace.exists())
        assertTrue(recovered.loadScene(project.id).objects.isEmpty())
    }

    @Test
    fun importRejectsTraversalAndDuplicatePortablePaths() {
        val root = temporaryFolder.newFolder("safe-projects")
        val repository = ProjectRepository(root, forTests = true)
        val traversal = zipOf("../escaped.txt" to "bad")
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            repository.importProject(ByteArrayInputStream(traversal))
        }
        assertFalse(java.io.File(root.parentFile, "escaped.txt").exists())

        val duplicate = zipOf(
            "project.json" to "{}",
            "Assets/mesh.bin" to "first",
            "assets/mesh.bin" to "second",
        )
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            repository.importProject(ByteArrayInputStream(duplicate))
        }

        val nonPortable = zipOf("Assets/CON.txt" to "reserved")
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            repository.importProject(ByteArrayInputStream(nonPortable))
        }
        assertTrue(repository.listProjects().isEmpty())
    }

    @Test
    fun importRejectsMissingOrInvalidMainSceneBeforeAddingProject() {
        val repository = ProjectRepository(temporaryFolder.newFolder("scene-validation-projects"), forTests = true)
        val manifest = """
            {"schemaVersion":1,"id":"source-id","name":"Imported","packageId":"com.studio.imported","mode":"android","template":"blank-3d"}
        """.trimIndent()

        val missing = zipOf("project.json" to manifest)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            repository.importProject(ByteArrayInputStream(missing))
        }

        val invalid = zipOf("project.json" to manifest, "Scenes/Main.scene" to "not a scene")
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            repository.importProject(ByteArrayInputStream(invalid))
        }
        assertTrue(repository.listProjects().isEmpty())
    }

    @Test
    fun importRejectsArchivesAboveConfiguredExpandedSizeLimit() {
        val repository = ProjectRepository(temporaryFolder.newFolder("size-limited-projects"), forTests = true, maxImportBytes = 64)
        val oversized = zipOf("Assets/large.bin" to "x".repeat(128))

        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            repository.importProject(ByteArrayInputStream(oversized))
        }
        assertTrue(repository.listProjects().isEmpty())
    }

    private fun zipOf(vararg files: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            files.forEach { (path, contents) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(contents.toByteArray())
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
