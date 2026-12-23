package com.runtimevulkan.android

import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class SystemBarsVisibilityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun statusAndNavigationBarsAreHidden() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            val insets = ViewCompat.getRootWindowInsets(composeRule.activity.window.decorView)
            insets != null &&
                !insets.isVisible(WindowInsetsCompat.Type.statusBars()) &&
                !insets.isVisible(WindowInsetsCompat.Type.navigationBars())
        }

        val insets = ViewCompat.getRootWindowInsets(composeRule.activity.window.decorView)
        assertFalse(insets!!.isVisible(WindowInsetsCompat.Type.statusBars()))
        assertFalse(insets.isVisible(WindowInsetsCompat.Type.navigationBars()))
    }
}
