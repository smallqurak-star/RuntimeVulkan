package com.runtimevulkan.android.ui

import androidx.compose.ui.geometry.Offset
import com.runtimevulkan.android.model.SceneObject
import com.runtimevulkan.android.model.AxisMode
import com.runtimevulkan.android.model.TransformTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class ViewportGeometryTest {
    @Test
    fun cubeFaceNormalsPointOutwardAfterRotationAndNonUniformScale() {
        val item = SceneObject(
            name = "Cube",
            x = 1.2f,
            y = -0.7f,
            z = 2.4f,
            rotationX = 0.31f,
            rotationY = -0.52f,
            rotationZ = 0.18f,
            scaleX = 2.1f,
            scaleY = 0.65f,
            scaleZ = 1.4f,
        )
        val center = Vec3f(item.x, item.y, item.z)

        cubeFaces(item).forEach { face ->
            val faceCenter = face.vertices.reduce(Vec3f::plus) * (1f / face.vertices.size)
            assertTrue("Cube face normal points inward", face.normal.dot(faceCenter - center) > 0f)
        }
    }

    @Test
    fun cubeFaceNormalsRemainOutwardWithReflectedScale() {
        listOf(Triple(-2.1f, 0.65f, 1.4f), Triple(2.1f, -0.65f, 1.4f)).forEach { (scaleX, scaleY, scaleZ) ->
            val item = SceneObject(
                name = "Cube",
                x = -0.8f,
                y = 1.1f,
                z = 0.4f,
                rotationX = -0.26f,
                rotationY = 0.41f,
                rotationZ = 0.17f,
                scaleX = scaleX,
                scaleY = scaleY,
                scaleZ = scaleZ,
            )
            val center = Vec3f(item.x, item.y, item.z)

            cubeFaces(item).forEach { face ->
                val faceCenter = face.vertices.reduce(Vec3f::plus) * (1f / face.vertices.size)
                assertTrue("Reflected cube face normal points inward", face.normal.dot(faceCenter - center) > 0f)
            }
        }
    }

    @Test
    fun orbitYawWrapsContinuouslyAcrossBothFullTurnBoundaries() {
        val pi = PI.toFloat()

        assertEquals(-pi, wrapOrbitYaw(pi), 0.00001f)
        assertEquals(0.25f, wrapOrbitYaw(4f * pi + 0.25f), 0.00001f)
        assertEquals(-0.25f, wrapOrbitYaw(-4f * pi - 0.25f), 0.00001f)
        assertTrue(wrapOrbitYaw(pi - 0.1f + 0.2f) < -pi + 0.11f)
        assertTrue(wrapOrbitYaw(-pi + 0.1f - 0.2f) > pi - 0.11f)
    }

    @Test
    fun horizontalOrbitDragMovesSceneInFingerDirection() {
        val before = makeOrbitCamera(0f, 0f, 1f, 0f, 0f, 0f)
        val visiblePoint = Vec3f(0f, 0f, 1f)
        val rightDrag = makeOrbitCamera(orbitYawAfterDrag(0f, 24f), 0f, 1f, 0f, 0f, 0f)
        val leftDrag = makeOrbitCamera(orbitYawAfterDrag(0f, -24f), 0f, 1f, 0f, 0f, 0f)
        val beforeX = (visiblePoint - before.eye).dot(before.right)

        assertTrue("Right drag should move the visible point right", (visiblePoint - rightDrag.eye).dot(rightDrag.right) > beforeX)
        assertTrue("Left drag should move the visible point left", (visiblePoint - leftDrag.eye).dot(leftDrag.right) < beforeX)
    }

    @Test
    fun verticalOrbitDragMovesSceneInFingerDirection() {
        val point = Vec3f(0f, 1f, 0f)
        val initialPitch = 0.5f
        val before = projectWorld(point, 400f, 300f, makeOrbitCamera(0f, initialPitch, 1f, 0f, 0f, 0f))!!.position.y
        val fingerDownPitch = orbitPitchAfterDrag(initialPitch, 40f)
        val fingerUpPitch = orbitPitchAfterDrag(initialPitch, -40f)
        val afterDown = projectWorld(point, 400f, 300f, makeOrbitCamera(0f, fingerDownPitch, 1f, 0f, 0f, 0f))!!.position.y
        val afterUp = projectWorld(point, 400f, 300f, makeOrbitCamera(0f, fingerUpPitch, 1f, 0f, 0f, 0f))!!.position.y

        assertTrue("A downward finger drag should move the scene downward", afterDown > before)
        assertTrue("An upward finger drag should move the scene upward", afterUp < before)
    }

    @Test
    fun largeUpwardOrbitDragCannotFlipCameraBelowHorizon() {
        val point = Vec3f(0f, 1f, 0f)
        val initialPitch = 0.72f
        val before = projectWorld(point, 400f, 300f, makeOrbitCamera(0f, initialPitch, 1f, 0f, 0f, 0f))!!.position.y
        val afterPitch = orbitPitchAfterDrag(initialPitch, -350f)
        val after = projectWorld(point, 400f, 300f, makeOrbitCamera(0f, afterPitch, 1f, 0f, 0f, 0f))!!.position.y

        assertEquals(0.12f, afterPitch, 0.0001f)
        assertTrue("A large upward drag must not flip the scene back down", after < before)
    }

    @Test
    fun orbitCameraPoseReconstructsNativeForwardAndUsesEditorScreenBasis() {
        listOf(-0.38f to 0.72f, 1.4f to -0.55f, -2.2f to 1.1f).forEach { (yaw, pitch) ->
            val orbit = makeOrbitCamera(yaw, pitch, 1.1f, 1.5f, -0.25f, 2f)
            val pose = orbit.toNativeCameraPose()
            val nativeForward = nativeCameraForward(pose.rotationX, pose.rotationY, pose.rotationZ)
            val editorRight = Vec3f(0f, 1f, 0f).cross(nativeForward).normalized()
            val runtimeRight = nativeForward.cross(Vec3f(0f, 1f, 0f)).normalized()

            assertVectorNear(orbit.forward, nativeForward)
            assertTrue("Editor basis must preserve orbit grid/gizmo right", editorRight.dot(orbit.right) > 0.999f)
            assertTrue("Runtime basis would mirror the editor viewport", runtimeRight.dot(orbit.right) < -0.999f)
            assertTrue(pose.editorViewBasis)
            assertEquals(orbit.target.x, pose.editorTargetX, 0.0001f)
            assertEquals(orbit.target.y, pose.editorTargetY, 0.0001f)
            assertEquals(orbit.target.z, pose.editorTargetZ, 0.0001f)
            assertEquals(orbit.distance, pose.editorDistance, 0.0001f)
        }
    }

    @Test
    fun closeAndFarOrbitZoomClampToFiniteDistances() {
        val close = makeOrbitCamera(0.4f, 1.35f, 100f, 0f, 0f, 0f)
        val far = makeOrbitCamera(-0.7f, -1.35f, 0.01f, 0f, 0f, 0f)

        assertEquals(2f, close.distance, 0f)
        assertEquals(50f, far.distance, 0f)
        assertTrue(close.eye.x.isFinite() && close.eye.y.isFinite() && close.eye.z.isFinite())
        assertTrue(far.eye.x.isFinite() && far.eye.y.isFinite() && far.eye.z.isFinite())
        assertTrue(close.forward.length() > 0.999f)
        assertTrue(far.forward.length() > 0.999f)
    }

    @Test
    fun viewportRaysRemainFiniteAndCenterOnTargetAtCloseZoomAndExtremePitch() {
        val width = 2800f
        val height = 1260f
        listOf(-1.35f, 1.35f).forEach { pitch ->
            val camera = makeOrbitCamera(1.1f, pitch, 5f, 1.2f, -0.4f, 2.1f)
            val centerRay = viewportRay(camera, Offset(width * 0.5f, height * 0.5f), width, height)!!
            val cornerRay = viewportRay(camera, Offset(width, height), width, height)!!

            assertVectorNear(camera.forward, centerRay.direction)
            assertTrue(centerRay.origin.x.isFinite() && centerRay.origin.y.isFinite() && centerRay.origin.z.isFinite())
            assertTrue(cornerRay.direction.x.isFinite() && cornerRay.direction.y.isFinite() && cornerRay.direction.z.isFinite())
            assertEquals(2f, (camera.target - centerRay.origin).length(), 0.0001f)
        }
    }

    @Test
    fun localAndWorldRotationComposeAroundDifferentAxes() {
        val item = SceneObject(name = "Cube", rotationZ = (PI / 2.0).toFloat())
        val quarterTurn = (PI / 2.0).toFloat()
        val dragAmount = quarterTurn * 1.5f
        val localRotated = applyAxisTransform(item, 0, dragAmount, TransformTool.ROTATE, AxisMode.LOCAL)
        val worldRotated = applyAxisTransform(item, 0, dragAmount, TransformTool.ROTATE, AxisMode.WORLD)

        assertVectorNear(Vec3f(0f, 1f, 0f), gizmoAxes(AxisMode.LOCAL, localRotated)[0])
        assertVectorNear(Vec3f(0f, 0f, 1f), gizmoAxes(AxisMode.LOCAL, worldRotated)[0])
        assertVectorNear(Vec3f(1f, 0f, 0f), gizmoAxes(AxisMode.WORLD, localRotated)[0])
        assertVectorNear(Vec3f(1f, 0f, 0f), gizmoAxes(AxisMode.WORLD, worldRotated)[0])
    }

    @Test
    fun scaleGizmoUsesObjectAxesAndUpdatesMatchingLocalComponent() {
        val item = SceneObject(
            name = "Cube",
            rotationZ = (PI / 2.0).toFloat(),
            scaleX = 1.25f,
            scaleY = 2f,
            scaleZ = 0.75f,
        )

        assertEquals(AxisMode.LOCAL, gizmoAxisModeFor(TransformTool.SCALE, AxisMode.WORLD))
        assertEquals(AxisMode.LOCAL, gizmoAxisModeFor(TransformTool.SCALE, AxisMode.LOCAL))
        assertEquals(AxisMode.WORLD, gizmoAxisModeFor(TransformTool.MOVE, AxisMode.WORLD))
        assertEquals(AxisMode.WORLD, gizmoAxisModeFor(TransformTool.ROTATE, AxisMode.WORLD))
        assertVectorNear(Vec3f(0f, 1f, 0f), gizmoAxes(gizmoAxisModeFor(TransformTool.SCALE, AxisMode.WORLD), item)[0])

        val worldModeScale = applyAxisTransform(item, 0, 1.5f, TransformTool.SCALE, AxisMode.WORLD)
        val localModeScale = applyAxisTransform(item, 0, 1.5f, TransformTool.SCALE, AxisMode.LOCAL)

        assertEquals(localModeScale, worldModeScale)
        assertEquals(2.25f, worldModeScale.scaleX, 0.0001f)
        assertEquals(item.scaleY, worldModeScale.scaleY, 0.0001f)
        assertEquals(item.scaleZ, worldModeScale.scaleZ, 0.0001f)
    }

    @Test
    fun gizmoAxisHitRejectsCenterAmbiguityAndNearlyEdgeOnHandles() {
        val center = Offset(100f, 100f)
        val xAxis = GizmoAxisHit(0, center, Offset(200f, 100f))
        val yAxis = GizmoAxisHit(1, center, Offset(100f, 200f))
        val shortAxis = GizmoAxisHit(2, center, Offset(104f, 100f))
        val nearHit = GizmoAxisHit(0, Offset(-100f, 2f), Offset(100f, 2f))
        val ambiguousHit = GizmoAxisHit(1, Offset(-100f, 6f), Offset(100f, 6f))
        val distinctHit = GizmoAxisHit(1, Offset(-100f, 8f), Offset(100f, 8f))

        assertEquals(null, chooseGizmoAxisHit(center, listOf(xAxis, yAxis), 24f, 12f, 5f))
        assertEquals(0, chooseGizmoAxisHit(Offset(170f, 100f), listOf(xAxis, yAxis), 24f, 12f, 5f)?.axis)
        assertEquals(null, chooseGizmoAxisHit(center, listOf(shortAxis), 24f, 12f, 5f))
        assertEquals(null, chooseGizmoAxisHit(Offset.Zero, listOf(nearHit, ambiguousHit), 24f, 12f, 5f))
        assertEquals(0, chooseGizmoAxisHit(Offset.Zero, listOf(nearHit, distinctHit), 24f, 12f, 5f)?.axis)
    }

    @Test
    fun rotationRingHitRejectsOverlappingAndNearlyEdgeOnRings() {
        val xHit = RotationRingHit(0, Vec3f(1f, 0f, 0f), Vec3f(0f, 1f, 0f))
        val yHit = RotationRingHit(1, Vec3f(0f, 1f, 0f), Vec3f(1f, 0f, 0f))
        val candidateX = RotationRingHitCandidate(xHit, 2f, 80f)
        val ambiguousY = RotationRingHitCandidate(yHit, 6f, 80f)
        val distinctY = RotationRingHitCandidate(yHit, 8f, 80f)

        assertEquals(null, chooseRotationRingHit(listOf(candidateX, ambiguousY), 22f, 22f, 4.4f))
        assertEquals(xHit, chooseRotationRingHit(listOf(candidateX, distinctY), 22f, 22f, 4.4f))
        assertEquals(null, chooseRotationRingHit(listOf(candidateX.copy(projectedMinorDiameter = 21f)), 22f, 22f, 4.4f))
        assertEquals(0f, projectedRingMinorDiameter(listOf(Offset(0f, 0f), Offset(20f, 0f), Offset(40f, 0f))), 0f)
    }

    @Test
    fun rotationRingAnglesFollowAxisHandednessAndWrapAtFullTurn() {
        val axis = Vec3f(0f, 1f, 0f)
        val start = Vec3f(1f, 0f, 0f)
        val positiveQuarter = Vec3f(0f, 0f, -1f)
        val negativeQuarter = Vec3f(0f, 0f, 1f)

        assertEquals((PI / 2.0).toFloat(), signedAngleAroundAxis(axis, start, positiveQuarter), 0.0001f)
        assertEquals((-PI / 2.0).toFloat(), signedAngleAroundAxis(axis, start, negativeQuarter), 0.0001f)
        assertEquals(0f, signedAngleAroundAxis(axis, start, start), 0.0001f)
    }

    @Test
    fun rotationAxisRayRejectsParallelAndBehindPlaneIntersections() {
        val center = Vec3f(0f, 0f, 0f)
        val axis = Vec3f(0f, 1f, 0f)

        assertEquals(null, rotationAxisRadial(ViewportRay(Vec3f(0f, 1f, 0f), Vec3f(1f, 0f, 0f)), center, axis))
        assertEquals(null, rotationAxisRadial(ViewportRay(Vec3f(0f, 1f, 0f), Vec3f(0f, 1f, 0f)), center, axis))
        assertVectorNear(Vec3f(1f, 0f, 0f), rotationAxisRadial(ViewportRay(Vec3f(1f, 2f, 0f), Vec3f(0f, -1f, 0f)), center, axis)!!)
    }

    @Test
    fun closedMeshRejectsFacesPointingAwayFromCamera() {
        val faces = cubeFaces(SceneObject(name = "Cube"))
        val cameraEye = Vec3f(0f, 0f, -5f)
        val nearFace = faces.single { face -> face.vertices.all { it.z == -0.5f } }
        val farFace = faces.single { face -> face.vertices.all { it.z == 0.5f } }

        assertTrue(isFrontFacing(nearFace, cameraEye))
        assertTrue(!isFrontFacing(farFace, cameraEye))
    }

    private fun nativeCameraForward(rotationX: Float, rotationY: Float, rotationZ: Float): Vec3f {
        val cx = cos(rotationX)
        val sx = sin(rotationX)
        val cy = cos(rotationY)
        val sy = sin(rotationY)
        val cz = cos(rotationZ)
        val sz = sin(rotationZ)
        val afterX = Vec3f(0f, sx, -cx)
        val afterY = Vec3f(afterX.x * cy + afterX.z * sy, afterX.y, -afterX.x * sy + afterX.z * cy)
        return Vec3f(afterY.x * cz - afterY.y * sz, afterY.x * sz + afterY.y * cz, afterY.z)
    }

    private fun assertVectorNear(expected: Vec3f, actual: Vec3f) {
        assertEquals(expected.x, actual.x, 0.0001f)
        assertEquals(expected.y, actual.y, 0.0001f)
        assertEquals(expected.z, actual.z, 0.0001f)
    }
}
