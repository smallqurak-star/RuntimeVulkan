package com.runtimevulkan.android.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeSceneSnapshotTest {
    @Test
    fun packsPrimitiveVisibilityTransformAndFirstSceneCamera() {
        val camera = SceneObject(
            name = "Main Camera",
            hasCamera = true,
            primitive = null,
            x = 1f,
            y = 2f,
            z = 6f,
            rotationY = 0.25f,
            cameraFov = 0.9f,
            cameraNear = 0.2f,
            cameraFar = 250f,
        )
        val cube = SceneObject(
            name = "Cube",
            x = -2f,
            y = 3f,
            z = 4f,
            rotationX = 0.1f,
            rotationY = 0.2f,
            rotationZ = 0.3f,
            scaleX = 2f,
            scaleY = 3f,
            scaleZ = 4f,
        )
        val hidden = SceneObject(name = "Hidden", visible = false, primitive = 1)

        val snapshot = NativeSceneSnapshot.from(SceneDocument(listOf(camera, cube, hidden)))

        assertArrayEquals(
            floatArrayOf(
                -1f, 0f, 1f, 2f, 6f, 0f, 0.25f, 0f, 1f, 1f, 1f,
                0f, 1f, -2f, 3f, 4f, 0.1f, 0.2f, 0.3f, 2f, 3f, 4f,
                1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f,
            ),
            snapshot.objectData,
            0f,
        )
        assertArrayEquals(floatArrayOf(1f, 2f, 6f, 0f, 0.25f, 0f, 0.9f, 0.2f, 250f), snapshot.cameraData, 0f)
    }

    @Test
    fun emptySceneUsesDocumentedDefaultCameraAndNoImplicitMesh() {
        val snapshot = NativeSceneSnapshot.from(SceneDocument())

        assertArrayEquals(floatArrayOf(), snapshot.objectData, 0f)
        assertArrayEquals(floatArrayOf(0f, 1.5f, 6f, 0f, 0f, 0f, 1.0471976f, 0.1f, 1000f), snapshot.cameraData, 0f)
    }

    @Test
    fun editorCameraOverridePreservesPlaneObjectAndMarksEditorViewBasis() {
        val plane = SceneObject(name = "Saved Plane", primitive = 2, x = 1f, scaleX = 12f, scaleZ = 11f)
        val editorCamera = NativeCameraPose(
            x = -3f,
            y = 4f,
            z = -8f,
            rotationX = -0.7f,
            rotationY = 3.5f,
            rotationZ = 0f,
            editorViewBasis = true,
            editorTargetX = 1.5f,
            editorTargetY = -0.25f,
            editorTargetZ = 2f,
            editorDistance = 9.25f,
        )

        val snapshot = NativeSceneSnapshot.from(SceneDocument(listOf(plane)), editorCamera)

        assertArrayEquals(floatArrayOf(2f, 1f, 1f, 0f, 0f, 0f, 0f, 0f, 12f, 1f, 11f), snapshot.objectData, 0f)
        assertArrayEquals(
            floatArrayOf(-3f, 4f, -8f, -0.7f, 3.5f, 0f, 1.0471976f, 0.1f, 1000f, 1f, 1.5f, -0.25f, 2f, 9.25f),
            snapshot.cameraData,
            0f,
        )
        assertEquals(14, snapshot.cameraData.size)
        assertTrue(snapshot.cameraData[9] > 0.5f)
        assertEquals(9, NativeCameraPose(0f, 0f, 0f, 0f, 0f, 0f).toFloatArray().size)
    }
}
