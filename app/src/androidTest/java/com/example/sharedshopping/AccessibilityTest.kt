package com.example.sharedshopping

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real framework checks; no suppressions. Run on API 34 or newer. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 34)
@OptIn(ExperimentalTestApi::class)
class AccessibilityTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun quickAddAlignsWithFieldBeforeAndAfterInput() {
        compose.waitUntil(5000) { compose.onAllNodesWithTag("quick-add").fetchSemanticsNodes().isNotEmpty() }
        val entry = compose.onNodeWithTag("quick-add").assertIsDisplayed()
        val add = compose.onNodeWithTag("add-item").assertIsDisplayed()
        fun assertAligned() {
            val field = entry.getUnclippedBoundsInRoot()
            val button = add.getUnclippedBoundsInRoot()
            assertTrue(kotlin.math.abs((field.bottom - button.bottom).value) <= 1f)
            assertTrue(button.left >= field.right && (button.bottom - button.top) >= 56.dp)
        }
        assertAligned()
        entry.performTextInput("Example item")
        add.assertIsEnabled()
        assertAligned()
    }

    @Test fun mainChecklistControlsPassAccessibilityChecks() {
        compose.enableAccessibilityChecks()
        compose.waitUntil(5000) { compose.onAllNodesWithTag("quick-add").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("list-selector").assertHasClickAction()
        val menu = compose.onNodeWithTag(
            "list-actions"
        ).assertContentDescriptionEquals("List options").assertHasClickAction()
        val menuBounds = menu.getUnclippedBoundsInRoot()
        assertTrue((menuBounds.right - menuBounds.left) >= 48.dp && (menuBounds.bottom - menuBounds.top) >= 48.dp)
        compose.onRoot().tryPerformAccessibilityChecks()
        val item = "Accessibility apples " + System.nanoTime()
        compose.onNodeWithTag("quick-add").performTextInput(item)
        compose.onNodeWithTag("add-item").assertHasClickAction().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText(item).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(item).assertIsOff().performClick()
        // The click/import invokes an asynchronous Room write and Flow emission.
        compose.waitUntil(5000) { compose.onAllNodes(hasText(item) and isOn()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(item).assertIsOn()
        compose.onNodeWithTag("list-progress").assertIsDisplayed()
        val rowMenu = compose.onNodeWithContentDescription("Options for " + item).assertHasClickAction()
        val rowBounds = rowMenu.getUnclippedBoundsInRoot()
        assertTrue((rowBounds.right - rowBounds.left) >= 48.dp && (rowBounds.bottom - rowBounds.top) >= 48.dp)
        compose.onRoot().tryPerformAccessibilityChecks()
    }
}
