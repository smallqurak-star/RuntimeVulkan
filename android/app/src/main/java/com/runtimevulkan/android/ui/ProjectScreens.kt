package com.runtimevulkan.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runtimevulkan.android.model.HubSection
import com.runtimevulkan.android.model.HubViewMode
import com.runtimevulkan.android.model.GameAspectMode
import com.runtimevulkan.android.model.ProjectMode
import com.runtimevulkan.android.model.ProjectRecord
import com.runtimevulkan.android.model.ProjectSortOrder
import com.runtimevulkan.android.model.ProjectTemplate
import com.runtimevulkan.android.model.ProjectScriptRuntime
import com.runtimevulkan.android.model.sortProjectRecords
import com.runtimevulkan.android.EnginePackageStatus
import java.io.File

@Composable
fun HubScreen(
    projects: List<ProjectRecord>,
    section: HubSection,
    viewMode: HubViewMode,
    sortOrder: ProjectSortOrder,
    onSectionChange: (HubSection) -> Unit,
    onViewModeChange: (HubViewMode) -> Unit,
    onSortOrderChange: (ProjectSortOrder) -> Unit,
    onCreate: () -> Unit,
    onOpen: (ProjectRecord) -> Unit,
    onImport: () -> Unit,
    onExport: (ProjectRecord, Boolean) -> Unit,
    onRename: (ProjectRecord) -> Unit,
    onDelete: (ProjectRecord) -> Unit,
    onDuplicate: (ProjectRecord) -> Unit,
    appVersion: String,
    patchDate: String,
    engineStatus: EnginePackageStatus,
    onImportEnginePatch: () -> Unit,
    onRollbackEnginePatch: () -> Unit,
) {
    val typography = MaterialTheme.typography
    val compactTypography = typography.copy(
        headlineMedium = typography.headlineMedium.copy(fontSize = 24.sp),
        titleLarge = typography.titleLarge.copy(fontSize = 19.sp),
        titleMedium = typography.titleMedium.copy(fontSize = 14.sp),
        titleSmall = typography.titleSmall.copy(fontSize = 13.sp),
        bodyLarge = typography.bodyLarge.copy(fontSize = 15.sp),
        bodyMedium = typography.bodyMedium.copy(fontSize = 13.sp),
        bodySmall = typography.bodySmall.copy(fontSize = 11.sp),
        labelLarge = typography.labelLarge.copy(fontSize = 13.sp),
        labelMedium = typography.labelMedium.copy(fontSize = 11.sp),
        labelSmall = typography.labelSmall.copy(fontSize = 10.sp),
    )
    MaterialTheme(typography = compactTypography) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    modifier = Modifier.fillMaxHeight(),
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    Text("RV", Modifier.padding(top = 14.dp, bottom = 12.dp), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    HubSection.entries.forEach { item ->
                        val icon = when (item) {
                            HubSection.PROJECTS -> Icons.Outlined.Home
                            HubSection.IMPORT -> Icons.Outlined.UploadFile
                            HubSection.SETTINGS -> Icons.Outlined.Settings
                        }
                        NavigationRailItem(
                            selected = section == item,
                            onClick = { onSectionChange(item) },
                            icon = { Icon(icon, contentDescription = item.label) },
                            label = { Text(item.label, fontSize = 11.sp) },
                            alwaysShowLabel = true,
                        )
                    }
                }
                Divider(Modifier.fillMaxHeight().width(1.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 14.dp)) {
                    when (section) {
                        HubSection.PROJECTS -> ProjectLibrary(
                            projects,
                            viewMode,
                            sortOrder,
                            onViewModeChange,
                            onSortOrderChange,
                            onCreate,
                            onOpen,
                            onImport,
                            onExport,
                            onRename,
                            onDelete,
                            onDuplicate,
                        )
                        HubSection.IMPORT -> ImportLibrary(onImport)
                        HubSection.SETTINGS -> SettingsLibrary(
                            projects.size, appVersion, patchDate, engineStatus, onImportEnginePatch, onRollbackEnginePatch,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectLibrary(
    projects: List<ProjectRecord>,
    viewMode: HubViewMode,
    sortOrder: ProjectSortOrder,
    onViewModeChange: (HubViewMode) -> Unit,
    onSortOrderChange: (ProjectSortOrder) -> Unit,
    onCreate: () -> Unit,
    onOpen: (ProjectRecord) -> Unit,
    onImport: () -> Unit,
    onExport: (ProjectRecord, Boolean) -> Unit,
    onRename: (ProjectRecord) -> Unit,
    onDelete: (ProjectRecord) -> Unit,
    onDuplicate: (ProjectRecord) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var sortExpanded by remember { mutableStateOf(false) }
    val filtered = sortProjectRecords(
        projects.filter { it.name.contains(search, ignoreCase = true) || it.packageId.contains(search, ignoreCase = true) },
        sortOrder,
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("项目", modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text("最近项目 · ${projects.size}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            modifier = Modifier.width(235.dp).height(54.dp).semantics { contentDescription = "查找项目" },
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            placeholder = { Text("查找项目") },
            textStyle = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.width(10.dp))
        Button(onClick = onCreate) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(7.dp)); Text("新建项目") }
    }
    Row(Modifier.padding(top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onImport) { Icon(Icons.Outlined.FolderOpen, null); Spacer(Modifier.width(6.dp)); Text("打开 / 导入") }
        Text(
            "项目默认保存在应用目录，可导出到设备文件夹。",
            Modifier.weight(1f).align(Alignment.CenterVertically),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box {
            IconButton(onClick = { sortExpanded = true }) {
                Icon(Icons.AutoMirrored.Outlined.Sort, "项目排序")
            }
            DropdownMenu(expanded = sortExpanded, onDismissRequest = { sortExpanded = false }) {
                ProjectSortOrder.entries.forEach { order ->
                    DropdownMenuItem(
                        text = { Text(order.label) },
                        leadingIcon = { if (order == sortOrder) Icon(Icons.Outlined.Check, null) },
                        onClick = {
                            onSortOrderChange(order)
                            sortExpanded = false
                        },
                    )
                }
            }
        }
        IconButton(onClick = { onViewModeChange(HubViewMode.LIST) }) {
            Icon(Icons.Outlined.ViewList, "列表", tint = if (viewMode == HubViewMode.LIST) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { onViewModeChange(HubViewMode.GRID) }) {
            Icon(Icons.Outlined.GridView, "网格", tint = if (viewMode == HubViewMode.GRID) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    if (filtered.isEmpty()) {
        EmptyProjectState(search.isNotBlank(), onCreate, onImport)
    } else if (viewMode == HubViewMode.LIST) {
        LazyColumn(Modifier.fillMaxSize().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(filtered, key = { it.id }) { project ->
                ProjectListRow(project, onOpen, onExport, onRename, onDelete, onDuplicate)
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 250.dp),
            modifier = Modifier.fillMaxSize().padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(filtered, key = { it.id }) { project ->
                ProjectGridCard(project, onOpen, onExport, onRename, onDelete, onDuplicate)
            }
        }
    }
}

@Composable
private fun EmptyProjectState(searching: Boolean, onCreate: () -> Unit, onImport: () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Text(if (searching) "没有匹配的项目" else "项目库为空", style = MaterialTheme.typography.titleLarge)
        Text(if (searching) "修改搜索条件，或导入另一个项目。" else "新建空白 3D 项目，或打开设备中的项目包。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onCreate) { Text("新建项目") }
            OutlinedButton(onClick = onImport) { Text("打开项目") }
        }
    }
}

@Composable
private fun ProjectListRow(
    project: ProjectRecord,
    onOpen: (ProjectRecord) -> Unit,
    onExport: (ProjectRecord, Boolean) -> Unit,
    onRename: (ProjectRecord) -> Unit,
    onDelete: (ProjectRecord) -> Unit,
    onDuplicate: (ProjectRecord) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(9.dp)).clickable { onOpen(project) }.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TemplateThumbnail(project.template, Modifier.size(width = 92.dp, height = 56.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${project.template.title}  ·  ${project.mode.title}  ·  ${project.aspectMode.label}  ·  ${if (project.customRenderPipeline) "自定义管线" else "内置管线"}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text(File(project.rootPath).absolutePath, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AssistChip(
            onClick = { onOpen(project) },
            modifier = Modifier.semantics { contentDescription = "打开 ${project.name}" },
            label = { Text("打开") },
            leadingIcon = { Icon(Icons.Outlined.OpenInNew, null, Modifier.size(15.dp)) },
        )
        ProjectMenu(project, onExport, onRename, onDelete, onDuplicate)
    }
}

@Composable
private fun ProjectGridCard(
    project: ProjectRecord,
    onOpen: (ProjectRecord) -> Unit,
    onExport: (ProjectRecord, Boolean) -> Unit,
    onRename: (ProjectRecord) -> Unit,
    onDelete: (ProjectRecord) -> Unit,
    onDuplicate: (ProjectRecord) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onOpen(project) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(10.dp),
    ) {
        Column {
            TemplateThumbnail(project.template, Modifier.fillMaxWidth().height(125.dp))
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(project.template.title, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                ProjectMenu(project, onExport, onRename, onDelete, onDuplicate)
            }
            Text(project.mode.title, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ProjectMenu(
    project: ProjectRecord,
    onExport: (ProjectRecord, Boolean) -> Unit,
    onRename: (ProjectRecord) -> Unit,
    onDelete: (ProjectRecord) -> Unit,
    onDuplicate: (ProjectRecord) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(Icons.Outlined.MoreVert, "${project.name} 项目操作") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("重命名") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { expanded = false; onRename(project) })
            DropdownMenuItem(text = { Text("复制项目") }, leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) }, onClick = { expanded = false; onDuplicate(project) })
            DropdownMenuItem(text = { Text("导出完整项目") }, leadingIcon = { Icon(Icons.Outlined.UploadFile, null) }, onClick = { expanded = false; onExport(project, false) })
            DropdownMenuItem(text = { Text("导出当前场景") }, onClick = { expanded = false; onExport(project, true) })
            DropdownMenuItem(text = { Text("删除项目文件") }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { expanded = false; onDelete(project) })
        }
    }
}

@Composable
private fun ImportLibrary(onImport: () -> Unit) {
    WorkspaceHeading("打开或导入项目", "项目包通过 Android 系统文件选择器读写")
    ElevatedCard(Modifier.fillMaxWidth().padding(top = 18.dp), colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.FolderOpen, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text("选择 .rvproj 项目包", style = MaterialTheme.typography.titleMedium)
                Text("导入设备文件夹中的项目包；同名时可另存为副本或替换。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = onImport) { Text("选择文件") }
        }
    }
}

@Composable
private fun SettingsLibrary(
    projectCount: Int,
    appVersion: String,
    patchDate: String,
    engineStatus: EnginePackageStatus,
    onImportEnginePatch: () -> Unit,
    onRollbackEnginePatch: () -> Unit,
) {
    WorkspaceHeading("设置", "版本与引擎")
    Card(Modifier.fillMaxWidth().padding(top = 16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingLine("APP 版本", appVersion)
            SettingLine("引擎版本", engineStatus.versionName)
            SettingLine("补丁日期", if (engineStatus.hotPatched) engineStatus.patchDate else patchDate)
            SettingLine("引擎来源", engineStatus.sourceLabel)
            SettingLine("补丁修订", engineStatus.patchRevision.toString())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onImportEnginePatch) { Text("导入引擎补丁") }
                if (engineStatus.hotPatched) {
                    TextButton(onClick = onRollbackEnginePatch) { Text("还原内置版本") }
                }
            }
            Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            SettingLine("主题", "深色 Material 3")
            SettingLine("项目存储", "应用私有目录 · $projectCount 个项目")
            SettingLine("Android", "最低版本 12 · 横屏")
            SettingLine("游戏图形", "Vulkan")
            SettingLine("项目文件", "可从项目菜单导入与导出")
        }
    }
}

@Composable
private fun SettingLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(150.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun ModeSelectionScreen(
    selectedMode: ProjectMode?,
    onSelect: (ProjectMode) -> Unit,
    onContinue: () -> Unit,
    onCancel: () -> Unit,
) {
    WizardScaffold(title = "选择项目模式", step = 1, onBack = onCancel, onContinue = onContinue, continueEnabled = selectedMode != null) {
        Row(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            ModeCard(ProjectMode.ANDROID_ONLY, selectedMode == ProjectMode.ANDROID_ONLY, onSelect, Modifier.weight(1f))
            ModeCard(ProjectMode.ANDROID_WINDOWS, selectedMode == ProjectMode.ANDROID_WINDOWS, onSelect, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ModeCard(mode: ProjectMode, selected: Boolean, onSelect: (ProjectMode) -> Unit, modifier: Modifier = Modifier) {
    val stroke = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    Card(
        modifier = modifier.fillMaxHeight().clickable { onSelect(mode) },
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.09f) else MaterialTheme.colorScheme.surface),
        border = BorderStroke(if (selected) 2.dp else 1.dp, stroke),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(Modifier.fillMaxSize().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Icon(if (mode == ProjectMode.ANDROID_ONLY) Icons.Filled.Android else Icons.Filled.DesktopWindows, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(10.dp))
                Text(mode.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(5.dp))
                Text(
                    if (mode == ProjectMode.ANDROID_ONLY) "仅在 Android 设备上创建、编辑和运行。项目保存在应用目录，也可导入或导出项目包。" else "选择共享场景格式目标。当前 Android 本地编辑可用；Windows 项目导入与完整互通仍在接入中。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Text(if (mode == ProjectMode.ANDROID_ONLY) "目标：Android 12+ · Vulkan" else "共享目标：Android / Windows · 场景 v2", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelMedium)
            }
            if (selected) Icon(Icons.Outlined.Check, "已选择", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun TemplateSelectionScreen(
    selectedTemplate: ProjectTemplate,
    mode: ProjectMode,
    onSelect: (ProjectTemplate) -> Unit,
    onContinue: () -> Unit,
    onBack: () -> Unit,
) {
    data class Category(val title: String, val description: String, val templates: List<ProjectTemplate>)
    val categories = listOf(
        Category("空白", "空场景，从零搭建 3D 项目。", listOf(ProjectTemplate.BLANK)),
        Category("移动端 3D", "横屏与触控为目标；可选触控起始场景或物理交互样例。", listOf(ProjectTemplate.TOUCH, ProjectTemplate.PHYSICS)),
        Category("动画", "角色占位场景与动画工作区。", listOf(ProjectTemplate.CHARACTER)),
    )
    val selectedCategory = categories.first { selectedTemplate in it.templates }
    WizardScaffold(title = "选择模板", step = 2, onBack = onBack, onContinue = onContinue, continueEnabled = true) {
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(0.9f).fillMaxHeight()) {
                Text("模板", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(7.dp))
                categories.forEach { category ->
                    val selected = category == selectedCategory
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 4.dp).background(
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surface,
                            RoundedCornerShape(8.dp),
                        ).clickable {
                            if (!selected) onSelect(category.templates.first())
                        }.padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TemplateThumbnail(category.templates.first(), Modifier.size(width = 64.dp, height = 40.dp))
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(category.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (category.templates.size == 1) "${category.templates.first().title} · 3D" else "${category.templates.size} 个起始模板 · 3D", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Divider(Modifier.fillMaxHeight().width(1.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            Column(Modifier.weight(1.1f).fillMaxHeight()) {
                TemplateThumbnail(selectedTemplate, Modifier.fillMaxWidth().weight(1f))
                Spacer(Modifier.height(8.dp))
                Text(selectedCategory.title, style = MaterialTheme.typography.titleLarge)
                Text(selectedCategory.description, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (selectedCategory.templates.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        selectedCategory.templates.forEach { option ->
                            if (option == selectedTemplate) {
                                Button(onClick = { onSelect(option) }) { Text(option.title) }
                            } else {
                                OutlinedButton(onClick = { onSelect(option) }) { Text(option.title) }
                            }
                        }
                    }
                } else {
                    Text(selectedTemplate.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                Text("目标：${mode.title} · Android 12+ · Vulkan · 横屏", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelMedium)
                Text(
                    if (selectedTemplate == ProjectTemplate.BLANK) "包含内容：空场景与默认材质。" else "包含内容：可编辑 3D 场景、基础材质与内置几何资源。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
fun ProjectConfigurationScreen(
    mode: ProjectMode,
    template: ProjectTemplate,
    privateLocation: String,
    onBack: () -> Unit,
    onCreate: (String, String, GameAspectMode, Boolean, ProjectScriptRuntime) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("My 3D Project") }
    var packageId by rememberSaveable { mutableStateOf("com.studio.my3dproject") }
    var aspectMode by rememberSaveable { mutableStateOf(GameAspectMode.DEVICE_FILL) }
    var customRenderPipeline by rememberSaveable { mutableStateOf(false) }
    var scriptRuntime by rememberSaveable { mutableStateOf(ProjectScriptRuntime.NONE) }
    val scrollState = rememberScrollState()
    val packageValid = packageId.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))
    WizardScaffold(
        title = "项目设置",
        step = 3,
        onBack = onBack,
        onContinue = { onCreate(name, packageId, aspectMode, customRenderPipeline, scriptRuntime) },
        continueEnabled = name.isNotBlank() && packageValid,
        continueLabel = "创建项目",
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.weight(1.1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize().padding(end = 12.dp).verticalScroll(scrollState), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("项目配置", style = MaterialTheme.typography.titleLarge)
                    Text("项目名称", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
                    Text("Android 包名", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = packageId,
                        onValueChange = { packageId = it.trim() },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = packageId.isNotEmpty() && !packageValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        supportingText = { if (packageId.isNotEmpty() && !packageValid) Text("使用至少两段点分隔的包名，例如 com.studio.game") },
                    )
                    Text("保存位置", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.FolderOpen, null, tint = MaterialTheme.colorScheme.primary)
                            Text(privateLocation, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text("项目保存在应用目录；创建后可导出到设备文件夹。", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Text("游戏画面比例", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GameAspectMode.entries.forEach { option ->
                            if (option == aspectMode) {
                                Button(onClick = { aspectMode = option }) { Text(option.label) }
                            } else {
                                OutlinedButton(onClick = { aspectMode = option }) { Text(option.label) }
                            }
                        }
                    }
                    Text(if (aspectMode == GameAspectMode.DEVICE_FILL) "默认使用设备可用区域比例。" else "保持 16:9，超出部分以黑边填充。", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    Text("渲染管线", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (customRenderPipeline) "自定义 C++ 可编程管线" else "引擎内置渲染管线", style = MaterialTheme.typography.bodyMedium)
                                Text(if (customRenderPipeline) "项目选择自定义管线配置。" else "项目选择引擎内置管线配置。", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            }
                            Switch(checked = customRenderPipeline, onCheckedChange = { customRenderPipeline = it })
                        }
                    }
                    Text("选择会保存到项目；C++/Vulkan 内置渲染器和自定义 shader 编译/装载尚在开发。", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    Text("脚本运行时", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProjectScriptRuntime.entries.forEach { option ->
                            if (option == scriptRuntime) {
                                Button(
                                    onClick = { scriptRuntime = option },
                                    modifier = Modifier.semantics { contentDescription = "脚本运行时：${option.label}" },
                                ) { Text(option.label) }
                            } else {
                                OutlinedButton(
                                    onClick = { scriptRuntime = option },
                                    modifier = Modifier.semantics { contentDescription = "选择脚本运行时：${option.label}" },
                                ) { Text(option.label) }
                            }
                        }
                    }
                    Text(
                        if (scriptRuntime == ProjectScriptRuntime.NONE) {
                            "当前项目只使用原生运行时，不加载托管脚本宿主。"
                        } else {
                            "托管适配器为预留配置；当前版本未安装 CLR/Mono 宿主，不会执行 C# 脚本。"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                VerticalScrollIndicator(scrollState, Modifier.align(Alignment.CenterEnd).width(12.dp).fillMaxHeight())
            }
            Divider(Modifier.fillMaxHeight().width(1.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            Column(Modifier.weight(0.9f).fillMaxHeight()) {
                Text("项目预览", style = MaterialTheme.typography.titleMedium)
                TemplateThumbnail(template, Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp))
                Text("${name.ifBlank { "My 3D Project" }}/", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                Text("  Assets/  ·  Scenes/Main.scene  ·  ProjectSettings/", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Text(
                    "${mode.title} · ${template.title} · ${aspectMode.label} · ${if (customRenderPipeline) "自定义管线" else "内置管线"} · ${scriptRuntime.label}",
                    color = MaterialTheme.colorScheme.tertiary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun VerticalScrollIndicator(scrollState: androidx.compose.foundation.ScrollState, modifier: Modifier = Modifier) {
    val trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val thumbColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
    Box(
        modifier.pointerInput(scrollState) {
            detectDragGestures { _, dragAmount ->
                val maxScroll = scrollState.maxValue
                val viewport = scrollState.viewportSize
                if (maxScroll > 0 && viewport > 0) {
                    val trackHeight = size.height.toFloat()
                    val thumbHeight = (trackHeight * viewport.toFloat() / (viewport + maxScroll))
                        .coerceAtLeast(36.dp.toPx())
                        .coerceAtMost(trackHeight)
                    val travel = trackHeight - thumbHeight
                    if (travel > 0f) scrollState.dispatchRawDelta(dragAmount.y / travel * maxScroll)
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.width(4.dp).fillMaxHeight()) {
            val viewport = scrollState.viewportSize
            val maxScroll = scrollState.maxValue
            val thumbHeight = if (viewport > 0) {
                (size.height * viewport.toFloat() / (viewport + maxScroll)).coerceAtLeast(36.dp.toPx()).coerceAtMost(size.height)
            } else size.height
            drawRoundRect(trackColor, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width / 2f))
            val travel = size.height - thumbHeight
            val offset = if (maxScroll > 0 && travel > 0f) travel * scrollState.value / maxScroll.toFloat() else 0f
            drawRoundRect(
                thumbColor,
                topLeft = Offset(0f, offset),
                size = androidx.compose.ui.geometry.Size(size.width, thumbHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width / 2f),
            )
        }
    }
}

@Composable
private fun WizardScaffold(
    title: String,
    step: Int,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    continueEnabled: Boolean,
    continueLabel: String = "继续",
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(60.dp).background(MaterialTheme.colorScheme.surface).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onBack) { Text("返回") }
                Text(title, Modifier.weight(1f).padding(start = 14.dp), style = MaterialTheme.typography.titleLarge)
                WizardStep("模式", 1, step)
                Spacer(Modifier.width(7.dp))
                WizardStep("模板", 2, step)
                Spacer(Modifier.width(7.dp))
                WizardStep("配置", 3, step)
            }
            Column(Modifier.weight(1f).fillMaxWidth(), content = content)
            Row(Modifier.fillMaxWidth().height(48.dp).background(MaterialTheme.colorScheme.surface).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                Button(onClick = onContinue, enabled = continueEnabled) { Text(continueLabel) }
            }
        }
    }
}

@Composable
private fun WizardStep(label: String, number: Int, current: Int) {
    val active = current == number
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        Surface(color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, shape = CircleShape, modifier = Modifier.size(23.dp)) {
            Box(contentAlignment = Alignment.Center) { Text(number.toString(), color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
        }
        Text(label, Modifier.padding(start = 4.dp), color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun WorkspaceHeading(title: String, subtitle: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun RenameProjectDialog(
    project: ProjectRecord,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
) {
    var name by rememberSaveable(project.id) { mutableStateOf(project.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名项目") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("项目名称") },
            )
        },
        confirmButton = { TextButton(onClick = { onRename(name) }, enabled = name.isNotBlank()) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun TemplateThumbnail(template: ProjectTemplate, modifier: Modifier = Modifier) {
    val gradientTop = when (template) {
        ProjectTemplate.BLANK -> Color(0xFF38434A)
        ProjectTemplate.TOUCH -> Color(0xFF526B78)
        ProjectTemplate.PHYSICS -> Color(0xFF526A70)
        ProjectTemplate.CHARACTER -> Color(0xFF645D72)
    }
    val gradientBottom = Color(0xFF171E22)
    Canvas(modifier.clipToBounds().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))) {
        drawRect(brush = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(gradientTop, gradientBottom)))
        val horizon = size.height * 0.57f
        val centerX = size.width * 0.52f
        val lineColor = Color(0x557E949B)
        for (i in -7..7) {
            val bottomX = centerX + i * size.width * 0.12f
            drawLine(lineColor, Offset(centerX, horizon), Offset(bottomX, size.height), strokeWidth = 1.dp.toPx())
        }
        for (i in 1..7) {
            val t = i / 7f
            val y = horizon + (size.height - horizon) * t * t
            drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }
        val unit = minOf(size.width, size.height) * 0.20f
        val cx = size.width * 0.52f
        val cy = size.height * 0.43f
        when (template) {
            ProjectTemplate.BLANK -> {
                drawLine(Color(0x8897A8AD), Offset(cx - unit, cy + unit), Offset(cx + unit * 1.4f, cy + unit), strokeWidth = 1.5.dp.toPx())
                drawLine(Color(0x8897A8AD), Offset(cx, cy - unit), Offset(cx, cy + unit * 1.5f), strokeWidth = 1.5.dp.toPx())
            }
            ProjectTemplate.PHYSICS -> {
                drawCube(cx - unit * 0.75f, cy + unit * 0.3f, unit * 0.8f)
                drawCube(cx + unit * 0.55f, cy - unit * 0.65f, unit * 0.72f)
                drawCircle(Color(0xFFE4B878), unit * 0.37f, Offset(cx + unit * 1.4f, cy + unit * 0.5f))
            }
            ProjectTemplate.CHARACTER -> {
                drawCircle(Color(0xFFD5DCE0), unit * 0.38f, Offset(cx, cy - unit * 0.65f))
                drawRoundRect(Color(0xFF79D8C5), Offset(cx - unit * 0.42f, cy - unit * 0.18f), androidx.compose.ui.geometry.Size(unit * 0.84f, unit * 1.1f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(unit * 0.24f))
                drawLine(Color(0xFFD5DCE0), Offset(cx - unit * 0.16f, cy + unit * 0.8f), Offset(cx - unit * 0.35f, cy + unit * 1.4f), strokeWidth = unit * 0.15f)
                drawLine(Color(0xFFD5DCE0), Offset(cx + unit * 0.16f, cy + unit * 0.8f), Offset(cx + unit * 0.35f, cy + unit * 1.4f), strokeWidth = unit * 0.15f)
            }
            ProjectTemplate.TOUCH -> drawCube(cx - unit * 0.55f, cy - unit * 0.65f, unit * 1.2f)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCube(left: Float, top: Float, unit: Float) {
    val pTop = Path().apply {
        moveTo(left, top + unit * 0.3f)
        lineTo(left + unit * 0.5f, top)
        lineTo(left + unit, top + unit * 0.3f)
        lineTo(left + unit * 0.5f, top + unit * 0.6f)
        close()
    }
    val pLeft = Path().apply {
        moveTo(left, top + unit * 0.3f)
        lineTo(left + unit * 0.5f, top + unit * 0.6f)
        lineTo(left + unit * 0.5f, top + unit * 1.45f)
        lineTo(left, top + unit * 1.15f)
        close()
    }
    val pRight = Path().apply {
        moveTo(left + unit * 0.5f, top + unit * 0.6f)
        lineTo(left + unit, top + unit * 0.3f)
        lineTo(left + unit, top + unit * 1.15f)
        lineTo(left + unit * 0.5f, top + unit * 1.45f)
        close()
    }
    drawPath(pTop, Color(0xFFE0E6E9))
    drawPath(pLeft, Color(0xFF89979F))
    drawPath(pRight, Color(0xFF62717A))
}
