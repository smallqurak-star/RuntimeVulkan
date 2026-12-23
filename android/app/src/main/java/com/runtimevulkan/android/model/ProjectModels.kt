package com.runtimevulkan.android.model

import java.util.UUID

enum class ProjectMode(val wireValue: String, val title: String) {
    ANDROID_ONLY("android", "Android 独立项目"),
    ANDROID_WINDOWS("shared", "Android + Windows 互通");

    companion object {
        fun fromWire(value: String): ProjectMode = entries.firstOrNull { it.wireValue == value } ?: ANDROID_ONLY
    }
}

enum class ProjectTemplate(val wireValue: String, val title: String, val summary: String) {
    BLANK("blank-3d", "空白 3D", "空场景，按需添加对象和资源。"),
    TOUCH("mobile-touch-3d", "移动端触控 3D", "横屏场景、触控输入与入门资源。"),
    PHYSICS("physics-interaction", "物理交互", "刚体、碰撞体和基础交互场景。"),
    CHARACTER("character-animation", "角色与动画", "3D 角色占位场景和动画工作区。");

    companion object {
        fun fromWire(value: String): ProjectTemplate = entries.firstOrNull { it.wireValue == value } ?: BLANK
    }
}

enum class GameAspectMode(val wireValue: String, val label: String) {
    DEVICE_FILL("device-fill", "铺满设备"),
    LETTERBOX_16_9("letterbox-16-9", "保持 16:9");

    companion object {
        fun fromWire(value: String): GameAspectMode = entries.firstOrNull { it.wireValue == value } ?: DEVICE_FILL
    }
}

/**
 * Project-level script host selection. The managed adapter is a reserved,
 * versioned choice for the future C# host; the current runtime only ships the
 * native/null host and therefore keeps new projects on NONE by default.
 */
enum class ProjectScriptRuntime(val wireValue: String, val label: String) {
    NONE("none", "无托管脚本运行时"),
    MANAGED_ADAPTER("managed-adapter", "托管脚本适配器");

    companion object {
        fun fromWire(value: String?): ProjectScriptRuntime =
            entries.firstOrNull { it.wireValue == value } ?: NONE
    }
}

data class SceneObject(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
    val rotationZ: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val scaleZ: Float = 1f,
    val primitive: Int? = 0,
    val visible: Boolean = true,
    val hasTransform: Boolean = true,
    val hasCamera: Boolean = false,
    val cameraFov: Float = 1.0471976f,
    val cameraAspect: Float = 1.7777778f,
    val cameraNear: Float = 0.1f,
    val cameraFar: Float = 1000f,
    val boxCollider: Triple<Float, Float, Float>? = null,
    val boxColliderEnabled: Boolean = true,
    val boxColliderTrigger: Boolean = false,
    val sphereColliderRadius: Float? = null,
    val sphereColliderEnabled: Boolean = true,
    val sphereColliderTrigger: Boolean = false,
    val rigidbodyMass: Float? = null,
    val rigidbodyVelocityX: Float = 0f,
    val rigidbodyVelocityY: Float = 0f,
    val rigidbodyVelocityZ: Float = 0f,
    val rigidbodyStatic: Boolean = false,
    val animator: SceneAnimation? = null,
    val audioEmitter: SceneAudioEmitter? = null,
    val extras: List<String> = emptyList(),
)

data class SceneVectorKey(val timeSeconds: Float, val x: Float, val y: Float, val z: Float)

data class SceneAnimation(
    val timeSeconds: Float = 0f,
    val durationSeconds: Float = 1f,
    val playing: Boolean = true,
    val looping: Boolean = true,
    val position: List<SceneVectorKey> = emptyList(),
    val rotation: List<SceneVectorKey> = emptyList(),
    val scale: List<SceneVectorKey> = emptyList(),
)

data class SceneAudioEmitter(val gain: Float = 1f, val playOnCreate: Boolean = false)

data class SceneDocument(val objects: List<SceneObject> = emptyList())

data class ProjectRecord(
    val id: String,
    val name: String,
    val packageId: String,
    val mode: ProjectMode,
    val template: ProjectTemplate,
    val createdAt: Long,
    val modifiedAt: Long,
    val rootPath: String,
    val aspectMode: GameAspectMode = GameAspectMode.DEVICE_FILL,
    val customRenderPipeline: Boolean = false,
    val scriptRuntime: ProjectScriptRuntime = ProjectScriptRuntime.NONE,
    val lastOpenedAt: Long = modifiedAt,
    val engineVersion: String = "unknown",
    val templateVersion: Int = 1,
    val platformCapabilities: Set<String> = if (mode == ProjectMode.ANDROID_WINDOWS) setOf("android", "windows") else setOf("android"),
)

enum class HubSection(val label: String) {
    PROJECTS("项目"), IMPORT("导入"), SETTINGS("设置")
}

enum class HubViewMode { LIST, GRID }

enum class ProjectSortOrder(val wireValue: String, val label: String) {
    RECENTLY_OPENED("recently-opened", "最近打开"),
    RECENTLY_MODIFIED("recently-modified", "最近修改"),
    NAME_ASCENDING("name-ascending", "名称 A-Z"),
    CREATED_NEWEST("created-newest", "创建时间（新到旧）");

    companion object {
        fun fromWire(value: String?): ProjectSortOrder = entries.firstOrNull { it.wireValue == value } ?: RECENTLY_OPENED
    }
}

fun sortProjectRecords(projects: List<ProjectRecord>, order: ProjectSortOrder): List<ProjectRecord> = when (order) {
    ProjectSortOrder.RECENTLY_OPENED -> projects.sortedWith(compareByDescending<ProjectRecord> { it.lastOpenedAt }.thenByDescending { it.createdAt })
    ProjectSortOrder.RECENTLY_MODIFIED -> projects.sortedWith(compareByDescending<ProjectRecord> { it.modifiedAt }.thenByDescending { it.createdAt })
    ProjectSortOrder.NAME_ASCENDING -> projects.sortedWith(compareBy<ProjectRecord> { it.name.lowercase(java.util.Locale.ROOT) }.thenBy { it.id })
    ProjectSortOrder.CREATED_NEWEST -> projects.sortedWith(compareByDescending<ProjectRecord> { it.createdAt }.thenBy { it.id })
}

enum class EditorLayout { A, B, C }

enum class EditorPanel(val label: String) {
    HIERARCHY("层级"), DETAILS("属性"), CONTENT("资源"), CONSOLE("控制台"), TIMELINE("时间线")
}

enum class TransformTool(val label: String) { MOVE("移动"), ROTATE("旋转"), SCALE("缩放") }

enum class AxisMode(val label: String) { WORLD("世界"), LOCAL("对象") }

data class ProjectFile(val path: String, val bytes: ByteArray)
