package com.runtimevulkan.android.ui

import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.compose.foundation.layout.Row
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.runtimevulkan.android.BuildConfig
import com.runtimevulkan.android.EnginePackageInspector
import com.runtimevulkan.android.EnginePackageStatus
import com.runtimevulkan.android.EngineServiceClient
import com.runtimevulkan.android.EngineUpdateRepository
import com.runtimevulkan.android.data.ProjectNameConflict
import com.runtimevulkan.android.data.ProjectRepository
import com.runtimevulkan.android.data.SceneHistory
import com.runtimevulkan.android.model.EditorLayout
import com.runtimevulkan.android.model.GameAspectMode
import com.runtimevulkan.android.model.HubSection
import com.runtimevulkan.android.model.HubViewMode
import com.runtimevulkan.android.model.ProjectMode
import com.runtimevulkan.android.model.ProjectRecord
import com.runtimevulkan.android.model.ProjectTemplate
import com.runtimevulkan.android.model.ProjectSortOrder
import com.runtimevulkan.android.model.ProjectScriptRuntime
import com.runtimevulkan.android.model.SceneDocument
import com.runtimevulkan.android.model.SceneObject
import com.runtimevulkan.android.scripting.ScriptRuntimeStartupCoordinator
import com.runtimevulkan.android.scripting.RuntimePackageTrustRootResourceProvider
import com.runtimevulkan.engine.EngineUpdateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private enum class AppRoute { HUB, MODE, TEMPLATE, CONFIGURE, EDITOR, RUN }
private data class ExportRequest(val projectId: String, val sceneOnly: Boolean)
private data class DeleteRequest(val project: ProjectRecord)
private data class RenameRequest(val project: ProjectRecord)
private data class ImportConflict(val file: File, val name: String, val projectId: String)
private class EnginePatchFallbackException(val status: EnginePackageStatus) :
    IllegalStateException("补丁包未能通过原生接口验证，已自动恢复 APK 内置引擎 ${status.versionName}。")

private fun EngineServiceClient.readPackageStatus() = EnginePackageStatus(
    engineVersionName(),
    engineVersionCode(),
    patchRevision(),
    patchDate(),
    hotPatched(),
)

private suspend fun awaitEnginePackageStatus(
    context: android.content.Context,
    accept: (EnginePackageStatus) -> Boolean,
): EnginePackageStatus {
    var lastError: Throwable? = null
    repeat(12) {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                EngineServiceClient(context).use { it.readPackageStatus() }
            }
        }
        if (result.isSuccess) {
            val status = result.getOrThrow()
            if (accept(status)) return status
        } else {
            lastError = result.exceptionOrNull()
        }
        delay(250)
    }
    throw IllegalStateException("引擎服务重启后未报告预期版本。", lastError)
}

