package com.runtimevulkan.android.model

data class NativeCameraPose(
    val x: Float,
    val y: Float,
    val z: Float,
    val rotationX: Float,
    val rotationY: Float,
    val rotationZ: Float,
    val fieldOfView: Float = 1.0471976f,
    val nearPlane: Float = 0.1f,
    val farPlane: Float = 1000f,
    val editorViewBasis: Boolean = false,
    val editorTargetX: Float = x,
    val editorTargetY: Float = y,
    val editorTargetZ: Float = z,
    val editorDistance: Float = 10f,
) {
    fun toFloatArray(): FloatArray {
        val values = floatArrayOf(
            x, y, z, rotationX, rotationY, rotationZ,
            fieldOfView, nearPlane, farPlane,
        )
        return if (editorViewBasis) {
            values + floatArrayOf(1f, editorTargetX, editorTargetY, editorTargetZ, editorDistance)
        } else {
            values
        }
    }
}

data class NativeSceneSnapshot(
    val objectData: FloatArray,
    val cameraData: FloatArray,
) {
    companion object {
        fun from(scene: SceneDocument, cameraOverride: NativeCameraPose? = null): NativeSceneSnapshot {
            val objects = FloatArray(scene.objects.size * 11)
            scene.objects.forEachIndexed { index, item ->
                val offset = index * 11
                objects[offset] = (item.primitive ?: -1).toFloat()
                objects[offset + 1] = if (item.visible && item.hasTransform && item.primitive != null) 1f else 0f
                objects[offset + 2] = item.x
                objects[offset + 3] = item.y
                objects[offset + 4] = item.z
                objects[offset + 5] = item.rotationX
                objects[offset + 6] = item.rotationY
                objects[offset + 7] = item.rotationZ
                objects[offset + 8] = item.scaleX
                objects[offset + 9] = item.scaleY
                objects[offset + 10] = item.scaleZ
            }

            val camera = scene.objects.firstOrNull { it.visible && it.hasCamera && it.hasTransform }
            val cameraData = cameraOverride?.toFloatArray() ?: camera?.let {
                NativeCameraPose(
                    x = it.x,
                    y = it.y,
                    z = it.z,
                    rotationX = it.rotationX,
                    rotationY = it.rotationY,
                    rotationZ = it.rotationZ,
                    fieldOfView = it.cameraFov,
                    nearPlane = it.cameraNear,
                    farPlane = it.cameraFar,
                ).toFloatArray()
            } ?: NativeCameraPose(0f, 1.5f, 6f, 0f, 0f, 0f).toFloatArray()
            return NativeSceneSnapshot(objects, cameraData)
        }
    }
}
