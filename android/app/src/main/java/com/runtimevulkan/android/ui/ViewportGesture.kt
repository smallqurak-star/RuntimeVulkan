package com.runtimevulkan.android.ui

import kotlin.math.tan

/** Keeps a gizmo hit from being reinterpreted as a transform after a multi-touch gesture. */
internal class GizmoGestureCapture(private val hitGizmoAtDown: Boolean) {
    private var multiTouchSeen = false

    fun shouldTransform(pointerCount: Int): Boolean {
        if (pointerCount > 1) multiTouchSeen = true
        return hitGizmoAtDown && !multiTouchSeen && pointerCount == 1
    }

    fun shouldOrbit(pointerCount: Int): Boolean {
        if (pointerCount > 1) multiTouchSeen = true
        return !hitGizmoAtDown || (!multiTouchSeen && pointerCount == 1)
    }
}

internal data class ViewportGestureFrame(
    val pointerCount: Int,
    val centroidX: Float = 0f,
    val centroidY: Float = 0f,
    val span: Float = 0f,
)

internal data class ViewportGestureMovement(
    val pointerCount: Int,
    val deltaX: Float,
    val deltaY: Float,
    val previousSpan: Float,
    val span: Float,
)

internal data class ViewportGestureUpdate(
    val pointerCountChanged: Boolean,
    val movement: ViewportGestureMovement?,
)

internal class ViewportGestureTracker {
    private var previousPointerCount = 0
    private var previousCentroidX = 0f
    private var previousCentroidY = 0f
    private var previousSpan = 0f

    fun update(frame: ViewportGestureFrame): ViewportGestureUpdate {
        val pointerCount = frame.pointerCount.coerceAtLeast(0)
        val changed = pointerCount != previousPointerCount
        if (pointerCount == 0) {
            reset()
            return ViewportGestureUpdate(changed, null)
        }
        if (changed) {
            rebaseline(frame, pointerCount)
            return ViewportGestureUpdate(true, null)
        }

        val movement = ViewportGestureMovement(
            pointerCount = pointerCount,
            deltaX = frame.centroidX - previousCentroidX,
            deltaY = frame.centroidY - previousCentroidY,
            previousSpan = previousSpan,
            span = frame.span,
        )
        rebaseline(frame, pointerCount)
        return ViewportGestureUpdate(false, movement)
    }

    private fun rebaseline(frame: ViewportGestureFrame, pointerCount: Int) {
        previousPointerCount = pointerCount
        previousCentroidX = frame.centroidX
        previousCentroidY = frame.centroidY
        previousSpan = frame.span
    }

    private fun reset() {
        previousPointerCount = 0
        previousCentroidX = 0f
        previousCentroidY = 0f
        previousSpan = 0f
    }
}

internal fun viewportPanTargetDelta(camera: OrbitCamera, deltaX: Float, deltaY: Float, viewportHeight: Float): Vec3f {
    if (!viewportHeight.isFinite() || viewportHeight <= 0f) return Vec3f(0f, 0f, 0f)
    val worldPerPixel = camera.distance * 2f * tan(camera.verticalFovRadians * 0.5f) / viewportHeight
    return camera.right * (-deltaX * worldPerPixel) + camera.up * (deltaY * worldPerPixel)
}

internal fun viewportZoomAfterPinch(zoom: Float, previousSpan: Float, span: Float): Float {
    if (previousSpan <= 1f || span <= 1f || !previousSpan.isFinite() || !span.isFinite()) return zoom
    return (zoom * span / previousSpan).coerceIn(0.2f, 5f)
}
