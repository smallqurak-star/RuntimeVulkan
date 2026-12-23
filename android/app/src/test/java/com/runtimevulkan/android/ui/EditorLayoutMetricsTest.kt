package com.runtimevulkan.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class EditorLayoutMetricsTest {
    @Test
    fun sidebarBreakpointsKeepPanelsAvailableOnLandscapePhoneWidths() {
        assertEquals(0f, editorSidebarWidthDp(699f), 0f)
        assertEquals(150f, editorSidebarWidthDp(800f), 0f)
        assertEquals(190f, editorSidebarWidthDp(900f), 0f)
        assertEquals(235f, editorSidebarWidthDp(1280f), 0f)
    }

    @Test
    fun fullDockPreservesToolbarAndWorkspaceForLayoutControls() {
        val windowHeight = 360f
        val dockHeight = editorMaxBottomDockHeightDp(windowHeight)
        val workspaceHeight = windowHeight - EDITOR_TOOLBAR_HEIGHT_DP - dockHeight

        assertEquals(172f, dockHeight, 0f)
        assertEquals(EDITOR_MIN_WORKSPACE_HEIGHT_DP, workspaceHeight, 0f)
    }

    @Test
    fun narrowInspectorUsesStackedTransformFields() {
        assertEquals(true, editorUsesStackedAxisFields(219f))
        assertEquals(false, editorUsesStackedAxisFields(280f))
    }

    @Test
    fun bottomDockHasCollapsedPeekHalfAndFullViewportHeights() {
        assertEquals(34f, editorBottomDockHeightDp(0, 280f), 0f)
        assertEquals(106f, editorBottomDockHeightDp(1, 280f), 0f)
        assertEquals(140f, editorBottomDockHeightDp(2, 280f), 0f)
        assertEquals(280f, editorBottomDockHeightDp(3, 280f), 0f)
    }

    @Test
    fun bottomDockDragAdvancesOneBoundedLevel() {
        assertEquals(1, editorBottomDockLevelAfterDrag(0, -25f))
        assertEquals(3, editorBottomDockLevelAfterDrag(3, -60f))
        assertEquals(1, editorBottomDockLevelAfterDrag(2, 25f))
        assertEquals(0, editorBottomDockLevelAfterDrag(0, 70f))
        assertEquals(2, editorBottomDockLevelAfterDrag(2, 24f))
    }
}
