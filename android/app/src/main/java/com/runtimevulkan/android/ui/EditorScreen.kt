package com.runtimevulkan.android.ui

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Redo
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runtimevulkan.android.model.AxisMode
import com.runtimevulkan.android.model.EditorLayout
import com.runtimevulkan.android.model.EditorPanel
import com.runtimevulkan.android.EngineServiceClient
import com.runtimevulkan.android.NativeRendererRecoveryRelay
import com.runtimevulkan.android.NativeSurfaceWorkers
import com.runtimevulkan.android.model.NativeCameraPose
import com.runtimevulkan.android.model.NativeSceneSnapshot
import com.runtimevulkan.android.model.ProjectRecord
import com.runtimevulkan.android.model.SceneDocument
import com.runtimevulkan.android.model.SceneAnimation
import com.runtimevulkan.android.model.SceneAudioEmitter
import com.runtimevulkan.android.model.SceneObject
import com.runtimevulkan.android.model.SceneVectorKey
import com.runtimevulkan.android.model.TransformTool
import com.runtimevulkan.android.data.SceneHistory
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

@Composable
fun EditorScreen(
    project: ProjectRecord,
    scene: SceneDocument,
    history: SceneHistory,
    dirty: Boolean,
    layout: EditorLayout,
    onLayoutChange: (EditorLayout) -> Unit,
    onSceneChange: (SceneDocument) -> Unit,
    onSave: () -> Unit,
    onRun: () -> Unit,
    onBack: () -> Unit,
) {
    val view = LocalView.current
    val engineClient = remember(project.id) { EngineServiceClient(view.context) }
    val rendererRecovery = remember(project.id) { NativeRendererRecoveryRelay() }
    DisposableEffect(engineClient) {
        onDispose {
            runCatching { NativeSurfaceWorkers.runtime.execute { engineClient.close() } }
        }
    }
    var selectedId by rememberSaveable(project.id) { mutableStateOf(defaultViewportSelection(scene.objects)) }
    var panel by rememberSaveable { mutableStateOf(EditorPanel.CONTENT) }
    var tool by rememberSaveable { mutableStateOf(TransformTool.MOVE) }
    var axisMode by rememberSaveable { mutableStateOf(AxisMode.WORLD) }
    var sheetLevel by rememberSaveable { mutableStateOf(1) }
    var deleteTarget by remember { mutableStateOf<SceneObject?>(null) }
    val selected = scene.objects.firstOrNull { it.id == selectedId }

    fun applyScene(next: SceneDocument) {
        if (next == scene) return
        history.record(scene, next)
        onSceneChange(next)
    }

    LaunchedEffect(scene.objects.map { it.id }) {
        if (scene.objects.none { it.id == selectedId }) selectedId = defaultViewportSelection(scene.objects)
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
      val availableDockHeightDp = editorMaxBottomDockHeightDp(maxHeight.value)
      val dockWidth = editorSidebarWidthDp(maxWidth.value).dp
      val wideTripleLayout = maxWidth >= 1200.dp
      CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
      Column(Modifier.fillMaxSize()) {
        EditorToolbar(
            project = project,
            dirty = dirty,
            canUndo = history.canUndo,
            canRedo = history.canRedo,
            tool = tool,
            axisMode = gizmoAxisModeFor(tool, axisMode),
            axisModeEnabled = tool != TransformTool.SCALE,
            onBack = onBack,
            onTool = { tool = it },
            onAxisToggle = {
                if (tool != TransformTool.SCALE) {
                    axisMode = if (axisMode == AxisMode.WORLD) AxisMode.LOCAL else AxisMode.WORLD
                }
            },
            onUndo = {
                history.undo(scene)?.let(onSceneChange)
            },
            onRedo = {
                history.redo(scene)?.let(onSceneChange)
            },
            onSave = onSave,
            onRun = onRun,
        )

        Row(Modifier.weight(1f).fillMaxWidth()) {
            LayoutSelector(layout, onLayoutChange)
            if (layout == EditorLayout.C && wideTripleLayout) {
                HierarchyPanel(scene, selectedId, onSelect = { selectedId = it }, onAdd = {
                    val obj = SceneObject(name = "Cube ${scene.objects.size + 1}", x = scene.objects.size.toFloat() * 1.2f)
                    applyScene(SceneDocument(scene.objects + obj)); selectedId = obj.id
                }, onDelete = { deleteTarget = it }, modifier = Modifier.width(170.dp).fillMaxHeight())
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                EditorViewport3D(
                    engineClient = engineClient,
                    rendererRecovery = rendererRecovery,
                    scene = scene,
                    selectedId = selectedId,
                    axisMode = axisMode,
                    tool = tool,
                    onSelect = { selectedId = it },
                    onTransformStart = { history.beginTransaction(scene) },
                    onTransformEnd = { history.commitTransaction(scene) },
                    onTransform = { id, axis, amount ->
                        val next = scene.objects.map { obj ->
                            if (obj.id != id) obj else applyAxisTransform(obj, axis, amount, tool, axisMode)
                        }
                        applyScene(SceneDocument(next))
                    },
                )
                Column(Modifier.align(Alignment.TopStart).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(onClick = { panel = EditorPanel.HIERARCHY }, label = { Text("Scene  ·  ${scene.objects.size} objects") }, leadingIcon = { Icon(Icons.Outlined.GridView, null, Modifier.size(16.dp)) })
                }
                Row(Modifier.align(Alignment.BottomStart).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(
                        onClick = { axisMode = AxisMode.WORLD },
                        enabled = tool != TransformTool.SCALE,
                        label = { Text(if (tool == TransformTool.SCALE) "局部缩放" else axisMode.label) },
                    )
                    AssistChip(onClick = { panel = EditorPanel.CONSOLE }, label = { Text(if (dirty) "未保存" else "已保存") })
                }
            }

            when (layout) {
                EditorLayout.A -> if (dockWidth > 0.dp) Column(Modifier.width(dockWidth).fillMaxHeight()) {
                    HierarchyPanel(scene, selectedId, onSelect = { selectedId = it }, onAdd = {
                        val obj = SceneObject(name = "Cube ${scene.objects.size + 1}", x = scene.objects.size.toFloat() * 1.2f)
                        applyScene(SceneDocument(scene.objects + obj)); selectedId = obj.id
                    }, onDelete = { deleteTarget = it }, modifier = Modifier.weight(0.43f).fillMaxWidth())
                    Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    DetailsPanel(
                        item = selected,
                        onChange = { changed -> applyScene(SceneDocument(scene.objects.map { if (it.id == changed.id) changed else it })) },
                        onDuplicate = {
                            selected?.let { item ->
                                val copy = item.copy(id = java.util.UUID.randomUUID().toString(), name = "${item.name} Copy", x = item.x + 0.7f)
                                applyScene(SceneDocument(scene.objects + copy)); selectedId = copy.id
                            }
                        },
                        onDelete = { selected?.let { deleteTarget = it } },
                        modifier = Modifier.weight(0.57f).fillMaxWidth(),
                    )
                }
                EditorLayout.B -> if (dockWidth > 0.dp) RightTabbedDock(
                    scene = scene, selectedId = selectedId, selected = selected, activePanel = panel,
                    onPanel = { panel = it }, onSelect = { selectedId = it }, onChange = { changed -> applyScene(SceneDocument(scene.objects.map { if (it.id == changed.id) changed else it })) },
                    onAdd = { val obj = SceneObject(name = "Cube ${scene.objects.size + 1}"); applyScene(SceneDocument(scene.objects + obj)); selectedId = obj.id },
                    onDuplicate = { selected?.let { item -> val copy = item.copy(id = java.util.UUID.randomUUID().toString(), name = "${item.name} Copy"); applyScene(SceneDocument(scene.objects + copy)); selectedId = copy.id } },
                    onDelete = { deleteTarget = it },
                    modifier = Modifier.width(dockWidth).fillMaxHeight(),
                )
            EditorLayout.C -> if (dockWidth > 0.dp) DetailsPanel(
                    item = selected,
                    onChange = { changed -> applyScene(SceneDocument(scene.objects.map { if (it.id == changed.id) changed else it })) },
                    onDuplicate = { selected?.let { item -> val copy = item.copy(id = java.util.UUID.randomUUID().toString(), name = "${item.name} Copy"); applyScene(SceneDocument(scene.objects + copy)); selectedId = copy.id } },
                    onDelete = { selected?.let { deleteTarget = it } },
                    modifier = Modifier.width(220.dp).fillMaxHeight(),
                )
            }
        }

        EditorBottomDock(
            selectedPanel = panel,
            sheetLevel = sheetLevel,
            onPanel = { panel = it },
            onLevel = { sheetLevel = it },
            scene = scene,
            onAddPrimitive = { primitive ->
                val item = SceneObject(name = when (primitive) { 1 -> "Sphere"; 2 -> "Plane"; else -> "Cube" }, primitive = primitive, x = scene.objects.size.toFloat())
                applyScene(SceneDocument(scene.objects + item)); selectedId = item.id
            },
            availableHeightDp = availableDockHeightDp,
        )
      }
      }
    }

    deleteTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除对象？") },
            text = { Text("将从当前场景移除“${item.name}”。") },
            confirmButton = { TextButton(onClick = { deleteTarget = null; applyScene(SceneDocument(scene.objects.filterNot { it.id == item.id })) }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
        )
    }
}

