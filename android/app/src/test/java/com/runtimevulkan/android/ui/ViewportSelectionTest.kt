package com.runtimevulkan.android.ui

import com.runtimevulkan.android.model.SceneObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI

class ViewportSelectionTest {
    @Test
    fun initialSelectionPrefersVisibleMeshOverCameraAndFloor() {
        val camera = SceneObject(name = "Main Camera", hasCamera = true, primitive = null)
        val floor = SceneObject(name = "Ground", primitive = 2)
        val cube = SceneObject(name = "Cube", primitive = 0)

        assertEquals(cube.id, defaultViewportSelection(listOf(camera, floor, cube)))
    }

    @Test
    fun initialSelectionFallsBackToVisibleFloorThenTransformObject() {
        val floor = SceneObject(name = "Ground", primitive = 2)
        val hiddenMesh = SceneObject(name = "Hidden", visible = false, primitive = 0)
        val camera = SceneObject(name = "Main Camera", hasCamera = true, primitive = null)

        assertEquals(floor.id, defaultViewportSelection(listOf(camera, floor)))
        assertEquals(camera.id, defaultViewportSelection(listOf(hiddenMesh, camera)))
        assertEquals(null, defaultViewportSelection(emptyList()))
    }

    @Test
    fun rayPickingSelectsFrontSurfaceAndOccludesRearObject() {
        val camera = makeOrbitCamera(0f, 0f, 1f, 0f, 0f, 0f)
        val ray = viewportRay(camera, androidx.compose.ui.geometry.Offset(400f, 300f), 800f, 600f)
        val rear = SceneObject(id = "rear", name = "Rear", primitive = 0, z = 2f)
        val front = SceneObject(id = "front", name = "Front", primitive = 0)

        assertEquals("front", pickViewportObject(listOf(rear, front), ray))
    }

    @Test
    fun rayPickingAccountsForRotatedAndScaledPrimitiveBounds() {
        val stretchedRotatedCube = SceneObject(
            id = "stretched",
            name = "Stretched",
            primitive = 0,
            scaleX = 4f,
            rotationY = PI.toFloat() / 4f,
        )
        val ray = ViewportRay(Vec3f(1.2f, 0f, -10f), Vec3f(0f, 0f, 1f))

        assertEquals("stretched", pickViewportObject(listOf(stretchedRotatedCube), ray))
    }

    @Test
    fun rayPickingReturnsMissOutsidePrimitiveBounds() {
        val cube = SceneObject(id = "cube", name = "Cube", primitive = 0)
        val ray = ViewportRay(Vec3f(2f, 0f, -10f), Vec3f(0f, 0f, 1f))

        assertNull(pickViewportObject(listOf(cube), ray))
    }

    @Test
    fun rayPickingUsesSphereAndFinitePlaneSurfaces() {
        val sphere = SceneObject(id = "sphere", name = "Sphere", primitive = 1)
        val plane = SceneObject(id = "plane", name = "Plane", primitive = 2)

        assertEquals(9.5f, intersectPrimitive(ViewportRay(Vec3f(0f, 0f, -10f), Vec3f(0f, 0f, 1f)), sphere)!!, 0.0001f)
        assertEquals(1f, intersectPrimitive(ViewportRay(Vec3f(0f, 1f, 0f), Vec3f(0f, -1f, 0f)), plane)!!, 0.0001f)
        assertEquals(1f, intersectPrimitive(ViewportRay(Vec3f(4.9f, 1f, 0f), Vec3f(0f, -1f, 0f)), plane)!!, 0.0001f)
        assertNull(intersectPrimitive(ViewportRay(Vec3f(5.1f, 1f, 0f), Vec3f(0f, -1f, 0f)), plane))
    }

    @Test
    fun pointerSelectionIgnoresHiddenTransformlessAndNonPrimitiveObjects() {
        val visibleMesh = SceneObject(id = "visible", name = "Visible", primitive = 0)
        val hiddenMesh = SceneObject(id = "hidden", name = "Hidden", visible = false, primitive = 0)
        val camera = SceneObject(id = "camera", name = "Camera", hasCamera = true, primitive = null)
        val transformless = SceneObject(id = "no-transform", name = "No Transform", hasTransform = false, primitive = 0)

        assertEquals(listOf(visibleMesh), viewportPickableObjects(listOf(visibleMesh, hiddenMesh, camera, transformless)))
    }
}
