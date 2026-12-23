package com.runtimevulkan.android.data

import android.content.Context
import com.runtimevulkan.android.BuildConfig
import com.runtimevulkan.android.model.ProjectMode
import com.runtimevulkan.android.model.ProjectRecord
import com.runtimevulkan.android.model.ProjectTemplate
import com.runtimevulkan.android.model.GameAspectMode
import com.runtimevulkan.android.model.ProjectScriptRuntime
import com.runtimevulkan.android.model.sortProjectRecords
import com.runtimevulkan.android.model.SceneDocument
import com.runtimevulkan.android.model.SceneObject
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ProjectRepository private constructor(private val root: File, private val maxImportBytes: Long) {
    constructor(context: Context) : this(File(context.filesDir, "projects"), MAX_IMPORT_BYTES)
    @Suppress("UNUSED_PARAMETER")
    internal constructor(
        projectRoot: File,
        forTests: Boolean = true,
        maxImportBytes: Long = MAX_IMPORT_BYTES,
    ) : this(projectRoot, maxImportBytes)

    init {
        root.mkdirs()
        recoverStagingDirectories()
    }

    @Synchronized
    fun listProjects(): List<ProjectRecord> = sortProjectRecords(root.listFiles()
        ?.asSequence()
        ?.filter { it.isDirectory && !it.name.startsWith(".") }
        ?.mapNotNull { directory -> runCatching { readRecord(directory) }.getOrNull() }
        ?.toList()
        .orEmpty(), com.runtimevulkan.android.model.ProjectSortOrder.RECENTLY_OPENED)

    @Synchronized
    fun createProject(
        name: String,
        packageId: String,
        mode: ProjectMode,
        template: ProjectTemplate,
        aspectMode: GameAspectMode = GameAspectMode.DEVICE_FILL,
        customRenderPipeline: Boolean = false,
        scriptRuntime: ProjectScriptRuntime = ProjectScriptRuntime.NONE,
        engineVersion: String = BuildConfig.ENGINE_VERSION_TARGET,
    ): ProjectRecord {
        require(name.isNotBlank()) { "Project name is required." }
        validateProjectName(name.trim())
        require(packageId.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))) { "Enter a valid Android package ID." }
        require(listProjects().none { it.name.equals(name.trim(), ignoreCase = true) }) { "A project with this name already exists." }

        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val directory = File(root, id)
        check(directory.mkdirs()) { "Could not create the project directory." }
        try {
            File(directory, "Scenes").mkdirs()
            File(directory, "Assets/Materials").mkdirs()
            val record = ProjectRecord(
                id = id,
                name = name.trim(),
                packageId = packageId.trim(),
                mode = mode,
                template = template,
                createdAt = now,
                modifiedAt = now,
                rootPath = directory.absolutePath,
                aspectMode = aspectMode,
                customRenderPipeline = customRenderPipeline,
                scriptRuntime = scriptRuntime,
                lastOpenedAt = now,
                engineVersion = engineVersion,
            )
            writeRecord(directory, record)
            File(directory, "Scenes/Main.scene").writeBytes(SceneCodec.encode(templateScene(template)))
            File(directory, "Assets/Materials/Default.material").writeText("RUNTIME_MATERIAL 1\nname=Default\ncolor=0.62,0.68,0.72\n", Charsets.UTF_8)
            return record
        } catch (error: Throwable) {
            directory.deleteRecursively()
            throw error
        }
    }

    @Synchronized
    fun renameProject(id: String, newName: String): ProjectRecord {
        val directory = projectDirectory(id)
        val current = readRecord(directory)
        val trimmed = newName.trim()
        require(trimmed.isNotBlank()) { "Project name is required." }
        validateProjectName(trimmed)
        require(listProjects().none { it.id != id && it.name.equals(trimmed, ignoreCase = true) }) { "A project with this name already exists." }
        return current.copy(name = trimmed, modifiedAt = System.currentTimeMillis()).also { writeRecord(directory, it) }
    }

    @Synchronized
    fun duplicateProject(id: String): ProjectRecord {
        val source = projectDirectory(id)
        val original = readRecord(source)
        val base = "${original.name} Copy"
        val names = listProjects().map { it.name.lowercase() }.toSet()
        var name = base
        var number = 2
        while (name.lowercase() in names) name = "$base $number".also { number++ }
        val newId = UUID.randomUUID().toString()
        val target = File(root, newId)
        val staging = File(root, ".duplicate-$newId")
        return try {
            copyDirectory(source, staging)
            val copy = original.copy(
                id = newId,
                name = name,
                createdAt = System.currentTimeMillis(),
                modifiedAt = System.currentTimeMillis(),
                rootPath = target.absolutePath,
                lastOpenedAt = 0L,
            )
            writeRecord(staging, copy)
            Files.move(staging.toPath(), target.toPath(), ATOMIC_MOVE)
            copy
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }

    @Synchronized
    fun deleteProject(id: String) {
        val directory = projectDirectory(id)
        check(directory.canonicalFile.parentFile == root.canonicalFile) { "Project path is outside the project library." }
        check(directory.deleteRecursively()) { "Could not delete the project files." }
    }

    @Synchronized
    fun markOpened(id: String): ProjectRecord {
        val directory = projectDirectory(id)
        return readRecord(directory).copy(lastOpenedAt = System.currentTimeMillis()).also { writeRecord(directory, it) }
    }

    @Synchronized
    fun loadScene(id: String): SceneDocument {
        val file = File(projectDirectory(id), "Scenes/Main.scene")
        if (!file.exists()) return SceneDocument()
        val record = readRecord(projectDirectory(id))
        return removeGeneratedGround(record.template, SceneCodec.decode(file.readBytes()))
    }

    @Synchronized
    fun saveScene(id: String, scene: SceneDocument) {
        val directory = projectDirectory(id)
        val sceneFile = File(directory, "Scenes/Main.scene")
        atomicWrite(sceneFile, SceneCodec.encode(scene))
        val record = readRecord(directory).copy(modifiedAt = System.currentTimeMillis())
        writeRecord(directory, record)
    }

    @Synchronized
    fun exportProject(id: String, output: OutputStream) {
        val directory = projectDirectory(id)
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            directory.walkTopDown().filter { it.isFile }.forEach { file ->
                val relative = file.relativeTo(directory).invariantSeparatorsPath
                zip.putNextEntry(ZipEntry(relative))
                FileInputStream(file).use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    @Synchronized
    fun exportScenePackage(id: String, output: OutputStream) {
        val directory = projectDirectory(id)
        val scene = File(directory, "Scenes/Main.scene")
        require(scene.isFile) { "The project has no saved Main scene." }
        val assets = File(directory, "Assets")
        val assetFiles = assets.walkTopDown().filter { it.isFile }.sortedBy { it.relativeTo(directory).invariantSeparatorsPath }.toList()
        val manifest = JSONObject()
            .put("schemaVersion", 1)
            .put("projectName", readRecord(directory).name)
            .put("scene", "Scenes/Main.scene")
            .put("assetScope", "all-project-assets")
            .put("assetScopeNote", "AssetID dependency tracking is not implemented; all project assets are included as a safe superset.")
            .put("assets", org.json.JSONArray(assetFiles.map { it.relativeTo(directory).invariantSeparatorsPath }))

        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            putFile(zip, scene, "Scenes/Main.scene")
            assetFiles.forEach { file -> putFile(zip, file, file.relativeTo(directory).invariantSeparatorsPath) }
            zip.putNextEntry(ZipEntry("scene-export.json"))
            zip.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    @Synchronized
    fun importProject(input: InputStream, replaceId: String? = null, requestedName: String? = null): ProjectRecord {
        val temp = File(root, ".import-${UUID.randomUUID()}")
        check(temp.mkdirs()) { "Could not create an import workspace." }
        try {
            unzipSafely(input, temp)
            val imported = readRecord(temp, verifyDirectoryId = false)
            val mainScene = File(temp, "Scenes/Main.scene")
            require(mainScene.isFile) { "Project package is missing Scenes/Main.scene." }
            SceneCodec.decode(mainScene.readBytes())
            val finalName = requestedName?.trim()?.takeIf(String::isNotBlank) ?: imported.name
            validateProjectName(finalName)
            val collision = listProjects().firstOrNull { it.id != replaceId && it.name.equals(finalName, ignoreCase = true) }
            if (collision != null) throw ProjectNameConflict(finalName, collision.id)
            val id = replaceId ?: UUID.randomUUID().toString()
            val destination = if (replaceId == null) File(root, id) else projectDirectory(replaceId)
            val lastOpenedAt = replaceId?.let { readRecord(projectDirectory(it)).lastOpenedAt } ?: 0L
            val updated = imported.copy(
                id = id,
                name = finalName,
                createdAt = System.currentTimeMillis(),
                modifiedAt = System.currentTimeMillis(),
                rootPath = destination.absolutePath,
                lastOpenedAt = lastOpenedAt,
            )
            writeRecord(temp, updated)

            if (replaceId == null) {
                Files.move(temp.toPath(), destination.toPath(), ATOMIC_MOVE)
            } else {
                val backup = File(root, ".replace-$id")
                check(!backup.exists()) { "A prior replacement needs recovery." }
                Files.move(destination.toPath(), backup.toPath(), ATOMIC_MOVE)
                try {
                    Files.move(temp.toPath(), destination.toPath(), ATOMIC_MOVE)
                } catch (error: Throwable) {
                    runCatching { Files.move(backup.toPath(), destination.toPath(), ATOMIC_MOVE) }
                    throw error
                }
                backup.deleteRecursively()
            }
            return updated
        } catch (error: Throwable) {
            temp.deleteRecursively()
            throw error
        }
    }

    private fun unzipSafely(input: InputStream, destination: File) {
        var totalBytes = 0L
        var entryCount = 0
        val seenEntries = mutableSetOf<String>()
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount++
                require(entryCount <= MAX_IMPORT_ENTRIES) { "Project package contains too many files." }
                val normalized = entry.name.replace('\\', '/')
                if (normalized.isBlank() || normalized == ".") {
                    zip.closeEntry()
                    continue
                }
                val segments = normalized.trimEnd('/').split('/')
                require(!normalized.startsWith('/') && segments.none { it == ".." || it == "." || it.isEmpty() }) { "Project package contains an unsafe path." }
                require(segments.all(::isPortableSegment)) { "Project package contains a path unsupported by Windows." }
                val entryKey = segments.joinToString("/").lowercase()
                require(seenEntries.add(entryKey)) { "Project package contains duplicate paths." }
                val output = File(destination, normalized)
                val canonicalRoot = destination.canonicalFile
                require(output.canonicalFile == canonicalRoot || output.canonicalFile.path.startsWith(canonicalRoot.path + File.separator)) {
                    "Project package path escapes its import directory."
                }
                if (entry.isDirectory) {
                    output.mkdirs()
                } else {
                    output.parentFile?.mkdirs()
                    FileOutputStream(output).use { file ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val read = zip.read(buffer)
                            if (read < 0) break
                            totalBytes += read
                            require(totalBytes <= maxImportBytes) { "Project package exceeds the import size limit." }
                            file.write(buffer, 0, read)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
    }

    private fun templateScene(template: ProjectTemplate): SceneDocument = when (template) {
        ProjectTemplate.BLANK -> SceneDocument()
        ProjectTemplate.TOUCH -> SceneDocument(
            listOf(
                SceneObject(name = "Main Camera", hasCamera = true, primitive = null, y = 1.5f, z = 6f),
                SceneObject(name = "Touch Cube", y = 0.5f),
            ),
        )
        ProjectTemplate.PHYSICS -> SceneDocument(
            listOf(
                SceneObject(name = "Main Camera", hasCamera = true, primitive = null, y = 2f, z = 8f),
                SceneObject(name = "Box A", x = -1f, y = 1f, boxCollider = Triple(1f, 1f, 1f), rigidbodyMass = 1f),
                SceneObject(name = "Box B", y = 3f, boxCollider = Triple(1f, 1f, 1f), rigidbodyMass = 1f),
                SceneObject(name = "Box C", x = 1f, y = 5f, boxCollider = Triple(1f, 1f, 1f), rigidbodyMass = 1f),
            ),
        )
        ProjectTemplate.CHARACTER -> SceneDocument(
            listOf(
                SceneObject(name = "Main Camera", hasCamera = true, primitive = null, y = 1.7f, z = 7f),
                SceneObject(name = "Character", primitive = 1, y = 1f, scaleX = 0.65f, scaleY = 1.5f, scaleZ = 0.65f),
            ),
        )
    }

    private fun removeGeneratedGround(template: ProjectTemplate, scene: SceneDocument): SceneDocument {
        val filtered = scene.objects.filterNot { item ->
            if (item.name != "Ground" || item.primitive != 2 || item.rotationX != 0f || item.rotationZ != 0f) return@filterNot false
            when (template) {
                ProjectTemplate.TOUCH -> item.y == -1f && item.scaleX == 8f && item.scaleZ == 8f && item.boxCollider == null
                ProjectTemplate.PHYSICS -> item.y == -1f && item.scaleX == 8f && item.scaleZ == 8f && item.boxCollider == Triple(16f, 1f, 16f)
                ProjectTemplate.CHARACTER -> item.y == -0.5f && item.scaleX == 6f && item.scaleZ == 6f && item.boxCollider == null
                ProjectTemplate.BLANK -> false
            }
        }
        return if (filtered.size == scene.objects.size) scene else SceneDocument(filtered)
    }

    private fun projectDirectory(id: String): File {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid project identifier." }
        val directory = File(root, id).canonicalFile
        require(directory.parentFile == root.canonicalFile && directory.isDirectory) { "Project is no longer available." }
        return directory
    }

    private fun readRecord(directory: File, verifyDirectoryId: Boolean = true): ProjectRecord {
        val json = JSONObject(File(directory, PROJECT_FILE).readText(Charsets.UTF_8))
        val id = json.getString("id")
        require(id.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Project manifest has an invalid identifier." }
        require(!verifyDirectoryId || id == directory.name) { "Project manifest identifier does not match its directory." }
        val name = json.getString("name").trim()
        validateProjectName(name)
        val packageId = json.optString("packageId", "com.studio.game")
        require(packageId.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))) { "Project manifest has an invalid Android package ID." }
        val mode = json.getString("mode")
        require(ProjectMode.entries.any { it.wireValue == mode }) { "Project manifest has an unsupported project mode." }
        val template = json.getString("template")
        require(ProjectTemplate.entries.any { it.wireValue == template }) { "Project manifest has an unsupported template." }
        val schemaVersion = json.optInt("schemaVersion", 1)
        require(schemaVersion in 1..PROJECT_SCHEMA) { "Unsupported project manifest schema $schemaVersion." }
        val platformCapabilities = if (schemaVersion == 1) {
            if (ProjectMode.fromWire(mode) == ProjectMode.ANDROID_WINDOWS) setOf("android", "windows") else setOf("android")
        } else {
            val array = json.getJSONArray("platformCapabilities")
            val values = (0 until array.length()).map { array.getString(it) }
            val capabilities = values.toSet()
            require(values.size == capabilities.size && capabilities.contains("android")) { "Project manifest has invalid platform capabilities." }
            require(capabilities.all { it == "android" || it == "windows" }) { "Project manifest has an unsupported platform capability." }
            require(("windows" in capabilities) == (ProjectMode.fromWire(mode) == ProjectMode.ANDROID_WINDOWS)) {
                "Project mode does not match its platform capabilities."
            }
            val platformSettings = json.getJSONObject("platformSettings")
            val androidSettings = platformSettings.getJSONObject("android")
            val windowsSettings = platformSettings.getJSONObject("windows")
            require(androidSettings.getBoolean("enabled") && androidSettings.getString("packageId") == packageId) {
                "Project manifest has invalid Android platform settings."
            }
            val minSdk = androidSettings.getInt("minSdk")
            val targetSdk = androidSettings.getInt("targetSdk")
            require(minSdk in 21..100 && targetSdk in minSdk..100) { "Project manifest has invalid Android SDK settings." }
            require(windowsSettings.getBoolean("enabled") == ("windows" in capabilities)) {
                "Project manifest has invalid Windows platform settings."
            }
            capabilities
        }
        val record = ProjectRecord(
            id = id,
            name = name,
            packageId = packageId,
            mode = ProjectMode.fromWire(mode),
            template = ProjectTemplate.fromWire(template),
            createdAt = json.optLong("createdAt", 0L),
            modifiedAt = json.optLong("modifiedAt", 0L),
            rootPath = directory.absolutePath,
            aspectMode = GameAspectMode.fromWire(json.optString("aspectMode")),
            customRenderPipeline = json.optBoolean("customRenderPipeline", false),
            scriptRuntime = if (schemaVersion >= 3) {
                ProjectScriptRuntime.fromWire(json.optString("scriptRuntime"))
            } else {
                ProjectScriptRuntime.NONE
            },
            lastOpenedAt = json.optLong("lastOpenedAt", json.optLong("modifiedAt", 0L)),
            engineVersion = if (schemaVersion == 1) "unknown" else json.getString("engineVersion"),
            templateVersion = if (schemaVersion == 1) 1 else json.getInt("templateVersion"),
            platformCapabilities = platformCapabilities,
        )
        require(record.templateVersion > 0) { "Project manifest has an invalid template version." }
        if (schemaVersion < PROJECT_SCHEMA) writeRecord(directory, record)
        return record
    }

    private fun writeRecord(directory: File, record: ProjectRecord) {
        val json = JSONObject()
            .put("schemaVersion", PROJECT_SCHEMA)
            .put("id", record.id)
            .put("name", record.name)
            .put("packageId", record.packageId)
            .put("mode", record.mode.wireValue)
            .put("template", record.template.wireValue)
            .put("aspectMode", record.aspectMode.wireValue)
            .put("customRenderPipeline", record.customRenderPipeline)
            .put("scriptRuntime", record.scriptRuntime.wireValue)
            .put("engineVersion", record.engineVersion)
            .put("templateVersion", record.templateVersion)
            .put("platformCapabilities", org.json.JSONArray(record.platformCapabilities.sorted()))
            .put(
                "platformSettings",
                JSONObject()
                    .put(
                        "android",
                        JSONObject()
                            .put("enabled", true)
                            .put("packageId", record.packageId)
                            .put("minSdk", 31)
                            .put("targetSdk", 35),
                    )
                    .put(
                        "windows",
                        JSONObject()
                            .put("enabled", "windows" in record.platformCapabilities)
                            .put("architecture", "x64"),
                    ),
            )
            .put("createdAt", record.createdAt)
            .put("modifiedAt", record.modifiedAt)
            .put("lastOpenedAt", record.lastOpenedAt)
        val target = File(directory, PROJECT_FILE)
        atomicWrite(target, json.toString(2).toByteArray(Charsets.UTF_8))
    }

    private fun atomicWrite(target: File, bytes: ByteArray) {
        val temp = File(target.parentFile, "${target.name}.tmp-${UUID.randomUUID()}")
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            Files.move(temp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun copyDirectory(source: File, destination: File) {
        source.walkTopDown().forEach { file ->
            val target = File(destination, file.relativeTo(source).path)
            if (file.isDirectory) target.mkdirs() else {
                target.parentFile?.mkdirs()
                file.copyTo(target, overwrite = true)
            }
        }
    }

    private fun putFile(zip: ZipOutputStream, file: File, path: String) {
        zip.putNextEntry(ZipEntry(path))
        FileInputStream(file).use { it.copyTo(zip) }
        zip.closeEntry()
    }

    private fun validateProjectName(value: String) {
        require(value.isNotBlank() && value.length <= 120) { "Project name must contain 1 to 120 characters." }
        require(value.none { it.isISOControl() || it == '/' || it == '\\' }) { "Project name contains unsupported characters." }
    }

    private fun isPortableSegment(segment: String): Boolean {
        if (segment.endsWith(' ') || segment.endsWith('.')) return false
        if (segment.any { it in "<>:\"|?*" }) return false
        val stem = segment.substringBefore('.').uppercase()
        if (stem in setOf("CON", "PRN", "AUX", "NUL")) return false
        if (stem.matches(Regex("COM[1-9]|LPT[1-9]"))) return false
        return true
    }

    private fun recoverStagingDirectories() {
        root.listFiles()?.filter { it.isDirectory && it.name.startsWith(".replace-") }?.forEach { backup ->
            val id = backup.name.removePrefix(".replace-")
            val target = File(root, id)
            if (target.exists()) backup.deleteRecursively()
            else runCatching { Files.move(backup.toPath(), target.toPath(), ATOMIC_MOVE) }
        }
        root.listFiles()?.filter {
            it.isDirectory && (it.name.startsWith(".import-") || it.name.startsWith(".duplicate-"))
        }?.forEach { it.deleteRecursively() }
    }

    companion object {
        const val PROJECT_FILE = "project.json"
        private const val PROJECT_SCHEMA = 3
        private const val MAX_IMPORT_ENTRIES = 20_000
        private const val MAX_IMPORT_BYTES = 512L * 1024 * 1024
    }
}

class ProjectNameConflict(val projectName: String, val existingProjectId: String) : IllegalStateException("A project named '$projectName' already exists.")
