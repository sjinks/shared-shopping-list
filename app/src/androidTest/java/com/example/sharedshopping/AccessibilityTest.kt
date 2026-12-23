package com.example.sharedshopping

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real framework checks; no suppressions. Run on API 34 or newer. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion=34)
@OptIn(ExperimentalTestApi::class)
class AccessibilityTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Test fun mainChecklistControlsPassAccessibilityChecks() {
        compose.enableAccessibilityChecks()
        compose.waitUntil(5000){compose.onAllNodesWithTag("quick-add").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("list-selector").assertHasClickAction()
        compose.onRoot().tryPerformAccessibilityChecks()
        val item="Accessibility apples "+System.nanoTime()
        compose.onNodeWithTag("quick-add").performTextInput(item)
        compose.onNodeWithTag("add-item").assertHasClickAction().performClick()
        compose.waitUntil(5000){compose.onAllNodesWithText(item).fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText(item).assertIsOff().performClick()
        compose.onNodeWithText(item).assertIsOn()
        compose.onRoot().tryPerformAccessibilityChecks()
    }
}
