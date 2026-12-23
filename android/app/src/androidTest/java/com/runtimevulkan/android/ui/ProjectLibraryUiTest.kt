package com.runtimevulkan.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.runtimevulkan.android.EnginePackageStatus
import com.runtimevulkan.android.model.GameAspectMode
import com.runtimevulkan.android.model.HubSection
import com.runtimevulkan.android.model.HubViewMode
import com.runtimevulkan.android.model.ProjectMode
import com.runtimevulkan.android.model.ProjectRecord
import com.runtimevulkan.android.model.ProjectSortOrder
import com.runtimevulkan.android.model.ProjectTemplate
import org.junit.Rule
import org.junit.Test

class ProjectLibraryUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun projectControlsExposeAccessibleNamesAndSortOptions() {
        val project = ProjectRecord(
            id = "library-accessibility",
            name = "Alpha Project",
            packageId = "com.studio.alpha",
            mode = ProjectMode.ANDROID_ONLY,
            template = ProjectTemplate.BLANK,
            createdAt = 1L,
            modifiedAt = 1L,
            rootPath = "/projects/alpha",
            aspectMode = GameAspectMode.DEVICE_FILL,
        )
        composeRule.setContent {
            var sortOrder by remember { mutableStateOf(ProjectSortOrder.RECENTLY_OPENED) }
            HubScreen(
                projects = listOf(project),
                section = HubSection.PROJECTS,
                viewMode = HubViewMode.LIST,
                sortOrder = sortOrder,
                onSectionChange = {},
                onViewModeChange = {},
                onSortOrderChange = { sortOrder = it },
                onCreate = {},
                onOpen = {},
                onImport = {},
                onExport = { _, _ -> },
                onRename = {},
                onDelete = {},
                onDuplicate = {},
                appVersion = "0.1.21",
                patchDate = "2026-12-08",
                engineStatus = EnginePackageStatus("0.1.21", 22, 0, "2026-12-08", false),
                onImportEnginePatch = {},
                onRollbackEnginePatch = {},
            )
        }

        composeRule.onNodeWithContentDescription("查找项目").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("项目排序").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("最近打开").assertIsDisplayed()
        composeRule.onNodeWithText("最近修改").assertIsDisplayed()
        composeRule.onNodeWithText("名称 A-Z").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("列表").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("网格").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("打开 Alpha Project").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Alpha Project 项目操作").assertIsDisplayed()
    }
}