@Composable
fun EngineApp() {
    val context = LocalContext.current
    val repository = remember { ProjectRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val preferences = remember { context.getSharedPreferences("editor-preferences", 0) }
    var startupFinished by rememberSaveable { mutableStateOf(false) }
    var engineStatus by remember { mutableStateOf(EnginePackageInspector.inspect(context)) }

    var route by remember { mutableStateOf(AppRoute.HUB) }
    var hubSection by remember { mutableStateOf(HubSection.PROJECTS) }
    var viewMode by rememberSaveable {
        mutableStateOf(if (preferences.getString("project-view", "list") == "grid") HubViewMode.GRID else HubViewMode.LIST)
    }
    var projectSortOrder by rememberSaveable {
        mutableStateOf(ProjectSortOrder.fromWire(preferences.getString("project-sort", null)))
    }
    var projects by remember { mutableStateOf(emptyList<ProjectRecord>()) }
    var chosenMode by remember { mutableStateOf<ProjectMode?>(null) }
    var chosenTemplate by rememberSaveable { mutableStateOf(ProjectTemplate.BLANK.wireValue) }
    var activeProject by remember { mutableStateOf<ProjectRecord?>(null) }
    var scene by remember { mutableStateOf(SceneDocument()) }
    var savedScene by remember { mutableStateOf(SceneDocument()) }
    var sceneHistory by remember { mutableStateOf(SceneHistory()) }
    val editorDirty = scene != savedScene
    var editorLayout by rememberSaveable {
        mutableStateOf(runCatching { EditorLayout.valueOf(preferences.getString("editor-layout", "A") ?: "A") }.getOrDefault(EditorLayout.A))
    }
    var pendingExport by remember { mutableStateOf<ExportRequest?>(null) }
    var pendingDelete by remember { mutableStateOf<DeleteRequest?>(null) }
    var pendingRename by remember { mutableStateOf<RenameRequest?>(null) }
    var pendingImportConflict by remember { mutableStateOf<ImportConflict?>(null) }
    var pendingReplaceImport by remember { mutableStateOf<ImportConflict?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showRunSaveDialog by remember { mutableStateOf(false) }
    var showLeaveEditorDialog by remember { mutableStateOf(false) }
    var showRollbackEngineDialog by remember { mutableStateOf(false) }

    fun refreshProjects() {
        scope.launch {
            projects = withContext(Dispatchers.IO) { repository.listProjects() }
        }
    }

    fun openProject(project: ProjectRecord) {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val openedProject = repository.markOpened(project.id)
                    openedProject to repository.loadScene(openedProject.id)
                }
            }.onSuccess { (openedProject, loaded) ->
                activeProject = openedProject
                scene = loaded
                savedScene = loaded
                sceneHistory = SceneHistory()
                route = AppRoute.EDITOR
                refreshProjects()
            }.onFailure { errorMessage = it.message ?: "无法打开项目。" }
        }
    }

    fun saveScene(onComplete: (() -> Unit)? = null) {
        val project = activeProject ?: return
        val snapshot = scene
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.saveScene(project.id, snapshot) } }
                .onSuccess {
                    savedScene = snapshot
                    refreshProjects()
                    onComplete?.invoke()
                }
                .onFailure { errorMessage = it.message ?: "无法保存场景。" }
        }
    }

    fun createProject(
        name: String,
        packageId: String,
        aspectMode: GameAspectMode,
        customRenderPipeline: Boolean,
        scriptRuntime: ProjectScriptRuntime,
    ) {
        val mode = chosenMode ?: return
        val template = ProjectTemplate.fromWire(chosenTemplate)
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    repository.createProject(
                        name,
                        packageId,
                        mode,
                        template,
                        aspectMode,
                        customRenderPipeline,
                        scriptRuntime,
                        engineStatus.versionName,
                    )
                }
            }
                .onSuccess { openProject(it) }
                .onFailure { errorMessage = it.message ?: "无法创建项目。" }
        }
    }

    fun beginCreate() {
        chosenMode = null
        chosenTemplate = ProjectTemplate.BLANK.wireValue
        route = AppRoute.MODE
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val packageFile = File(context.cacheDir, "import-${System.currentTimeMillis()}.rvproj")
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(packageFile).use { output -> input.copyTo(output) }
                        } ?: error("无法读取项目包。")
                    }
                    withContext(Dispatchers.IO) { repository.importProject(packageFile.inputStream()) }
                }.onSuccess {
                    packageFile.delete()
                    refreshProjects()
                    hubSection = HubSection.PROJECTS
                }.onFailure { error ->
                    if (error is ProjectNameConflict) {
                        pendingImportConflict = ImportConflict(
                            file = packageFile,
                            name = error.projectName,
                            projectId = error.existingProjectId,
                        )
                    } else {
                        packageFile.delete()
                        errorMessage = error.message ?: "导入项目失败。"
                    }
                }
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        val request = pendingExport
        pendingExport = null
        if (uri != null && request != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            if (request.sceneOnly) repository.exportScenePackage(request.projectId, output)
                            else repository.exportProject(request.projectId, output)
                        } ?: error("无法写入目标文件。")
                    }
                }.onFailure { errorMessage = it.message ?: "导出失败。" }
            }
        }
    }

    val enginePatchLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val installed = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { EngineUpdateRepository.apply(context, it) }
                            ?: error("无法读取引擎补丁文件。")
                    }
                    withContext(Dispatchers.IO) {
                        EngineServiceClient(context).use { it.restartForHotUpdate() }
                    }
                    val loadedStatus = awaitEnginePackageStatus(context) { status ->
                        status == installed ||
                            (status.versionName == BuildConfig.ENGINE_VERSION_TARGET &&
                                status.versionCode == BuildConfig.ENGINE_VERSION_CODE &&
                                status.patchRevision == 0 && !status.hotPatched)
                    }
                    require(
                        loadedStatus.versionName == installed.versionName &&
                            loadedStatus.versionCode == installed.versionCode &&
                            loadedStatus.patchRevision == installed.patchRevision &&
                            loadedStatus.patchDate == installed.patchDate &&
                            loadedStatus.hotPatched == installed.hotPatched,
                    ) {
                        "补丁已写入，但引擎进程实际加载为 ${loadedStatus.versionName} 修订 ${loadedStatus.patchRevision}；请还原内置版本后重试。"
                    }
                    if (loadedStatus != installed) throw EnginePatchFallbackException(loadedStatus)
                    loadedStatus
                }.onSuccess { installed ->
                    engineStatus = EnginePackageStatus(
                        installed.versionName,
                        installed.versionCode,
                        installed.patchRevision,
                        installed.patchDate,
                        installed.hotPatched,
                    )
                }.onFailure { error ->
                    engineStatus = (error as? EnginePatchFallbackException)?.status
                        ?: EnginePackageInspector.inspect(context)
                    errorMessage = error.message ?: "应用内引擎更新失败。"
                }
            }
        }
    }

    fun requestImport() = importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))

    LaunchedEffect(Unit) {
        refreshProjects()
        engineStatus = EnginePackageInspector.inspect(context)
        withContext(Dispatchers.IO) {
            val targetAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
            val trustRootBuild = RuntimePackageTrustRootResourceProvider.resolve(
                context = context,
                isDebug = BuildConfig.DEBUG,
                expectedReleaseKeyId = null,
                expectedReleaseFingerprint = null,
            )
            ScriptRuntimeStartupCoordinator.inspect(
                privateRoot = File(context.filesDir, "runtime-packages"),
                targetAbi = targetAbi,
                trustRoot = trustRootBuild.resolution,
            )
        }.also { snapshot ->
            Log.i(
                "RuntimeVulkan",
                "Script runtime startup: ${snapshot.decision.diagnosticCode}; " +
                    "active=${snapshot.activePackage.code}; " +
                    "bridge=${snapshot.bridgePolicy.diagnosticCode}; " +
                    "registration=${snapshot.registration.diagnosticCode}; " +
                    "execution=${snapshot.executionGate.diagnosticCode}; " +
                    "managedExecution=${snapshot.decision.managedExecutionEnabled}",
            )
        }
    }

    BackHandler(enabled = route != AppRoute.HUB) {
        when (route) {
            AppRoute.MODE -> route = AppRoute.HUB
            AppRoute.TEMPLATE -> route = AppRoute.MODE
            AppRoute.CONFIGURE -> route = AppRoute.TEMPLATE
            AppRoute.EDITOR -> {
                if (editorDirty) showLeaveEditorDialog = true else {
                    route = AppRoute.HUB
                    refreshProjects()
                }
            }
            AppRoute.RUN -> route = AppRoute.EDITOR
            AppRoute.HUB -> Unit
        }
    }

    if (!startupFinished) {
        StartupScreen(
            appVersion = BuildConfig.VERSION_NAME,
            engineVersion = engineStatus.versionName,
            appPatchRevision = BuildConfig.APP_PATCH_REVISION,
            patchDate = BuildConfig.PATCH_DATE,
            onFinished = { startupFinished = true },
        )
    } else when (route) {
        AppRoute.HUB -> HubScreen(
            projects = projects,
            section = hubSection,
            viewMode = viewMode,
            sortOrder = projectSortOrder,
            onSectionChange = { section ->
                hubSection = section
                if (section == HubSection.IMPORT) requestImport()
            },
            onViewModeChange = { mode ->
                viewMode = mode
                preferences.edit().putString("project-view", if (mode == HubViewMode.GRID) "grid" else "list").apply()
            },
            onSortOrderChange = { order ->
                projectSortOrder = order
                preferences.edit().putString("project-sort", order.wireValue).apply()
            },
            onCreate = ::beginCreate,
            onOpen = ::openProject,
            onImport = ::requestImport,
            onExport = { project, sceneOnly ->
                pendingExport = ExportRequest(project.id, sceneOnly)
                val safeName = project.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val fileName = if (sceneOnly) "$safeName-scene.rvscene.zip" else "$safeName.rvproj"
                exportLauncher.launch(fileName)
            },
            onRename = { pendingRename = RenameRequest(it) },
            onDelete = { pendingDelete = DeleteRequest(it) },
            onDuplicate = { project ->
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { repository.duplicateProject(project.id) } }
                        .onSuccess { refreshProjects() }
                        .onFailure { errorMessage = it.message ?: "复制失败。" }
                }
            },
            appVersion = BuildConfig.VERSION_NAME,
            patchDate = BuildConfig.PATCH_DATE,
            engineStatus = engineStatus,
            onImportEnginePatch = { enginePatchLauncher.launch(arrayOf("application/vnd.runtimevulkan.engine-update", "application/zip", "application/octet-stream", "*/*")) },
            onRollbackEnginePatch = { showRollbackEngineDialog = true },
        )

        AppRoute.MODE -> ModeSelectionScreen(
            selectedMode = chosenMode,
            onSelect = { chosenMode = it },
            onContinue = { if (chosenMode != null) route = AppRoute.TEMPLATE },
            onCancel = { route = AppRoute.HUB },
        )

        AppRoute.TEMPLATE -> TemplateSelectionScreen(
            selectedTemplate = ProjectTemplate.fromWire(chosenTemplate),
            mode = chosenMode ?: ProjectMode.ANDROID_ONLY,
            onSelect = { chosenTemplate = it.wireValue },
            onContinue = { route = AppRoute.CONFIGURE },
            onBack = { route = AppRoute.MODE },
        )

        AppRoute.CONFIGURE -> ProjectConfigurationScreen(
            mode = chosenMode ?: ProjectMode.ANDROID_ONLY,
            template = ProjectTemplate.fromWire(chosenTemplate),
            privateLocation = "App storage / Projects",
            onBack = { route = AppRoute.TEMPLATE },
            onCreate = { name, packageId, aspectMode, customRenderPipeline, scriptRuntime ->
                createProject(name, packageId, aspectMode, customRenderPipeline, scriptRuntime)
            },
        )

        AppRoute.EDITOR -> activeProject?.let { project ->
            EditorScreen(
                project = project,
                scene = scene,
                history = sceneHistory,
                dirty = editorDirty,
                layout = editorLayout,
                onLayoutChange = {
                    editorLayout = it
                    preferences.edit().putString("editor-layout", it.name).apply()
                },
                onSceneChange = { scene = it },
                onSave = { saveScene() },
                onRun = {
                    if (editorDirty) showRunSaveDialog = true else route = AppRoute.RUN
                },
                onBack = {
                    if (editorDirty) showLeaveEditorDialog = true else {
                        route = AppRoute.HUB
                        refreshProjects()
                    }
                },
            )
        }

        AppRoute.RUN -> activeProject?.let { project ->
            RuntimeScreen(
                project = project,
                scene = scene,
                aspectMode = project.aspectMode,
                onStop = { route = AppRoute.EDITOR },
                onSceneStep = { frame ->
                    if (frame > 0) Unit
                },
            )
        }
    }

    if (showRunSaveDialog) {
        AlertDialog(
            onDismissRequest = { showRunSaveDialog = false },
            title = { Text("场景尚未保存") },
            text = { Text("运行前先保存当前编辑，之后再启动游戏。") },
            confirmButton = {
                TextButton(onClick = {
                    showRunSaveDialog = false
                    saveScene { route = AppRoute.RUN }
                }) { Text("保存并运行") }
            },
            dismissButton = { TextButton(onClick = { showRunSaveDialog = false }) { Text("取消") } },
        )
    }

    if (showLeaveEditorDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveEditorDialog = false },
            title = { Text("场景有未保存修改") },
            text = { Text("离开前要保存这些修改吗？") },
            confirmButton = {
                TextButton(onClick = {
                    showLeaveEditorDialog = false
                    saveScene {
                        route = AppRoute.HUB
                        refreshProjects()
                    }
                }) { Text("保存并离开") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showLeaveEditorDialog = false
                        route = AppRoute.HUB
                        refreshProjects()
                    }) { Text("丢弃") }
                    TextButton(onClick = { showLeaveEditorDialog = false }) { Text("留在编辑器") }
                }
            },
        )
    }

    if (showRollbackEngineDialog) {
        AlertDialog(
            onDismissRequest = { showRollbackEngineDialog = false },
            title = { Text("还原内置引擎？") },
            text = { Text("应用内引擎补丁会停用；已保存的项目和场景不会更改。下次启动运行视图时会重新加载 APK 内的引擎版本。") },
            confirmButton = {
                TextButton(onClick = {
                    showRollbackEngineDialog = false
                    EngineUpdateStore.clearActive(context)
                    engineStatus = EnginePackageInspector.inspect(context)
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                EngineServiceClient(context).use { it.restartForHotUpdate() }
                            }
                            val loadedStatus = awaitEnginePackageStatus(context) {
                                it.versionName == BuildConfig.ENGINE_VERSION_TARGET &&
                                    it.versionCode == BuildConfig.ENGINE_VERSION_CODE &&
                                    it.patchRevision == 0 && !it.hotPatched
                            }
                        }.onFailure { errorMessage = it.message ?: "引擎已设为内置版本，但当前进程重启未完成。" }
                    }
                }) { Text("还原") }
            },
            dismissButton = { TextButton(onClick = { showRollbackEngineDialog = false }) { Text("取消") } },
        )
    }

    pendingDelete?.let { request ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除项目？") },
            text = { Text("“${request.project.name}”的项目文件和场景将从此设备永久删除。此操作无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { repository.deleteProject(request.project.id) } }
                            .onSuccess { refreshProjects() }
                            .onFailure { errorMessage = it.message ?: "删除失败。" }
                    }
                }) { Text("删除文件") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }

    pendingRename?.let { request ->
        RenameProjectDialog(
            project = request.project,
            onDismiss = { pendingRename = null },
            onRename = { name ->
                pendingRename = null
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { repository.renameProject(request.project.id, name) } }
                        .onSuccess { refreshProjects() }
                        .onFailure { errorMessage = it.message ?: "重命名失败。" }
                }
            },
        )
    }

    pendingImportConflict?.let { conflict ->
        AlertDialog(
            onDismissRequest = { pendingImportConflict?.file?.delete(); pendingImportConflict = null },
            title = { Text("项目名称已存在") },
            text = { Text("“${conflict.name}”已在项目库中。你可以另存为副本，或替换现有项目。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingImportConflict = null
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                val base = "${conflict.name} Copy"
                                val taken = projects.map { it.name.lowercase() }.toSet()
                                var copyName = base
                                var suffix = 2
                                while (copyName.lowercase() in taken) copyName = "$base $suffix".also { suffix++ }
                                conflict.file.inputStream().use { repository.importProject(it, requestedName = copyName) }
                            }
                        }.onSuccess { conflict.file.delete(); refreshProjects() }.onFailure { conflict.file.delete(); errorMessage = it.message ?: "导入失败。" }
                    }
                }) { Text("另存为新项目") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingImportConflict = null
                    pendingReplaceImport = conflict
                }) { Text("继续替换…") }
            },
        )
    }

    pendingReplaceImport?.let { conflict ->
        AlertDialog(
            onDismissRequest = { conflict.file.delete(); pendingReplaceImport = null },
            title = { Text("再次确认替换") },
            text = { Text("即将删除“${conflict.name}”当前项目文件，并使用导入包替换。此操作无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingReplaceImport = null
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                conflict.file.inputStream().use {
                                    repository.importProject(it, replaceId = conflict.projectId)
                                }
                            }
                        }.onSuccess { conflict.file.delete(); refreshProjects() }
                            .onFailure { conflict.file.delete(); errorMessage = it.message ?: "替换失败。" }
                    }
                }) { Text("替换项目文件") }
            },
            dismissButton = {
                TextButton(onClick = { conflict.file.delete(); pendingReplaceImport = null }) { Text("取消替换") }
            },
        )
    }

    errorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("操作未完成") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { errorMessage = null }) { Text("确定") } },
        )
    }
}
