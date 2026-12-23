package com.runtimevulkan.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.runtimevulkan.android.model.EditorPanel
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.runtimevulkan.android.model.AxisMode
import com.runtimevulkan.android.model.GameAspectMode
import com.runtimevulkan.android.model.ProjectMode
import com.runtimevulkan.android.model.ProjectRecord
import com.runtimevulkan.android.model.ProjectTemplate
import com.runtimevulkan.android.model.SceneDocument
import com.runtimevulkan.android.model.SceneAudioEmitter
import com.runtimevulkan.android.model.SceneObject
import com.runtimevulkan.android.model.TransformTool
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EditorLayoutUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun layoutSelectorChangesBetweenAllThreeLayouts() {
        composeRule.setContent {
            MaterialTheme {
                var layout by remember { mutableStateOf(com.runtimevulkan.android.model.EditorLayout.A) }
                Box(Modifier.size(width = 180.dp, height = 240.dp)) {
                    Row(Modifier.fillMaxSize()) {
                        LayoutSelector(layout, onChange = { layout = it })
                        Text("Selected ${layout.name}")
                    }
                }
            }
        }

        composeRule.onNodeWithText("B").performClick()
        composeRule.onNodeWithText("Selected B").assertIsDisplayed()
        composeRule.onNodeWithText("C").performClick()
        composeRule.onNodeWithText("Selected C").assertIsDisplayed()
        composeRule.onNodeWithText("A").performClick()
        composeRule.onNodeWithText("Selected A").assertIsDisplayed()
    }

    @Test
    fun narrowInspectorShowsStackedTransformAxesInOrder() {
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.size(width = 220.dp, height = 360.dp)) {
                    VectorProperty("Position", 1f, 2f, 3f) { _, _, _ -> }
                }
            }
        }

        val x = composeRule.onNodeWithText("1.0").assertIsDisplayed().getUnclippedBoundsInRoot()
        val y = composeRule.onNodeWithText("2.0").assertIsDisplayed().getUnclippedBoundsInRoot()
        val z = composeRule.onNodeWithText("3.0").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(x.bottom < y.top)
        assertTrue(y.bottom < z.top)
    }

    @Test
    fun wideInspectorShowsTransformAxesOnOneRowInOrder() {
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.size(width = 320.dp, height = 100.dp)) {
                    VectorProperty("Position", 1f, 2f, 3f) { _, _, _ -> }
                }
            }
        }

        val x = composeRule.onNodeWithText("1.0").assertIsDisplayed().getUnclippedBoundsInRoot()
        val y = composeRule.onNodeWithText("2.0").assertIsDisplayed().getUnclippedBoundsInRoot()
        val z = composeRule.onNodeWithText("3.0").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(x.right < y.left)
        assertTrue(y.right < z.left)
        assertTrue(x.top == y.top && y.top == z.top)
    }

    @Test
    fun scaleLocksAxisControlToLocalAndMoveRestoresStoredWorldMode() {
        val project = ProjectRecord(
            id = "toolbar-test",
            name = "Toolbar test",
            packageId = "com.runtimevulkan.toolbar_test",
            mode = ProjectMode.ANDROID_ONLY,
            template = ProjectTemplate.BLANK,
            createdAt = 0L,
            modifiedAt = 0L,
            rootPath = "/test",
            aspectMode = GameAspectMode.DEVICE_FILL,
        )
        composeRule.setContent {
            MaterialTheme {
                var tool by remember { mutableStateOf(TransformTool.SCALE) }
                var storedAxisMode by remember { mutableStateOf(AxisMode.WORLD) }
                EditorToolbar(
                    project = project,
                    dirty = false,
                    canUndo = false,
                    canRedo = false,
                    tool = tool,
                    axisMode = gizmoAxisModeFor(tool, storedAxisMode),
                    axisModeEnabled = tool != TransformTool.SCALE,
                    onBack = {},
                    onTool = { tool = it },
                    onAxisToggle = {
                        storedAxisMode = if (storedAxisMode == AxisMode.WORLD) AxisMode.LOCAL else AxisMode.WORLD
                    },
                    onUndo = {},
                    onRedo = {},
                    onSave = {},
                    onRun = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription("运行游戏").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("对象").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("移动").performClick()
        composeRule.onNodeWithContentDescription("世界").performClick()
        composeRule.onNodeWithContentDescription("对象").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("编辑历史").performClick()
        composeRule.onNodeWithText("撤销").assertIsNotEnabled()
        composeRule.onNodeWithText("重做").assertIsNotEnabled()
    }

    @Test
    fun selectingDockPanelsUpdatesContentAndOpensCollapsedDock() {
        composeRule.setContent {
            MaterialTheme {
                var panel by remember { mutableStateOf(EditorPanel.CONTENT) }
                var level by remember { mutableStateOf(0) }
                Box(Modifier.size(width = 360.dp, height = 220.dp)) {
                    EditorBottomDock(
                        selectedPanel = panel,
                        sheetLevel = level,
                        onPanel = { panel = it },
                        onLevel = { level = it },
                        scene = SceneDocument(objects = listOf(SceneObject(name = "Cube"))),
                        onAddPrimitive = {},
                        availableHeightDp = 220f,
                    )
                }
            }
        }

        composeRule.onNodeWithText("控制台").performClick()
        composeRule.onNodeWithText("[Editor] Scene ready · 1 objects").assertIsDisplayed()
        composeRule.onNodeWithText("时间线").performClick()
        composeRule.onNodeWithText("Timeline").assertIsDisplayed()
    }

    @Test
    fun detailsInspectorScrollsToLowerComponentsAndFields() {
        val item = SceneObject(name = "Cube", audioEmitter = SceneAudioEmitter())
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.size(width = 320.dp, height = 300.dp)) {
                    DetailsPanel(
                        item = item,
                        onChange = {},
                        onDuplicate = {},
                        onDelete = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        composeRule.onNodeWithText("Transform").assertIsDisplayed()
        composeRule.onNodeWithTag("details-inspector").performScrollToNode(hasText("Audio Emitter"))
        composeRule.onNodeWithText("Audio Emitter").assertIsDisplayed()
        composeRule.onNodeWithTag("details-inspector").performScrollToNode(hasText("Gain"))
        composeRule.onNodeWithText("Gain").assertIsDisplayed()
    }
}
