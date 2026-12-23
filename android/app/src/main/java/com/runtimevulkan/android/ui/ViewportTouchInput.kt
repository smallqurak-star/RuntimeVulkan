package com.runtimevulkan.android.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.runtimevulkan.android.model.AxisMode
import com.runtimevulkan.android.model.SceneDocument
import com.runtimevulkan.android.model.TransformTool
import kotlin.math.abs
import kotlin.math.sqrt

internal data class ViewportCameraState(
    val yaw: Float,
    val pitch: Float,
    val zoom: Float,
    val targetX: Float,
    val targetY: Float,
    val targetZ: Float,
) {
    fun orbitCamera() = makeOrbitCamera(yaw, pitch, zoom, targetX, targetY, targetZ)
}

@Composable
internal fun Modifier.viewportGestureInput(
    scene: SceneDocument,
    selectedId: String?,
    axisMode: AxisMode,
    tool: TransformTool,
    cameraState: ViewportCameraState,
    onCameraStateChange: (ViewportCameraState) -> Unit,
    onTransformStart: () -> Unit,
    onTransformEnd: () -> Unit,
    onTransform: (String, Int, Float) -> Unit,
): Modifier {
    val currentScene by rememberUpdatedState(scene)
    val currentSelectedId by rememberUpdatedState(selectedId)
    val currentAxisMode by rememberUpdatedState(gizmoAxisModeFor(tool, axisMode))
    val currentTool by rememberUpdatedState(tool)
    val currentCameraState by rememberUpdatedState(cameraState)
    val currentCameraStateChange by rememberUpdatedState(onCameraStateChange)
    val currentTransformStart by rememberUpdatedState(onTransformStart)
    val currentTransformEnd by rememberUpdatedState(onTransformEnd)
    val currentTransform by rememberUpdatedState(onTransform)
    val density = LocalDensity.current
    val gizmoHitRadius = with(density) { 24.dp.toPx() }
    val rotationHitRadius = with(density) { 22.dp.toPx() }

    return pointerInput(selectedId) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val sceneAtDown = currentScene
            val selectedAtDown = sceneAtDown.objects.firstOrNull { it.id == currentSelectedId }
            var activeCamera = currentCameraState
            val cameraAtDown = activeCamera.orbitCamera()
            val gizmoHit = selectedAtDown?.takeIf { currentTool != TransformTool.ROTATE }?.let {
                hitGizmoAxis(it, down.position, size.width.toFloat(), size.height.toFloat(), cameraAtDown, currentAxisMode, gizmoHitRadius)
            }
            val rotationHit = selectedAtDown?.takeIf { currentTool == TransformTool.ROTATE }?.let {
                hitRotationRing(it, down.position, size.width.toFloat(), size.height.toFloat(), cameraAtDown, currentAxisMode, rotationHitRadius)
            }
            val gizmoCapture = GizmoGestureCapture(gizmoHit != null || rotationHit != null)
            val gestureTracker = ViewportGestureTracker()
            gestureTracker.update(ViewportGestureFrame(1, down.position.x, down.position.y))
            var transformStarted = false
            var previousRotationRadial = rotationHit?.initialRadial
            try {
                do {
                    val event: PointerEvent = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    val transformGesture = gizmoCapture.shouldTransform(pressed.size)
                    if (pressed.isNotEmpty()) {
                        val centroid = Offset(
                            pressed.map { it.position.x }.average().toFloat(),
                            pressed.map { it.position.y }.average().toFloat(),
                        )
                        val span = pressed.map { change ->
                            val dx = change.position.x - centroid.x
                            val dy = change.position.y - centroid.y
                            sqrt(dx * dx + dy * dy)
                        }.average().toFloat() * 2f
                        val update = gestureTracker.update(
                            ViewportGestureFrame(pressed.size, centroid.x, centroid.y, span),
                        )
                        if (update.pointerCountChanged && transformStarted && pressed.size != 1) {
                            currentTransformEnd()
                            transformStarted = false
                        }
                        update.movement?.let { movement ->
                            val dx = movement.deltaX
                            val dy = movement.deltaY
                            if (pressed.size == 1) {
                                if (transformGesture && gizmoHit != null) {
                                    if (!transformStarted) {
                                        currentTransformStart()
                                        transformStarted = true
                                    }
                                    val axisScreenDirection = (gizmoHit.end - gizmoHit.start).safeNormalized()
                                    val handlePixelLength = (gizmoHit.end - gizmoHit.start).length()
                                    val projectedDelta = dx * axisScreenDirection.x + dy * axisScreenDirection.y
                                    val worldDelta = (projectedDelta / handlePixelLength * GIZMO_WORLD_LENGTH).coerceIn(-2f, 2f)
                                    currentTransform(selectedAtDown.id, gizmoHit.axis, worldDelta)
                                } else if (transformGesture && rotationHit != null) {
                                    if (!transformStarted) {
                                        currentTransformStart()
                                        transformStarted = true
                                    }
                                    val ray = viewportRay(cameraAtDown, pressed.first().position, size.width.toFloat(), size.height.toFloat())
                                    val radial = ray?.let { rotationAxisRadial(it, objectCenter(selectedAtDown), rotationHit.worldAxis) }
                                    val previous = previousRotationRadial
                                    if (radial != null && previous != null) {
                                        val angle = signedAngleAroundAxis(rotationHit.worldAxis, previous, radial)
                                        if (angle.isFinite() && abs(angle) > 1e-6f) {
                                            currentTransform(selectedAtDown.id, rotationHit.axis, angle * GIZMO_WORLD_LENGTH)
                                        }
                                        previousRotationRadial = radial
                                    }
                                } else if (gizmoCapture.shouldOrbit(pressed.size)) {
                                    activeCamera = activeCamera.copy(
                                        yaw = orbitYawAfterDrag(activeCamera.yaw, dx),
                                        pitch = orbitPitchAfterDrag(activeCamera.pitch, dy),
                                    )
                                    currentCameraStateChange(activeCamera)
                                }
                            } else {
                                val camera = activeCamera.orbitCamera()
                                val pan = viewportPanTargetDelta(camera, dx, dy, size.height.toFloat())
                                activeCamera = activeCamera.copy(
                                    targetX = activeCamera.targetX + pan.x,
                                    targetY = activeCamera.targetY + pan.y,
                                    targetZ = activeCamera.targetZ + pan.z,
                                    zoom = viewportZoomAfterPinch(activeCamera.zoom, movement.previousSpan, movement.span),
                                )
                                currentCameraStateChange(activeCamera)
                            }
                        }
                        event.changes.forEach { it.consume() }
                    } else {
                        gestureTracker.update(ViewportGestureFrame(pointerCount = 0))
                    }
                } while (event.changes.any { it.pressed })
            } finally {
                if (transformStarted) currentTransformEnd()
            }
        }
    }
}

@Composable
internal fun Modifier.viewportObjectTapInput(
    scene: SceneDocument,
    cameraState: ViewportCameraState,
    onSelect: (String) -> Unit,
): Modifier {
    val currentScene by rememberUpdatedState(scene)
    val currentCameraState by rememberUpdatedState(cameraState)
    val currentOnSelect by rememberUpdatedState(onSelect)

    return pointerInput(Unit) {
        detectTapGestures { point ->
            val camera = currentCameraState.orbitCamera()
            val ray = viewportRay(camera, point, size.width.toFloat(), size.height.toFloat())
            pickViewportObject(currentScene.objects, ray)?.let(currentOnSelect)
        }
    }
}
