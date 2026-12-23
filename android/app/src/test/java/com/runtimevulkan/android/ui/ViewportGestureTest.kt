package com.runtimevulkan.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportGestureTest {
    @Test
    fun capturedGizmoDragRemainsATransformWhileSinglePointerStaysDown() {
        val capture = GizmoGestureCapture(hitGizmoAtDown = true)

        assertTrue(capture.shouldTransform(1))
        assertTrue(capture.shouldTransform(1))
        assertFalse(capture.shouldTransform(0))
    }

    @Test
    fun multiTouchNeverFallsBackIntoGizmoTransformWhenPointerCountDrops() {
        val capture = GizmoGestureCapture(hitGizmoAtDown = true)

        assertTrue(capture.shouldTransform(1))
        assertFalse(capture.shouldTransform(2))
        assertFalse(capture.shouldTransform(1))
        assertFalse("A captured gizmo gesture must not become camera orbit after pointer removal", capture.shouldOrbit(1))
    }

    @Test
    fun cameraGestureDoesNotBecomeGizmoTransformWhenPointersChange() {
        val capture = GizmoGestureCapture(hitGizmoAtDown = false)

        assertFalse(capture.shouldTransform(1))
        assertFalse(capture.shouldTransform(2))
        assertFalse(capture.shouldTransform(1))
        assertTrue("A gesture that began away from a gizmo remains an orbit gesture", capture.shouldOrbit(1))
    }

    @Test
    fun pointerCountTransitionsRebaselineWithoutApplyingTransitionDelta() {
        val tracker = ViewportGestureTracker()

        assertTrue(tracker.update(ViewportGestureFrame(1, 100f, 100f)).pointerCountChanged)
        assertEquals(10f, tracker.update(ViewportGestureFrame(1, 110f, 104f)).movement!!.deltaX, 0f)
        val addedPointer = tracker.update(ViewportGestureFrame(2, 500f, 400f, 80f))
        assertTrue(addedPointer.pointerCountChanged)
        assertNull(addedPointer.movement)
        val twoFingerMove = tracker.update(ViewportGestureFrame(2, 504f, 397f, 92f)).movement!!
        assertEquals(4f, twoFingerMove.deltaX, 0f)
        assertEquals(-3f, twoFingerMove.deltaY, 0f)
        assertEquals(80f, twoFingerMove.previousSpan, 0f)

        val removedPointer = tracker.update(ViewportGestureFrame(1, 20f, 30f))
        assertTrue(removedPointer.pointerCountChanged)
        assertNull(removedPointer.movement)
        val resumedSingleMove = tracker.update(ViewportGestureFrame(1, 22f, 31f)).movement!!
        assertEquals(2f, resumedSingleMove.deltaX, 0f)
        assertEquals(1f, resumedSingleMove.deltaY, 0f)
    }

    @Test
    fun twoFingerPanMovesSceneWithFingerAndHandlesInvalidViewport() {
        val camera = makeOrbitCamera(0f, 0f, 1f, 0f, 0f, 0f)
        val rightAndDown = viewportPanTargetDelta(camera, deltaX = 20f, deltaY = 20f, viewportHeight = 1000f)

        assertTrue("Rightward finger movement should shift the camera target left", rightAndDown.x < 0f)
        assertTrue("Downward finger movement should shift the camera target upward", rightAndDown.y > 0f)
        assertEquals(Vec3f(0f, 0f, 0f), viewportPanTargetDelta(camera, 20f, 20f, 0f))
    }

    @Test
    fun pinchZoomMovesInExpectedDirectionAndClampsAtBothLimits() {
        assertTrue(viewportZoomAfterPinch(1f, 100f, 150f) > 1f)
        assertTrue(viewportZoomAfterPinch(1f, 150f, 100f) < 1f)
        assertEquals(5f, viewportZoomAfterPinch(4f, 100f, 200f), 0f)
        assertEquals(0.2f, viewportZoomAfterPinch(0.4f, 200f, 100f), 0f)
        assertEquals(1f, viewportZoomAfterPinch(1f, 1f, 50f), 0f)
    }
}