@Composable
internal fun EditorToolbar(
    project: ProjectRecord,
    dirty: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    tool: TransformTool,
    axisMode: AxisMode,
    axisModeEnabled: Boolean,
    onBack: () -> Unit,
    onTool: (TransformTool) -> Unit,
    onAxisToggle: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    onRun: () -> Unit,
) {
    var historyMenuExpanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(EDITOR_TOOLBAR_HEIGHT_DP.dp).background(MaterialTheme.colorScheme.surface).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        EditorToolbarButton("返回项目库", onBack) { Icon(Icons.Outlined.ArrowBack, null, Modifier.size(18.dp)) }
        Column(Modifier.width(128.dp).padding(start = 5.dp)) {
            Text(project.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Main Scene", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.weight(1f))
        Box {
            EditorToolbarButton("编辑历史", onClick = { historyMenuExpanded = true }) {
                Icon(Icons.Outlined.MoreVert, null, Modifier.size(18.dp))
            }
            DropdownMenu(expanded = historyMenuExpanded, onDismissRequest = { historyMenuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text("撤销") },
                    leadingIcon = { Icon(Icons.Outlined.Undo, null) },
                    enabled = canUndo,
                    onClick = { historyMenuExpanded = false; onUndo() },
                )
                DropdownMenuItem(
                    text = { Text("重做") },
                    leadingIcon = { Icon(Icons.Outlined.Redo, null) },
                    enabled = canRedo,
                    onClick = { historyMenuExpanded = false; onRedo() },
                )
            }
        }
        Divider(Modifier.fillMaxHeight(0.55f).width(1.dp).padding(horizontal = 2.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        TransformTool.entries.forEach { item ->
            val icon = when (item) {
                TransformTool.MOVE -> Icons.Outlined.OpenWith
                TransformTool.ROTATE -> Icons.Outlined.RotateRight
                TransformTool.SCALE -> Icons.Outlined.ZoomOutMap
            }
            EditorToolbarButton(item.label, onClick = { onTool(item) }, selected = tool == item) {
                Icon(icon, null, Modifier.size(18.dp), tint = if (tool == item) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        EditorToolbarButton(axisMode.label, onAxisToggle, enabled = axisModeEnabled, selected = axisMode == AxisMode.LOCAL) {
            Text(if (axisMode == AxisMode.WORLD) "世" else "局", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(5.dp))
        Text(if (dirty) "●" else "✓", color = if (dirty) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        EditorToolbarButton("保存场景", onSave) { Icon(Icons.Outlined.Save, null, Modifier.size(17.dp)) }
        EditorToolbarButton("运行游戏", onRun, accent = true, round = true) { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(19.dp)) }
    }
}

@Composable
private fun EditorToolbarButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    selected: Boolean = false,
    accent: Boolean = false,
    round: Boolean = false,
    content: @Composable () -> Unit,
) {
    val shape = if (round) CircleShape else RoundedCornerShape(7.dp)
    val background = when {
        accent -> MaterialTheme.colorScheme.primary
        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
        else -> Color.Transparent
    }
    val tint = if (accent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        color = background,
        contentColor = tint,
        shape = shape,
        modifier = Modifier.padding(horizontal = 1.dp).size(32.dp)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label; role = Role.Button },
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
internal fun LayoutSelector(layout: EditorLayout, onChange: (EditorLayout) -> Unit) {
    Column(
        Modifier.width(42.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surface).padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("布局", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        EditorLayout.entries.forEach { item ->
            Surface(
                color = if (layout == item) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.size(30.dp).clickable { onChange(item) },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(item.name, color = if (layout == item) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun HierarchyPanel(
    scene: SceneDocument,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
    onDelete: (SceneObject) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.background(MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().height(37.dp).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("World Outliner", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            IconButton(onClick = onAdd, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.Add, "添加对象", Modifier.size(18.dp)) }
        }
        Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        Text("▾  Main Scene", Modifier.padding(start = 10.dp, top = 8.dp, bottom = 3.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        androidx.compose.foundation.lazy.LazyColumn {
            items(scene.objects, key = { it.id }) { item ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 1.dp).clip(RoundedCornerShape(5.dp))
                        .background(if (item.id == selectedId) MaterialTheme.colorScheme.primary.copy(alpha = 0.17f) else Color.Transparent)
                        .clickable { onSelect(item.id) }.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.ViewInAr, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                    Text(item.name, Modifier.weight(1f).padding(start = 7.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    if (item.id == selectedId) {
                        IconButton(onClick = { onDelete(item) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Outlined.Delete, "删除 ${item.name}", Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RightTabbedDock(
    scene: SceneDocument,
    selectedId: String?,
    selected: SceneObject?,
    activePanel: EditorPanel,
    onPanel: (EditorPanel) -> Unit,
    onSelect: (String) -> Unit,
    onChange: (SceneObject) -> Unit,
    onAdd: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: (SceneObject) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.background(MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().height(36.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            listOf(EditorPanel.HIERARCHY, EditorPanel.DETAILS).forEach { item ->
                Text(item.label, Modifier.weight(1f).clickable { onPanel(item) }.padding(vertical = 10.dp), color = if (item == activePanel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
        }
        Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        if (activePanel == EditorPanel.HIERARCHY) HierarchyPanel(scene, selectedId, onSelect, onAdd, onDelete, Modifier.fillMaxSize())
        else DetailsPanel(selected, onChange, onDuplicate, { selected?.let(onDelete) }, Modifier.fillMaxSize())
    }
}

@Composable
internal fun DetailsPanel(
    item: SceneObject?,
    onChange: (SceneObject) -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var addComponentMenu by remember(item?.id) { mutableStateOf(false) }
    Column(modifier.background(MaterialTheme.colorScheme.surface).padding(horizontal = 10.dp, vertical = 7.dp)) {
        Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Details", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (item != null) {
                Box {
                    IconButton(onClick = { addComponentMenu = true }, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.Add, "添加组件", Modifier.size(17.dp)) }
                    DropdownMenu(expanded = addComponentMenu, onDismissRequest = { addComponentMenu = false }) {
                        if (item.primitive == null) DropdownMenuItem(text = { Text("Mesh Renderer") }, onClick = { addComponentMenu = false; onChange(item.copy(primitive = 0)) })
                        if (!item.hasCamera) DropdownMenuItem(text = { Text("Camera") }, onClick = { addComponentMenu = false; onChange(item.copy(hasCamera = true, primitive = null)) })
                        if (item.boxCollider == null) DropdownMenuItem(text = { Text("Box Collider") }, onClick = { addComponentMenu = false; onChange(item.copy(boxCollider = Triple(1f, 1f, 1f))) })
                        if (item.rigidbodyMass == null) DropdownMenuItem(text = { Text("Rigidbody") }, onClick = { addComponentMenu = false; onChange(item.copy(rigidbodyMass = 1f)) })
                        if (item.sphereColliderRadius == null) DropdownMenuItem(text = { Text("Sphere Collider") }, onClick = { addComponentMenu = false; onChange(item.copy(sphereColliderRadius = 0.5f)) })
                        if (item.animator == null) DropdownMenuItem(text = { Text("Animator") }, onClick = { addComponentMenu = false; onChange(item.copy(animator = SceneAnimation())) })
                        if (item.audioEmitter == null) DropdownMenuItem(text = { Text("Audio Emitter") }, onClick = { addComponentMenu = false; onChange(item.copy(audioEmitter = SceneAudioEmitter())) })
                    }
                }
                IconButton(onClick = onDuplicate, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.ContentCopy, "复制", Modifier.size(16.dp)) }
                IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.Delete, "删除", Modifier.size(16.dp)) }
            }
        }
        Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        if (item == null) {
            Text("选择一个对象以查看属性。", Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().padding(top = 7.dp).testTag("details-inspector"), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            item {
                OutlinedTextField(item.name, onValueChange = { onChange(item.copy(name = it)) }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("对象名称") }, textStyle = MaterialTheme.typography.bodySmall)
            }
            if (item.hasTransform) {
                item { Text("Transform", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium) }
                item { VectorProperty("位置", item.x, item.y, item.z) { x, y, z -> onChange(item.copy(x = x, y = y, z = z)) } }
                item { VectorProperty("旋转", item.rotationX, item.rotationY, item.rotationZ) { x, y, z -> onChange(item.copy(rotationX = x, rotationY = y, rotationZ = z)) } }
                item { VectorProperty("缩放", item.scaleX, item.scaleY, item.scaleZ) { x, y, z -> onChange(item.copy(scaleX = x, scaleY = y, scaleZ = z)) } }
            }
            if (item.primitive != null) item {
                ComponentHeader("Mesh Renderer") { onChange(item.copy(primitive = null)) }
                PrimitiveProperty(item.primitive, onChange = { onChange(item.copy(primitive = it)) })
                BooleanProperty("Visible", item.visible) { onChange(item.copy(visible = it)) }
            }
            if (item.hasCamera) {
                item { ComponentHeader("Camera") { onChange(item.copy(hasCamera = false)) } }
                item { NumericField("FOV (rad)", item.cameraFov, Modifier.fillMaxWidth()) { onChange(item.copy(cameraFov = it)) } }
                item { NumericField("Aspect", item.cameraAspect, Modifier.fillMaxWidth()) { onChange(item.copy(cameraAspect = it)) } }
                item { Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    NumericField("Near", item.cameraNear, Modifier.weight(1f)) { onChange(item.copy(cameraNear = it)) }
                    NumericField("Far", item.cameraFar, Modifier.weight(1f)) { onChange(item.copy(cameraFar = it)) }
                } }
            }
            item.boxCollider?.let { collider ->
                item { ComponentHeader("Box Collider") { onChange(item.copy(boxCollider = null)) } }
                item { VectorProperty("Size", collider.first, collider.second, collider.third) { x, y, z -> onChange(item.copy(boxCollider = Triple(x, y, z))) } }
                item { BooleanProperty("Enabled", item.boxColliderEnabled) { onChange(item.copy(boxColliderEnabled = it)) } }
                item { BooleanProperty("Is Trigger", item.boxColliderTrigger) { onChange(item.copy(boxColliderTrigger = it)) } }
            }
            item.sphereColliderRadius?.let { radius ->
                item { ComponentHeader("Sphere Collider") { onChange(item.copy(sphereColliderRadius = null)) } }
                item { NumericField("Radius", radius, Modifier.fillMaxWidth()) { onChange(item.copy(sphereColliderRadius = it)) } }
                item { BooleanProperty("Enabled", item.sphereColliderEnabled) { onChange(item.copy(sphereColliderEnabled = it)) } }
                item { BooleanProperty("Is Trigger", item.sphereColliderTrigger) { onChange(item.copy(sphereColliderTrigger = it)) } }
            }
            item.rigidbodyMass?.let { mass ->
                item { ComponentHeader("Rigidbody") { onChange(item.copy(rigidbodyMass = null)) } }
                item { NumericField("Mass", mass, Modifier.fillMaxWidth()) { onChange(item.copy(rigidbodyMass = it)) } }
                item { VectorProperty("Velocity", item.rigidbodyVelocityX, item.rigidbodyVelocityY, item.rigidbodyVelocityZ) { x, y, z -> onChange(item.copy(rigidbodyVelocityX = x, rigidbodyVelocityY = y, rigidbodyVelocityZ = z)) } }
                item { BooleanProperty("Is Static", item.rigidbodyStatic) { onChange(item.copy(rigidbodyStatic = it)) } }
            }
            item.animator?.let { animation ->
                item { ComponentHeader("Animator") { onChange(item.copy(animator = null)) } }
                item { Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    NumericField("Time", animation.timeSeconds, Modifier.weight(1f)) { onChange(item.copy(animator = animation.copy(timeSeconds = it))) }
                    NumericField("Duration", animation.durationSeconds, Modifier.weight(1f)) { onChange(item.copy(animator = animation.copy(durationSeconds = it))) }
                } }
                item { BooleanProperty("Playing", animation.playing) { onChange(item.copy(animator = animation.copy(playing = it))) } }
                item { BooleanProperty("Looping", animation.looping) { onChange(item.copy(animator = animation.copy(looping = it))) } }
                item { Text("Position keys · ${animation.position.size}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
                animation.position.forEachIndexed { index, key ->
                    item { AnimationKeyProperty("P$index", key) { updated ->
                        onChange(item.copy(animator = animation.copy(position = animation.position.replaceAt(index, updated))))
                    } }
                }
                item { Text("Rotation keys · ${animation.rotation.size}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
                animation.rotation.forEachIndexed { index, key ->
                    item { AnimationKeyProperty("R$index", key) { updated ->
                        onChange(item.copy(animator = animation.copy(rotation = animation.rotation.replaceAt(index, updated))))
                    } }
                }
                item { Text("Scale keys · ${animation.scale.size}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
                animation.scale.forEachIndexed { index, key ->
                    item { AnimationKeyProperty("S$index", key) { updated ->
                        onChange(item.copy(animator = animation.copy(scale = animation.scale.replaceAt(index, updated))))
                    } }
                }
            }
            item.audioEmitter?.let { audio ->
                item { ComponentHeader("Audio Emitter") { onChange(item.copy(audioEmitter = null)) } }
                item { NumericField("Gain", audio.gain, Modifier.fillMaxWidth()) { onChange(item.copy(audioEmitter = audio.copy(gain = it))) } }
                item { BooleanProperty("Play On Create", audio.playOnCreate) { onChange(item.copy(audioEmitter = audio.copy(playOnCreate = it))) } }
                item { Text("Audio clip references require persistent AssetIDs.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
            }
            item.extras.forEach { record ->
                val component = record.substringBefore(' ')
                item {
                    ComponentHeader("$component · preserved") { onChange(item.copy(extras = item.extras - record)) }
                    Text("This component is preserved in the scene file; detailed editing is not connected yet.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun ComponentHeader(label: String, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        TextButton(onClick = onRemove) { Text("移除", style = MaterialTheme.typography.labelSmall) }
    }
}

@Composable
private fun BooleanProperty(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.size(width = 40.dp, height = 28.dp))
    }
}

@Composable
private fun PrimitiveProperty(value: Int, onChange: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text("Primitive  ·  ${primitiveName(value)}") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf(0 to "Cube", 1 to "Sphere", 2 to "Plane", 3 to "Custom").forEach { (id, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { expanded = false; onChange(id) })
            }
        }
    }
}

@Composable
internal fun VectorProperty(label: String, x: Float, y: Float, z: Float, onChange: (Float, Float, Float) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (editorUsesStackedAxisFields(maxWidth.value)) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    AxisNumericField("X", x) { onChange(it, y, z) }
                    AxisNumericField("Y", y) { onChange(x, it, z) }
                    AxisNumericField("Z", z) { onChange(x, y, it) }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    NumericField("X", x, Modifier.weight(1f)) { onChange(it, y, z) }
                    NumericField("Y", y, Modifier.weight(1f)) { onChange(x, it, z) }
                    NumericField("Z", z, Modifier.weight(1f)) { onChange(x, y, it) }
                }
            }
        }
    }
}

@Composable
private fun AxisNumericField(axis: String, value: Float, onValue: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(axis, Modifier.width(22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        NumericField(axis, value, Modifier.weight(1f), onValue)
    }
}

@Composable
private fun NumericField(label: String, value: Float, modifier: Modifier, onValue: (Float) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            text = raw
            raw.toFloatOrNull()?.takeIf(Float::isFinite)?.let(onValue)
        },
        modifier = modifier.height(56.dp),
        singleLine = true,
        label = { Text(label, fontSize = 9.sp) },
        textStyle = MaterialTheme.typography.labelSmall,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun AnimationKeyProperty(label: String, key: SceneVectorKey, onChange: (SceneVectorKey) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        NumericField("t", key.timeSeconds, Modifier.weight(1.1f)) { onChange(key.copy(timeSeconds = it)) }
        NumericField("x", key.x, Modifier.weight(1f)) { onChange(key.copy(x = it)) }
        NumericField("y", key.y, Modifier.weight(1f)) { onChange(key.copy(y = it)) }
        NumericField("z", key.z, Modifier.weight(1f)) { onChange(key.copy(z = it)) }
    }
}

private fun List<SceneVectorKey>.replaceAt(index: Int, key: SceneVectorKey): List<SceneVectorKey> =
    toMutableList().also { if (index in indices) it[index] = key }

@Composable
internal fun EditorBottomDock(
    selectedPanel: EditorPanel,
    sheetLevel: Int,
    onPanel: (EditorPanel) -> Unit,
    onLevel: (Int) -> Unit,
    scene: SceneDocument,
    onAddPrimitive: (Int) -> Unit,
    availableHeightDp: Float,
) {
    val height = editorBottomDockHeightDp(sheetLevel, availableHeightDp).dp
    Column(Modifier.fillMaxWidth().height(height).background(MaterialTheme.colorScheme.surface)) {
        Row(
            Modifier.fillMaxWidth().height(27.dp).pointerInput(sheetLevel) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragEnd = { onLevel(editorBottomDockLevelAfterDrag(sheetLevel, total)); total = 0f },
                    onVerticalDrag = { change, amount -> total += amount; change.consume() },
                )
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Surface(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), shape = CircleShape, modifier = Modifier.width(48.dp).height(4.dp)) {}
            }
            EditorPanel.entries.forEach { item ->
                Text(item.label, Modifier.clickable { onPanel(item); if (sheetLevel == 0) onLevel(1) }.padding(horizontal = 8.dp, vertical = 5.dp), color = if (item == selectedPanel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
            val levelAction = when (sheetLevel) { 0 -> "展开"; 1 -> "半屏"; 2 -> "全屏"; else -> "还原" }
            val nextLevel = when (sheetLevel) { 0 -> 1; 1 -> 2; 2 -> 3; else -> 2 }
            Text(levelAction, Modifier.clickable { onLevel(nextLevel) }.padding(horizontal = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
        Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        when (selectedPanel) {
            EditorPanel.CONTENT -> Row(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResourceTile("Cube", 0) { onAddPrimitive(0) }
                ResourceTile("Sphere", 1) { onAddPrimitive(1) }
                ResourceTile("Plane", 2) { onAddPrimitive(2) }
                ResourceTile("Material preview", null, enabled = false) {}
                Text("${scene.objects.size} scene objects", Modifier.align(Alignment.CenterVertically).padding(start = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
            EditorPanel.CONSOLE -> Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 5.dp)) {
                Text("[Editor] Scene ready · ${scene.objects.size} objects", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                Text("[Asset] Internal primitives available", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
            EditorPanel.TIMELINE -> Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text("Timeline", style = MaterialTheme.typography.labelMedium)
                Divider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            }
            EditorPanel.HIERARCHY -> Text("Main Scene · ${scene.objects.size} objects", Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            EditorPanel.DETAILS -> Text("Select an object to inspect its properties.", Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ResourceTile(label: String, primitive: Int?, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.width(86.dp).fillMaxHeight().then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier).alpha(if (enabled) 1f else 0.7f),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(6.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (primitive == null) Surface(Modifier.size(25.dp), color = MaterialTheme.colorScheme.tertiary, shape = RoundedCornerShape(4.dp)) {}
            else Icon(Icons.Outlined.ViewInAr, null, tint = MaterialTheme.colorScheme.secondary)
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EditorViewport3D(
    engineClient: EngineServiceClient,
    rendererRecovery: NativeRendererRecoveryRelay,
    scene: SceneDocument,
    selectedId: String?,
    axisMode: com.runtimevulkan.android.model.AxisMode,
    tool: TransformTool,
    onSelect: (String) -> Unit,
    onTransformStart: () -> Unit,
    onTransformEnd: () -> Unit,
    onTransform: (String, Int, Float) -> Unit,
) {
    var yaw by rememberSaveable("viewport-yaw-perspective-v1") { mutableStateOf(-0.38f) }
    var pitch by rememberSaveable("viewport-pitch-perspective-v1") { mutableStateOf(0.72f) }
    var zoom by rememberSaveable("viewport-zoom-perspective-v1") { mutableStateOf(1.1f) }
    var targetX by rememberSaveable("viewport-target-x-v1") { mutableStateOf(0f) }
    var targetY by rememberSaveable("viewport-target-y-v1") { mutableStateOf(0f) }
    var targetZ by rememberSaveable("viewport-target-z-v1") { mutableStateOf(0f) }
    LaunchedEffect(scene, yaw, pitch, zoom, targetX, targetY, targetZ) {
        val camera = makeOrbitCamera(yaw, pitch, zoom, targetX, targetY, targetZ)
        val snapshot = NativeSceneSnapshot.from(scene, camera.toNativeCameraPose())
        runCatching {
            NativeSurfaceWorkers.runtime.execute {
                runCatching { engineClient.setScene(snapshot.objectData, snapshot.cameraData) }
                    .onFailure { Log.e("RuntimeVulkan", "Editor scene submission failed", it) }
            }
        }.onFailure { Log.e("RuntimeVulkan", "Editor scene submission could not be queued", it) }
    }
    Box(Modifier.fillMaxSize()) {
        NativeVulkanSurface(engineClient, Modifier.fillMaxSize(), rendererRecovery)
        Canvas(
            Modifier.fillMaxSize()
            .viewportObjectTapInput(
                scene = scene,
                cameraState = ViewportCameraState(yaw, pitch, zoom, targetX, targetY, targetZ),
                onSelect = onSelect,
            )
            .viewportGestureInput(
                scene = scene,
                selectedId = selectedId,
                axisMode = axisMode,
                tool = tool,
                cameraState = ViewportCameraState(yaw, pitch, zoom, targetX, targetY, targetZ),
                onCameraStateChange = { camera ->
                    yaw = camera.yaw
                    pitch = camera.pitch
                    zoom = camera.zoom
                    targetX = camera.targetX
                    targetY = camera.targetY
                    targetZ = camera.targetZ
                },
                onTransformStart = onTransformStart,
                onTransformEnd = onTransformEnd,
                onTransform = onTransform,
            ),
        ) {
            val camera = makeOrbitCamera(yaw, pitch, zoom, targetX, targetY, targetZ)
            clipRect(0f, 0f, size.width, size.height) {
                drawWorldAxisLabels(camera, size.width.toFloat(), size.height.toFloat())
                scene.objects.firstOrNull { it.id == selectedId }?.let { selected ->
                    val origin = objectCenter(selected)
                    val axes = gizmoAxes(gizmoAxisModeFor(tool, axisMode), selected)
                    val colors = listOf(Color(0xFFF17F78), Color(0xFF79D8C5), Color(0xFF9BBCE8))
                    val start = projectWorld(origin, size.width.toFloat(), size.height.toFloat(), camera)
                    if (start != null) {
                        if (tool == TransformTool.ROTATE) {
                            axes.forEachIndexed { index, axis ->
                                drawRotationRing(origin, axis, colors[index], size.width.toFloat(), size.height.toFloat(), camera)
                            }
                        } else {
                            axes.forEachIndexed { index, axis ->
                                val end = projectWorld(origin + axis * GIZMO_WORLD_LENGTH, size.width.toFloat(), size.height.toFloat(), camera)
                                if (end != null) drawGizmoAxis(start.position, end.position, colors[index], "XYZ"[index].toString())
                            }
                        }
                        drawCircle(Color.White, 4.dp.toPx(), start.position)
                    }
                }
            }
            if (scene.objects.isEmpty()) {
                drawContext.canvas.nativeCanvas.drawText("Empty Scene", 24.dp.toPx(), 56.dp.toPx(), android.graphics.Paint().apply { color = android.graphics.Color.LTGRAY; textSize = 12.sp.toPx() })
            }
        }
    }
}

internal data class Vec3f(val x: Float, val y: Float, val z: Float) {
    operator fun plus(other: Vec3f) = Vec3f(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3f) = Vec3f(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Float) = Vec3f(x * scale, y * scale, z * scale)
    fun dot(other: Vec3f) = x * other.x + y * other.y + z * other.z
    fun cross(other: Vec3f) = Vec3f(y * other.z - z * other.y, z * other.x - x * other.z, x * other.y - y * other.x)
    fun length() = sqrt(dot(this))
    fun normalized(): Vec3f = (this * (1f / length().coerceAtLeast(1e-6f)))
}

private fun DrawScope.drawWorldAxisLabels(camera: OrbitCamera, width: Float, height: Float) {
    if (height <= 0f) return
    val worldPerPixel = 2f * camera.distance * tan(camera.verticalFovRadians * 0.5f) / height
    val gridStep = niceGridStep(worldPerPixel * 42f)
    val labelDistance = max(gridStep * 2f, 0.02f) + max(gridStep * 0.35f, 0.01f)
    val axes = listOf(
        "X" to (Vec3f(labelDistance, 0f, 0f) to Color(0xFFF23333)),
        "Y" to (Vec3f(0f, labelDistance, 0f) to Color(0xFF35E84D)),
        "Z" to (Vec3f(0f, 0f, labelDistance) to Color(0xFF337BFF)),
    )
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.dp.toPx()
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        setShadowLayer(2.dp.toPx(), 0f, 1.dp.toPx(), android.graphics.Color.BLACK)
    }
    axes.forEach { (label, axis) ->
        val projected = projectWorld(axis.first, width, height, camera) ?: return@forEach
        paint.color = axis.second.toArgb()
        drawContext.canvas.nativeCanvas.drawText(
            label,
            projected.position.x + 2.dp.toPx(),
            projected.position.y - 2.dp.toPx(),
            paint,
        )
    }
}

private fun niceGridStep(desired: Float): Float {
    val safeDesired = desired.coerceIn(0.0001f, 10000f)
    var decade = 1f
    while (decade * 10f <= safeDesired) decade *= 10f
    while (decade > safeDesired) decade *= 0.1f
    val normalized = safeDesired / decade
    return decade * when {
        normalized < 1.5f -> 1f
        normalized < 3.5f -> 2f
        normalized < 7.5f -> 5f
        else -> 10f
    }
}

internal data class OrbitCamera(val target: Vec3f, val eye: Vec3f, val right: Vec3f, val up: Vec3f, val forward: Vec3f, val distance: Float, val verticalFovRadians: Float)
internal data class ProjectedPoint(val position: Offset, val depth: Float)
internal data class WorldFace(val vertices: List<Vec3f>, val normal: Vec3f)
internal data class GizmoAxisHit(val axis: Int, val start: Offset, val end: Offset)
internal data class RotationRingHit(val axis: Int, val worldAxis: Vec3f, val initialRadial: Vec3f)
internal data class RotationRingHitCandidate(val hit: RotationRingHit, val distance: Float, val projectedMinorDiameter: Float)

internal data class ViewportRay(val origin: Vec3f, val direction: Vec3f)
private data class ViewportRayHit(val id: String, val distance: Float)

internal fun viewportPickableObjects(objects: List<SceneObject>): List<SceneObject> =
    objects.filter { it.visible && it.hasTransform && it.primitive != null }

internal fun viewportRay(camera: OrbitCamera, point: Offset, width: Float, height: Float): ViewportRay? {
    if (width <= 0f || height <= 0f) return null
    val focalLength = height * 0.5f / tan(camera.verticalFovRadians * 0.5f)
    if (!focalLength.isFinite() || focalLength <= 0f) return null
    val horizontal = (point.x - width * 0.5f) / focalLength
    val vertical = (height * 0.5f - point.y) / focalLength
    val direction = (camera.forward + camera.right * horizontal + camera.up * vertical).normalized()
    return ViewportRay(camera.eye, direction)
}

internal fun pickViewportObject(objects: List<SceneObject>, ray: ViewportRay?): String? {
    ray ?: return null
    return viewportPickableObjects(objects).asSequence()
        .mapNotNull { item -> intersectPrimitive(ray, item)?.let { ViewportRayHit(item.id, it) } }
        .minByOrNull { it.distance }
        ?.id
}

internal fun intersectPrimitive(ray: ViewportRay, item: SceneObject): Float? {
    val localRay = rayToObjectSpace(ray, item) ?: return null
    return when (item.primitive) {
        1 -> intersectSphere(localRay)
        2 -> intersectPlane(localRay)
        else -> intersectCube(localRay)
    }
}

private fun rayToObjectSpace(ray: ViewportRay, item: SceneObject): ViewportRay? {
    if (abs(item.scaleX) <= 1e-6f || abs(item.scaleY) <= 1e-6f || abs(item.scaleZ) <= 1e-6f) return null
    fun inverseScale(value: Vec3f): Vec3f {
        val unrotated = inverseRotateEuler(value, item)
        return Vec3f(unrotated.x / item.scaleX, unrotated.y / item.scaleY, unrotated.z / item.scaleZ)
    }
    return ViewportRay(inverseScale(ray.origin - objectCenter(item)), inverseScale(ray.direction))
}

private fun inverseRotateEuler(value: Vec3f, item: SceneObject): Vec3f {
    val cx = cos(item.rotationX); val sx = sin(item.rotationX)
    val cy = cos(item.rotationY); val sy = sin(item.rotationY)
    val cz = cos(item.rotationZ); val sz = sin(item.rotationZ)
    val rz = Vec3f(value.x * cz + value.y * sz, -value.x * sz + value.y * cz, value.z)
    val ry = Vec3f(rz.x * cy - rz.z * sy, rz.y, rz.x * sy + rz.z * cy)
    return Vec3f(ry.x, ry.y * cx + ry.z * sx, -ry.y * sx + ry.z * cx)
}

private fun intersectCube(ray: ViewportRay): Float? {
    var near = Float.NEGATIVE_INFINITY
    var far = Float.POSITIVE_INFINITY
    val origins = floatArrayOf(ray.origin.x, ray.origin.y, ray.origin.z)
    val directions = floatArrayOf(ray.direction.x, ray.direction.y, ray.direction.z)
    for (axis in 0..2) {
        val origin = origins[axis]
        val direction = directions[axis]
        if (abs(direction) <= 1e-7f) {
            if (origin < -0.5f || origin > 0.5f) return null
            continue
        }
        val first = (-0.5f - origin) / direction
        val second = (0.5f - origin) / direction
        near = max(near, min(first, second))
        far = min(far, max(first, second))
        if (near > far) return null
    }
    return when {
        near > 1e-5f -> near
        far > 1e-5f -> far
        else -> null
    }
}

private fun intersectSphere(ray: ViewportRay): Float? {
    val a = ray.direction.dot(ray.direction)
    if (a <= 1e-12f) return null
    val b = 2f * ray.origin.dot(ray.direction)
    val c = ray.origin.dot(ray.origin) - 0.25f
    val discriminant = b * b - 4f * a * c
    if (discriminant < 0f) return null
    val root = sqrt(discriminant)
    val near = (-b - root) / (2f * a)
    val far = (-b + root) / (2f * a)
    return when {
        near > 1e-5f -> near
        far > 1e-5f -> far
        else -> null
    }
}

private fun intersectPlane(ray: ViewportRay): Float? {
    if (abs(ray.direction.y) <= 1e-7f) return null
    val distance = -ray.origin.y / ray.direction.y
    if (distance <= 1e-5f) return null
    val x = ray.origin.x + ray.direction.x * distance
    val z = ray.origin.z + ray.direction.z * distance
    return distance.takeIf { abs(x) <= 5f && abs(z) <= 5f }
}

internal const val GIZMO_WORLD_LENGTH = 1.5f
private val WORLD_UP = Vec3f(0f, 1f, 0f)

internal fun wrapOrbitYaw(yaw: Float): Float {
    val pi = PI.toFloat()
    val fullTurn = 2f * pi
    val shifted = (yaw + pi) % fullTurn
    return (if (shifted < 0f) shifted + fullTurn else shifted) - pi
}

internal fun orbitYawAfterDrag(yaw: Float, deltaX: Float): Float = wrapOrbitYaw(yaw + deltaX * 0.008f)

internal fun orbitPitchAfterDrag(pitch: Float, deltaY: Float): Float =
    (pitch + deltaY * 0.006f).coerceIn(0.12f, 1.35f)

internal fun isFrontFacing(face: WorldFace, cameraEye: Vec3f): Boolean {
    val center = face.vertices.reduce(Vec3f::plus) * (1f / face.vertices.size)
    return face.normal.dot(cameraEye - center) > 0f
}

internal fun makeOrbitCamera(yaw: Float, pitch: Float, zoom: Float, targetX: Float, targetY: Float, targetZ: Float): OrbitCamera {
    val target = Vec3f(targetX, targetY, targetZ)
    val distance = 10f / zoom.coerceIn(0.2f, 5f)
    val cosPitch = cos(pitch)
    val eye = target + Vec3f(sin(yaw) * cosPitch, sin(pitch), -cos(yaw) * cosPitch) * distance
    val forward = (target - eye).normalized()
    val right = WORLD_UP.cross(forward).normalized()
    val up = forward.cross(right).normalized()
    return OrbitCamera(target, eye, right, up, forward, distance, Math.toRadians(60.0).toFloat())
}

internal fun OrbitCamera.toNativeCameraPose(): NativeCameraPose = NativeCameraPose(
    x = eye.x,
    y = eye.y,
    z = eye.z,
    rotationX = asin(forward.y.coerceIn(-1f, 1f)),
    rotationY = atan2(-forward.x, -forward.z),
    rotationZ = 0f,
    fieldOfView = verticalFovRadians,
    nearPlane = 0.1f,
    farPlane = 1000f,
    editorViewBasis = true,
    editorTargetX = target.x,
    editorTargetY = target.y,
    editorTargetZ = target.z,
    editorDistance = distance,
)

internal fun projectWorld(point: Vec3f, width: Float, height: Float, camera: OrbitCamera): ProjectedPoint? {
    val relative = point - camera.eye
    val depth = relative.dot(camera.forward)
    if (depth <= 0.1f) return null
    val focalLength = height * 0.5f / tan(camera.verticalFovRadians * 0.5f)
    val x = width * 0.5f + relative.dot(camera.right) * focalLength / depth
    val y = height * 0.5f - relative.dot(camera.up) * focalLength / depth
    return ProjectedPoint(Offset(x, y), depth)
}

internal fun defaultViewportSelection(objects: List<SceneObject>): String? =
    objects.firstOrNull { it.visible && it.primitive != null && it.primitive != 2 }?.id
        ?: objects.firstOrNull { it.visible && it.primitive != null }?.id
        ?: objects.firstOrNull { it.visible && it.hasTransform }?.id
        ?: objects.firstOrNull { it.hasTransform }?.id

internal fun objectCenter(item: SceneObject) = Vec3f(item.x, item.y, item.z)

private fun rotateEuler(value: Vec3f, item: SceneObject): Vec3f {
    val cx = cos(item.rotationX); val sx = sin(item.rotationX)
    val cy = cos(item.rotationY); val sy = sin(item.rotationY)
    val cz = cos(item.rotationZ); val sz = sin(item.rotationZ)
    val rx = Vec3f(value.x, value.y * cx - value.z * sx, value.y * sx + value.z * cx)
    val ry = Vec3f(rx.x * cy + rx.z * sy, rx.y, -rx.x * sy + rx.z * cy)
    return Vec3f(ry.x * cz - ry.y * sz, ry.x * sz + ry.y * cz, ry.z)
}

private fun localToWorld(point: Vec3f, item: SceneObject): Vec3f {
    val scaled = Vec3f(point.x * item.scaleX, point.y * item.scaleY, point.z * item.scaleZ)
    return objectCenter(item) + rotateEuler(scaled, item)
}

internal fun gizmoAxes(axisMode: AxisMode, item: SceneObject): List<Vec3f> {
    val axes = listOf(Vec3f(1f, 0f, 0f), Vec3f(0f, 1f, 0f), Vec3f(0f, 0f, 1f))
    return if (axisMode == AxisMode.WORLD) axes else axes.map { rotateEuler(it, item).normalized() }
}

internal fun gizmoAxisModeFor(tool: TransformTool, axisMode: AxisMode): AxisMode =
    if (tool == TransformTool.SCALE) AxisMode.LOCAL else axisMode

internal fun hitGizmoAxis(item: SceneObject, point: Offset, width: Float, height: Float, camera: OrbitCamera, axisMode: AxisMode, hitRadius: Float): GizmoAxisHit? {
    val center = objectCenter(item)
    val start = projectWorld(center, width, height, camera) ?: return null
    val candidates = gizmoAxes(axisMode, item).mapIndexedNotNull { index, axis ->
        val end = projectWorld(center + axis * GIZMO_WORLD_LENGTH, width, height, camera)?.position ?: return@mapIndexedNotNull null
        GizmoAxisHit(index, start.position, end)
    }
    return chooseGizmoAxisHit(
        point = point,
        candidates = candidates,
        hitRadius = hitRadius,
        minAxisLength = hitRadius * 0.5f,
        ambiguityMargin = hitRadius * 0.2f,
    )
}

internal fun chooseGizmoAxisHit(
    point: Offset,
    candidates: List<GizmoAxisHit>,
    hitRadius: Float,
    minAxisLength: Float,
    ambiguityMargin: Float,
): GizmoAxisHit? {
    val ranked = candidates.mapNotNull { hit ->
        val length = (hit.end - hit.start).length()
        if (!length.isFinite() || length < minAxisLength) return@mapNotNull null
        val distance = distanceToSegment(point, hit.start, hit.end)
        if (distance <= hitRadius) hit to distance else null
    }.sortedBy { it.second }
    val best = ranked.firstOrNull() ?: return null
    val next = ranked.getOrNull(1)
    return if (next != null && next.second - best.second < ambiguityMargin) null else best.first
}

internal fun hitRotationRing(item: SceneObject, point: Offset, width: Float, height: Float, camera: OrbitCamera, axisMode: AxisMode, hitRadius: Float): RotationRingHit? {
    val center = objectCenter(item)
    val ray = viewportRay(camera, point, width, height) ?: return null
    val candidates = gizmoAxes(axisMode, item).mapIndexedNotNull { index, axis ->
        val radial = rotationAxisRadial(ray, center, axis) ?: return@mapIndexedNotNull null
        val projected = rotationRingWorldPoints(center, axis).map { projectWorld(it, width, height, camera)?.position }
        val projectedMinorDiameter = projectedRingMinorDiameter(projected)
        if (projectedMinorDiameter < hitRadius) return@mapIndexedNotNull null
        val distance = projected.indices.mapNotNull { segment ->
            val start = projected[segment] ?: return@mapNotNull null
            val end = projected[(segment + 1) % projected.size] ?: return@mapNotNull null
            distanceToSegment(point, start, end).takeIf(Float::isFinite)
        }.minOrNull() ?: return@mapIndexedNotNull null
        RotationRingHitCandidate(RotationRingHit(index, axis, radial), distance, projectedMinorDiameter)
    }
    return chooseRotationRingHit(candidates, hitRadius, hitRadius, hitRadius * 0.2f)
}

internal fun chooseRotationRingHit(
    candidates: List<RotationRingHitCandidate>,
    hitRadius: Float,
    minProjectedDiameter: Float,
    ambiguityMargin: Float,
): RotationRingHit? {
    val ranked = candidates.filter {
        it.distance.isFinite() && it.projectedMinorDiameter.isFinite() &&
            it.distance <= hitRadius && it.projectedMinorDiameter >= minProjectedDiameter
    }.sortedBy { it.distance }
    val best = ranked.firstOrNull() ?: return null
    val next = ranked.getOrNull(1)
    return if (next != null && next.distance - best.distance < ambiguityMargin) null else best.hit
}

internal fun projectedRingMinorDiameter(points: List<Offset?>): Float {
    val visible = points.filterNotNull().filter { it.x.isFinite() && it.y.isFinite() }
    if (visible.size < 3) return 0f
    val width = visible.maxOf { it.x } - visible.minOf { it.x }
    val height = visible.maxOf { it.y } - visible.minOf { it.y }
    return minOf(width, height)
}

internal fun rotationAxisRadial(ray: ViewportRay, center: Vec3f, axis: Vec3f): Vec3f? {
    val normal = axis.normalized()
    val denominator = ray.direction.dot(normal)
    if (!denominator.isFinite() || abs(denominator) <= 1e-5f) return null
    val distance = (center - ray.origin).dot(normal) / denominator
    if (!distance.isFinite() || distance <= 0f) return null
    val radial = ray.origin + ray.direction * distance - center
    if (!radial.length().isFinite() || radial.length() <= 1e-5f) return null
    return radial.normalized()
}

internal fun signedAngleAroundAxis(axis: Vec3f, from: Vec3f, to: Vec3f): Float {
    val normal = axis.normalized()
    return atan2(normal.dot(from.cross(to)), from.dot(to))
}

internal fun rotationRingWorldPoints(center: Vec3f, axis: Vec3f, radius: Float = 0.9f, segments: Int = 48): List<Vec3f> {
    val normal = axis.normalized()
    val reference = if (abs(normal.x) < 0.8f) Vec3f(1f, 0f, 0f) else Vec3f(0f, 1f, 0f)
    val basisU = normal.cross(reference).normalized()
    val basisV = normal.cross(basisU).normalized()
    return (0 until segments).map { index ->
        val angle = index.toFloat() * (2f * PI.toFloat() / segments)
        center + basisU * (cos(angle) * radius) + basisV * (sin(angle) * radius)
    }
}

private fun DrawScope.drawRotationRing(center: Vec3f, axis: Vec3f, color: Color, width: Float, height: Float, camera: OrbitCamera) {
    val points = rotationRingWorldPoints(center, axis).map { projectWorld(it, width, height, camera)?.position }
    points.indices.forEach { index ->
        val start = points[index] ?: return@forEach
        val end = points[(index + 1) % points.size] ?: return@forEach
        drawLine(color, start, end, strokeWidth = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

private fun distanceToSegment(point: Offset, start: Offset, end: Offset): Float {
    val delta = end - start
    val lengthSquared = delta.x * delta.x + delta.y * delta.y
    if (lengthSquared <= 1e-5f) return (point - start).getDistance()
    val t = (((point.x - start.x) * delta.x + (point.y - start.y) * delta.y) / lengthSquared).coerceIn(0f, 1f)
    return (point - (start + delta * t)).getDistance()
}

internal fun Offset.length() = sqrt(x * x + y * y)
internal fun Offset.safeNormalized(): Offset = this / length().coerceAtLeast(1e-5f)

internal fun applyAxisTransform(item: SceneObject, axis: Int, amount: Float, tool: TransformTool, axisMode: AxisMode): SceneObject {
    val index = axis.coerceIn(0, 2)
    return when (tool) {
        TransformTool.MOVE -> {
            val direction = gizmoAxes(axisMode, item)[index] * amount
            item.copy(x = item.x + direction.x, y = item.y + direction.y, z = item.z + direction.z)
        }
        TransformTool.ROTATE -> {
            val rotation = RotationMatrix3.fromEuler(item.rotationX, item.rotationY, item.rotationZ)
            val delta = RotationMatrix3.axisRotation(index, amount / GIZMO_WORLD_LENGTH)
            val updated = if (axisMode == AxisMode.LOCAL) rotation * delta else delta * rotation
            val euler = updated.toEuler()
            item.copy(rotationX = euler.x, rotationY = euler.y, rotationZ = euler.z)
        }
        TransformTool.SCALE -> {
            val scaleAmount = amount / GIZMO_WORLD_LENGTH
            when (index) {
                0 -> item.copy(scaleX = (item.scaleX + scaleAmount).coerceAtLeast(0.05f))
                1 -> item.copy(scaleY = (item.scaleY + scaleAmount).coerceAtLeast(0.05f))
                else -> item.copy(scaleZ = (item.scaleZ + scaleAmount).coerceAtLeast(0.05f))
            }
        }
    }
}

private data class RotationMatrix3(
    val m00: Float, val m01: Float, val m02: Float,
    val m10: Float, val m11: Float, val m12: Float,
    val m20: Float, val m21: Float, val m22: Float,
) {
    operator fun times(other: RotationMatrix3) = RotationMatrix3(
        m00 * other.m00 + m01 * other.m10 + m02 * other.m20,
        m00 * other.m01 + m01 * other.m11 + m02 * other.m21,
        m00 * other.m02 + m01 * other.m12 + m02 * other.m22,
        m10 * other.m00 + m11 * other.m10 + m12 * other.m20,
        m10 * other.m01 + m11 * other.m11 + m12 * other.m21,
        m10 * other.m02 + m11 * other.m12 + m12 * other.m22,
        m20 * other.m00 + m21 * other.m10 + m22 * other.m20,
        m20 * other.m01 + m21 * other.m11 + m22 * other.m21,
        m20 * other.m02 + m21 * other.m12 + m22 * other.m22,
    )

    fun toEuler(): Vec3f {
        val y = asin((-m20).coerceIn(-1f, 1f))
        val x: Float
        val z: Float
        if (abs(cos(y)) > 1e-5f) {
            x = atan2(m21, m22)
            z = atan2(m10, m00)
        } else {
            x = 0f
            z = atan2(-m01, m11)
        }
        return Vec3f(x, y, z)
    }

    companion object {
        fun fromEuler(x: Float, y: Float, z: Float): RotationMatrix3 {
            val cx = cos(x); val sx = sin(x)
            val cy = cos(y); val sy = sin(y)
            val cz = cos(z); val sz = sin(z)
            return RotationMatrix3(
                cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx,
                sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx,
                -sy, cy * sx, cy * cx,
            )
        }

        fun axisRotation(axis: Int, angle: Float): RotationMatrix3 {
            val c = cos(angle)
            val s = sin(angle)
            return when (axis.coerceIn(0, 2)) {
                0 -> RotationMatrix3(1f, 0f, 0f, 0f, c, -s, 0f, s, c)
                1 -> RotationMatrix3(c, 0f, s, 0f, 1f, 0f, -s, 0f, c)
                else -> RotationMatrix3(c, -s, 0f, s, c, 0f, 0f, 0f, 1f)
            }
        }
    }
}

internal fun cubeFaces(item: SceneObject): List<WorldFace> {
    val vertices = listOf(
        Vec3f(-0.5f, -0.5f, -0.5f), Vec3f(0.5f, -0.5f, -0.5f), Vec3f(0.5f, 0.5f, -0.5f), Vec3f(-0.5f, 0.5f, -0.5f),
        Vec3f(-0.5f, -0.5f, 0.5f), Vec3f(0.5f, -0.5f, 0.5f), Vec3f(0.5f, 0.5f, 0.5f), Vec3f(-0.5f, 0.5f, 0.5f),
    ).map { localToWorld(it, item) }
    val indices = listOf(
        listOf(3, 2, 1, 0), listOf(6, 7, 4, 5), listOf(7, 3, 0, 4),
        listOf(2, 6, 5, 1), listOf(7, 6, 2, 3), listOf(0, 1, 5, 4),
    )
    return indices.map { face ->
        val points = face.map(vertices::get)
        WorldFace(points, outwardFaceNormal(points, objectCenter(item)))
    }
}

private fun outwardFaceNormal(points: List<Vec3f>, center: Vec3f): Vec3f {
    val normal = (points[1] - points[0]).cross(points[2] - points[0]).normalized()
    val faceCenter = points.reduce(Vec3f::plus) * (1f / points.size)
    return if (normal.dot(faceCenter - center) < 0f) normal * -1f else normal
}

private fun DrawScope.drawGizmoAxis(start: Offset, end: Offset, color: Color, label: String) {
    val vector = end - start
    val length = vector.getDistance().coerceAtLeast(1f)
    val direction = vector / length
    val arrowLength = 8.dp.toPx()
    val arrowHalfWidth = 4.dp.toPx()
    val base = end - direction * arrowLength
    val perpendicular = Offset(-direction.y, direction.x) * arrowHalfWidth
    drawLine(color, start, base, strokeWidth = 1.7.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
    val arrow = Path().apply {
        moveTo(end.x, end.y)
        lineTo(base.x + perpendicular.x, base.y + perpendicular.y)
        lineTo(base.x - perpendicular.x, base.y - perpendicular.y)
        close()
    }
    drawPath(arrow, color)
    val argb = color.toArgb()
    val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        this.color = argb
        textSize = 10.dp.toPx()
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        setShadowLayer(2.dp.toPx(), 0f, 1.dp.toPx(), android.graphics.Color.BLACK)
    }
    drawContext.canvas.nativeCanvas.drawText(label, end.x + direction.x * 3.dp.toPx(), end.y + direction.y * 3.dp.toPx(), textPaint)
}

private fun primitiveName(value: Int?): String = when (value) {
    0 -> "Cube"
    1 -> "Sphere"
    2 -> "Plane"
    3 -> "Custom"
    else -> "Unknown"
}

@Composable
private fun EditorPanelContentPlaceholder() = Unit
