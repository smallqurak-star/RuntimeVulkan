package com.runtimevulkan.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.runtimevulkan.android.model.AxisMode
import com.runtimevulkan.android.model.SceneDocument
import com.runtimevulkan.android.model.SceneObject
import com.runtimevulkan.android.model.TransformTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ViewportTouchInputUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun verticalDragMovesProjectedSceneAlongFingerDirection() {
        val initial = ViewportCameraState(0f, 0.5f, 1f, 0f, 0f, 0f)
        var currentCamera = initial
        composeRule.setContent {
            var camera by remember { mutableStateOf(initial) }
            currentCamera = camera
            Box(
                Modifier
                    .size(width = 360.dp, height = 240.dp)
                    .testTag("viewport-touch")
                    .viewportGestureInput(
                        scene = SceneDocument(),
                        selectedId = null,
                        axisMode = AxisMode.WORLD,
                        tool = TransformTool.MOVE,
                        cameraState = camera,
                        onCameraStateChange = { camera = it },
                        onTransformStart = {},
                        onTransformEnd = {},
                        onTransform = { _, _, _ -> },
                    ),
            )
        }
        val viewportSize = composeRule.onNodeWithTag("viewport-touch").fetchSemanticsNode().size
        val point = Vec3f(0f, 1f, 0f)
        val beforeY = projectWorld(point, viewportSize.width.toFloat(), viewportSize.height.toFloat(), initial.orbitCamera())!!.position.y

        composeRule.onNodeWithTag("viewport-touch").performTouchInput {
            swipe(
                start = Offset(viewportSize.width / 2f, viewportSize.height / 2f),
                end = Offset(viewportSize.width / 2f, viewportSize.height / 2f + 52f),
                durationMillis = 180,
            )
        }

        composeRule.runOnIdle {
            val afterY = projectWorld(point, viewportSize.width.toFloat(), viewportSize.height.toFloat(), currentCamera.orbitCamera())!!.position.y
            assertTrue("Downward drag must raise camera pitch", currentCamera.pitch > initial.pitch)
            assertTrue("The visible scene point must move down with the finger", afterY > beforeY)
            assertEquals(initial.yaw, currentCamera.yaw, 0f)
        }
    }

    @Test
    fun twoFingerGesturePansAndPinchesWithoutChangingOrbit() {
        val initial = ViewportCameraState(0f, 0.5f, 1f, 0f, 0f, 0f)
        lateinit var currentCamera: ViewportCameraState
        composeRule.setContent {
            var camera by remember { mutableStateOf(initial) }
            currentCamera = camera
            Box(
                Modifier
                    .size(width = 360.dp, height = 240.dp)
                    .testTag("viewport-touch")
                    .viewportGestureInput(
                        scene = SceneDocument(),
                        selectedId = null,
                        axisMode = AxisMode.WORLD,
                        tool = TransformTool.MOVE,
                        cameraState = camera,
                        onCameraStateChange = { camera = it },
                        onTransformStart = {},
                        onTransformEnd = {},
                        onTransform = { _, _, _ -> },
                    ),
            )
        }

        composeRule.onNodeWithTag("viewport-touch").performTouchInput {
            down(0, Offset(100f, 100f))
            down(1, Offset(200f, 100f))
            moveTo(0, Offset(80f, 120f))
            moveTo(1, Offset(240f, 120f))
            move()
            up(1)
            up(0)
        }

        composeRule.runOnIdle {
            assertEquals("Two fingers must not orbit yaw", initial.yaw, currentCamera.yaw, 0f)
            assertEquals("Two fingers must not orbit pitch", initial.pitch, currentCamera.pitch, 0f)
            assertTrue("Widening fingers should zoom in", currentCamera.zoom > initial.zoom)
            assertTrue("Rightward two-finger motion should pan scene right", currentCamera.targetX < initial.targetX)
            assertTrue("Downward two-finger motion should pan scene down", currentCamera.targetY > initial.targetY)
        }
    }

    @Test
    fun horizontalDragMovesProjectedSceneAlongFingerDirection() {
        val initial = ViewportCameraState(0f, 0.5f, 1f, 0f, 0f, 0f)
        var currentCamera = initial
        composeRule.setContent {
            var camera by remember { mutableStateOf(initial) }
            currentCamera = camera
            Box(
                Modifier
                    .size(width = 360.dp, height = 240.dp)
                    .testTag("viewport-touch")
                    .viewportGestureInput(
                        scene = SceneDocument(),
                        selectedId = null,
                        axisMode = AxisMode.WORLD,
                        tool = TransformTool.MOVE,
                        cameraState = camera,
                        onCameraStateChange = { camera = it },
                        onTransformStart = {},
                        onTransformEnd = {},
                        onTransform = { _, _, _ -> },
                    ),
            )
        }
        val viewportSize = composeRule.onNodeWithTag("viewport-touch").fetchSemanticsNode().size
        val point = Vec3f(0f, 0f, 1f)
        val beforeX = projectWorld(point, viewportSize.width.toFloat(), viewportSize.height.toFloat(), initial.orbitCamera())!!.position.x

        composeRule.onNodeWithTag("viewport-touch").performTouchInput {
            swipe(
                start = Offset(viewportSize.width / 2f, viewportSize.height / 2f),
                end = Offset(viewportSize.width / 2f + 52f, viewportSize.height / 2f),
                durationMillis = 180,
            )
        }

        composeRule.runOnIdle {
            val afterX = projectWorld(point, viewportSize.width.toFloat(), viewportSize.height.toFloat(), currentCamera.orbitCamera())!!.position.x
            assertTrue("Rightward drag must advance orbit yaw", currentCamera.yaw > initial.yaw)
            assertTrue("The visible scene point must move right with the finger", afterX > beforeX)
        }
    }

    @Test
    fun pointerCountChangesRebaselineBeforeSingleFingerOrbitResumes() {
        val initial = ViewportCameraState(0f, 0.5f, 1f, 0f, 0f, 0f)
        var currentCamera = initial
        composeRule.setContent {
            var camera by remember { mutableStateOf(initial) }
            currentCamera = camera
            Box(
                Modifier
                    .size(width = 360.dp, height = 240.dp)
                    .testTag("viewport-touch")
                    .viewportGestureInput(
                        scene = SceneDocument(),
                        selectedId = null,
                        axisMode = AxisMode.WORLD,
                        tool = TransformTool.MOVE,
                        cameraState = camera,
                        onCameraStateChange = { camera = it },
                        onTransformStart = {},
                        onTransformEnd = {},
                        onTransform = { _, _, _ -> },
                    ),
            )
        }

        composeRule.onNodeWithTag("viewport-touch").performTouchInput {
            down(0, Offset(100f, 100f))
            moveTo(0, Offset(110f, 100f))
            down(1, Offset(210f, 100f))
            moveTo(0, Offset(120f, 110f))
            moveTo(1, Offset(230f, 110f))
            up(1)
            moveTo(0, Offset(130f, 110f))
            up(0)
        }

        composeRule.runOnIdle {
            assertEquals("Only the two intentional single-pointer deltas orbit", 20f * 0.008f, currentCamera.yaw, 0.001f)
            assertEquals("Pointer-count transitions must not tilt the camera", initial.pitch, currentCamera.pitch, 0f)
            assertTrue("The two-finger segment still pans the scene", currentCamera.targetX < initial.targetX)
        }
    }

    @Test
    fun objectTapUsesCameraAfterOrbitStateChanges() {
        val first = SceneObject(name = "First", primitive = 0)
        val second = SceneObject(name = "Second", x = 3f, primitive = 0)
        val scene = SceneDocument(listOf(first, second))
        val initial = ViewportCameraState(0f, 0.5f, 1f, 0f, 0f, 0f)
        lateinit var updateCamera: (ViewportCameraState) -> Unit
        var selectedId: String? = null

        composeRule.setContent {
            var camera by remember { mutableStateOf(initial) }
            updateCamera = { camera = it }
            Box(
                Modifier
                    .size(width = 360.dp, height = 240.dp)
                    .testTag("viewport-tap")
                    .viewportObjectTapInput(scene, camera) { selectedId = it },
            )
        }

        val viewport = composeRule.onNodeWithTag("viewport-tap").fetchSemanticsNode().size
        val center = Offset(viewport.width / 2f, viewport.height / 2f)
        composeRule.onNodeWithTag("viewport-tap").performTouchInput { click(center) }
        composeRule.runOnIdle { assertEquals(first.id, selectedId) }

        composeRule.runOnIdle { updateCamera(initial.copy(targetX = second.x)) }
        composeRule.onNodeWithTag("viewport-tap").performTouchInput { click(center) }
        composeRule.runOnIdle { assertEquals(second.id, selectedId) }
    }

    @Test
    fun gizmoDragContinuesAcrossSceneUpdatesAndCommitsOnce() {
        val item = SceneObject(name = "Cube")
        val initialScene = SceneDocument(listOf(item))
        val camera = ViewportCameraState(0f, 0.6f, 1f, 0f, 0f, 0f)
        var currentCamera = camera
        var starts = 0
        var ends = 0
        var transformCount = 0
        lateinit var currentScene: SceneDocument

        composeRule.setContent {
            var scene by remember { mutableStateOf(initialScene) }
            currentScene = scene
            Box(
                Modifier
                    .size(width = 360.dp, height = 240.dp)
                    .testTag("viewport-gizmo")
                    .viewportGestureInput(
                        scene = scene,
                        selectedId = item.id,
                        axisMode = AxisMode.WORLD,
                        tool = TransformTool.MOVE,
                        cameraState = camera,
                        onCameraStateChange = { currentCamera = it },
                        onTransformStart = { starts++ },
                        onTransformEnd = { ends++ },
                        onTransform = { id, axis, amount ->
                            transformCount++
                            scene = SceneDocument(scene.objects.map {
                                if (it.id == id) applyAxisTransform(it, axis, amount, TransformTool.MOVE, AxisMode.WORLD) else it
                            })
                        },
                    ),
            )
        }

        val viewport = composeRule.onNodeWithTag("viewport-gizmo").fetchSemanticsNode().size
        val width = viewport.width.toFloat()
        val height = viewport.height.toFloat()
        val orbit = camera.orbitCamera()
        val start = projectWorld(Vec3f(item.x, item.y, item.z), width, height, orbit)!!.position
        val end = projectWorld(Vec3f(GIZMO_WORLD_LENGTH, item.y, item.z), width, height, orbit)!!.position
        val hitPoint = start + (end - start) * 0.78f
        val density = composeRule.activity.resources.displayMetrics.density
        assertEquals(0, hitGizmoAxis(item, hitPoint, width, height, orbit, AxisMode.WORLD, 24f * density)?.axis)

        composeRule.onNodeWithTag("viewport-gizmo").performTouchInput {
            down(hitPoint)
            moveTo(hitPoint + Offset(14f * density, 0f), 100)
            moveTo(hitPoint + Offset(28f * density, 0f), 100)
            up()
        }

        composeRule.runOnIdle {
            assertEquals(1, starts)
            assertEquals("The transform transaction must close exactly once", 1, ends)
            assertTrue("Scene updates must not cancel the active gizmo drag", transformCount >= 2)
            assertTrue(currentScene.objects.single().x > item.x)
        }
    }

    @Test
    fun rotateRingDragUpdatesOnlyTheHitAxisAndCommitsOnce() {
        val item = SceneObject(name = "Cube")
        val initialScene = SceneDocument(listOf(item))
        val camera = ViewportCameraState(0.7f, 0.6f, 4f, 0f, 0f, 0f)
        var currentCamera = camera
        var starts = 0
        var ends = 0
        var transformCount = 0
        val transformedAxes = mutableListOf<Int>()
        lateinit var currentScene: SceneDocument

        composeRule.setContent {
            var scene by remember { mutableStateOf(initialScene) }
            currentScene = scene
            Box(
                Modifier
                    .size(width = 360.dp, height = 240.dp)
                    .testTag("viewport-rotate")
                    .viewportGestureInput(
                        scene = scene,
                        selectedId = item.id,
                        axisMode = AxisMode.WORLD,
                        tool = TransformTool.ROTATE,
                        cameraState = camera,
                        onCameraStateChange = { currentCamera = it },
                        onTransformStart = { starts++ },
                        onTransformEnd = { ends++ },
                        onTransform = { id, axis, amount ->
                            transformCount++
                            transformedAxes += axis
                            scene = SceneDocument(scene.objects.map {
                                if (it.id == id) applyAxisTransform(it, axis, amount, TransformTool.ROTATE, AxisMode.WORLD) else it
                            })
                        },
                    ),
            )
        }

        val viewport = composeRule.onNodeWithTag("viewport-rotate").fetchSemanticsNode().size
        val width = viewport.width.toFloat()
        val height = viewport.height.toFloat()
        val orbit = camera.orbitCamera()
        val density = composeRule.activity.resources.displayMetrics.density
        val axis = Vec3f(1f, 0f, 0f)
        val projectedRing = rotationRingWorldPoints(objectCenter(item), axis).mapNotNull {
            projectWorld(it, width, height, orbit)?.position
        }
        val hitRadius = 22f * density
        val startIndex = projectedRing.indices.firstOrNull { index ->
            hitRotationRing(item, projectedRing[index], width, height, orbit, AxisMode.WORLD, hitRadius)?.axis == 0
        } ?: error("Expected a visible, unambiguous X rotation ring hit")
        val hitPoint = projectedRing[startIndex]
        val dragPoint = projectedRing[(startIndex + 4) % projectedRing.size]
        assertTrue((dragPoint - hitPoint).length() > hitRadius)

        composeRule.onNodeWithTag("viewport-rotate").performTouchInput {
            down(hitPoint)
            moveTo(dragPoint, 160)
            up()
        }

        composeRule.runOnIdle {
            val rotated = currentScene.objects.single()
            assertEquals(1, starts)
            assertEquals("Rotation transaction must close exactly once", 1, ends)
            assertTrue("Dragging the ring must apply a rotation", transformCount > 0)
            assertTrue(transformedAxes.all { it == 0 })
            assertTrue("The hit X ring must update rotationX", rotated.rotationX != item.rotationX)
            assertEquals(item.rotationY, rotated.rotationY, 0.001f)
            assertEquals(item.rotationZ, rotated.rotationZ, 0.001f)
            assertEquals(camera, currentCamera)
        }
    }

    @Test
    fun scaleAxisDragUpdatesOnlyTheLocalScaleAxisAndCommitsOnce() {
        val item = SceneObject(name = "Cube")
        val initialScene = SceneDocument(listOf(item))
        val camera = ViewportCameraState(0f, 0.6f, 1f, 0f, 0f, 0f)
        var currentCamera = camera
        var starts = 0
        var ends = 0
        var transformCount = 0
        val transformedAxes = mutableListOf<Int>()
        lateinit var currentScene: SceneDocument

        composeRule.setContent {
            var scene by remember { mutableStateOf(initialScene) }
            currentScene = scene
            Box(
                Modifier
                    .size(width = 360.dp, height = 240.dp)
                    .testTag("viewport-scale")
                    .viewportGestureInput(
                        scene = scene,
                        selectedId = item.id,
                        axisMode = AxisMode.WORLD,
                        tool = TransformTool.SCALE,
                        cameraState = camera,
                        onCameraStateChange = { currentCamera = it },
                        onTransformStart = { starts++ },
                        onTransformEnd = { ends++ },
                        onTransform = { id, axis, amount ->
                            transformCount++
                            transformedAxes += axis
                            scene = SceneDocument(scene.objects.map {
                                if (it.id == id) applyAxisTransform(it, axis, amount, TransformTool.SCALE, AxisMode.LOCAL) else it
                            })
                        },
                    ),
            )
        }

        val viewport = composeRule.onNodeWithTag("viewport-scale").fetchSemanticsNode().size
        val width = viewport.width.toFloat()
        val height = viewport.height.toFloat()
        val orbit = camera.orbitCamera()
        val center = projectWorld(objectCenter(item), width, height, orbit)!!.position
        val xEnd = projectWorld(objectCenter(item) + Vec3f(GIZMO_WORLD_LENGTH, 0f, 0f), width, height, orbit)!!.position
        val axisDirection = (xEnd - center).safeNormalized()
        val hitPoint = center + (xEnd - center) * 0.78f
        val density = composeRule.activity.resources.displayMetrics.density
        assertEquals(0, hitGizmoAxis(item, hitPoint, width, height, orbit, AxisMode.LOCAL, 24f * density)?.axis)

        composeRule.onNodeWithTag("viewport-scale").performTouchInput {
            down(hitPoint)
            moveTo(hitPoint + axisDirection * (14f * density), 100)
            moveTo(hitPoint + axisDirection * (28f * density), 100)
            up()
        }

        composeRule.runOnIdle {
            val scaled = currentScene.objects.single()
            assertEquals(1, starts)
            assertEquals("Scale transaction must close exactly once", 1, ends)
            assertTrue("Scene updates must not cancel the scale drag", transformCount >= 2)
            assertTrue(transformedAxes.all { it == 0 })
            assertTrue("Dragging the X handle must update local scaleX", scaled.scaleX > item.scaleX)
            assertEquals(item.scaleY, scaled.scaleY, 0.001f)
            assertEquals(item.scaleZ, scaled.scaleZ, 0.001f)
            assertEquals("Scale drag must not orbit the camera", camera, currentCamera)
        }
    }

    @Test
    fun changingSelectionCancelsGizmoDragAndClosesTransactionOnce() {
        val item = SceneObject(name = "Cube")
        val other = SceneObject(name = "Other", x = 3f)
        val initialScene = SceneDocument(listOf(item, other))
        val camera = ViewportCameraState(0f, 0.6f, 1f, 0f, 0f, 0f)
        var starts = 0
        var ends = 0
        var transformCount = 0
        val transformedIds = mutableListOf<String>()
        lateinit var currentScene: SceneDocument
        lateinit var currentSelectedId: String
        lateinit var selectObject: (String) -> Unit

        composeRule.setContent {
            var scene by remember { mutableStateOf(initialScene) }
            var selectedId by remember { mutableStateOf(item.id) }
            currentScene = scene
            currentSelectedId = selectedId
            selectObject = { selectedId = it }
            Box(
                Modifier
                    .size(width = 360.dp, height = 240.dp)
                    .testTag("viewport-gizmo-cancel")
                    .viewportGestureInput(
                        scene = scene,
                        selectedId = selectedId,
                        axisMode = AxisMode.WORLD,
                        tool = TransformTool.MOVE,
                        cameraState = camera,
                        onCameraStateChange = {},
                        onTransformStart = { starts++ },
                        onTransformEnd = { ends++ },
                        onTransform = { id, axis, amount ->
                            transformCount++
                            transformedIds += id
                            scene = SceneDocument(scene.objects.map {
                                if (it.id == id) applyAxisTransform(it, axis, amount, TransformTool.MOVE, AxisMode.WORLD) else it
                            })
                        },
                    ),
            )
        }

        val viewport = composeRule.onNodeWithTag("viewport-gizmo-cancel").fetchSemanticsNode().size
        val cameraMatrix = camera.orbitCamera()
        val start = projectWorld(Vec3f(item.x, item.y, item.z), viewport.width.toFloat(), viewport.height.toFloat(), cameraMatrix)!!.position
        val end = projectWorld(Vec3f(GIZMO_WORLD_LENGTH, item.y, item.z), viewport.width.toFloat(), viewport.height.toFloat(), cameraMatrix)!!.position
        val hitPoint = start + (end - start) * 0.78f
        val density = composeRule.activity.resources.displayMetrics.density

        val viewportNode = composeRule.onNodeWithTag("viewport-gizmo-cancel")
        viewportNode.performTouchInput {
            down(hitPoint)
            moveTo(hitPoint + Offset(14f * density, 0f), 100)
        }
        composeRule.runOnIdle {
            assertEquals(1, starts)
            selectObject(other.id)
        }
        composeRule.waitForIdle()
        viewportNode.performTouchInput {
            moveTo(hitPoint + Offset(28f * density, 0f), 100)
            up()
        }

        composeRule.runOnIdle {
            assertEquals(other.id, currentSelectedId)
            assertEquals(1, starts)
            assertEquals("Selection cancellation must close the transaction exactly once", 1, ends)
            assertEquals("The cancelled drag must not process later pointer movement", 1, transformCount)
            assertEquals(listOf(item.id), transformedIds)
            assertTrue(currentScene.objects.first { it.id == item.id }.x > item.x)
        }
    }
}
