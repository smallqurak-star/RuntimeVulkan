package com.runtimevulkan.android.ui

internal const val EDITOR_TOOLBAR_HEIGHT_DP = 44f
internal const val EDITOR_MIN_WORKSPACE_HEIGHT_DP = 144f

internal fun editorSidebarWidthDp(viewportWidthDp: Float): Float = when {
    viewportWidthDp >= 1200f -> 235f
    viewportWidthDp >= 850f -> 190f
    viewportWidthDp >= 700f -> 150f
    else -> 0f
}

internal fun editorMaxBottomDockHeightDp(windowHeightDp: Float): Float =
    (windowHeightDp - EDITOR_TOOLBAR_HEIGHT_DP - EDITOR_MIN_WORKSPACE_HEIGHT_DP).coerceAtLeast(34f)

internal fun editorUsesStackedAxisFields(panelWidthDp: Float): Boolean = panelWidthDp < 260f

internal fun editorBottomDockHeightDp(level: Int, availableHeightDp: Float): Float {
    val maxHeight = availableHeightDp.coerceAtLeast(100f)
    return when (level.coerceIn(0, 3)) {
        0 -> 34f.coerceAtMost(maxHeight)
        1 -> 106f.coerceAtMost(maxHeight)
        2 -> maxHeight * 0.5f
        else -> maxHeight
    }
}

internal fun editorBottomDockLevelAfterDrag(level: Int, totalDragY: Float): Int = when {
    totalDragY < -24f -> (level + 1).coerceAtMost(3)
    totalDragY > 24f -> (level - 1).coerceAtLeast(0)
    else -> level.coerceIn(0, 3)
}
