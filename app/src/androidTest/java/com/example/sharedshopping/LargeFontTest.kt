package com.example.sharedshopping

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

/** Real Android font setting on an isolated test device; always restore it. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 34)
class LargeFontTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
    ).bufferedReader().use { it.readText().trim() }

    private val fontRule = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val previous = shell("settings get system font_scale")
                require(previous == "null" || previous.toFloatOrNull()?.isFinite() == true)
                try {
                    shell("settings put system font_scale 2.0")
                    base.evaluate()
                } finally {
                    if (previous == "null") {
                        shell("settings delete system font_scale")
                    } else {
                        shell("settings put system font_scale ${previous.toFloat()}")
                    }
                }
            }
        }
    }

    @get:Rule val rules: RuleChain = RuleChain.outerRule(fontRule).around(compose)

    @Test fun addAndListMenuRemainReachableAt200PercentFontScale() {
        compose.waitUntil(5000) { compose.activity.resources.configuration.fontScale == 2f }
        assertEquals(2f, compose.activity.resources.configuration.fontScale, 0.01f)
        compose.waitUntil(5000) { compose.onAllNodesWithTag("quick-add").fetchSemanticsNodes().isNotEmpty() }
        // Fresh list ensures the empty state and item are within the first viewport.
        compose.onNodeWithTag("list-selector").assertIsDisplayed().performClick()
        compose.onNodeWithText("New list").assertIsDisplayed().performClick()
        val list = "Large font " + System.nanoTime()
        compose.onNodeWithTag("list-name").performTextInput(list)
        compose.onNodeWithText("Save").assertIsDisplayed().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText(list).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Your list is empty").assertIsDisplayed()

        val entry = compose.onNodeWithTag("quick-add").assertIsDisplayed()
        val fieldBounds = entry.getUnclippedBoundsInRoot()
        val buttonBounds = compose.onNodeWithTag("add-item").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(kotlin.math.abs((fieldBounds.left - buttonBounds.left).value) <= 1f)
        assertTrue(kotlin.math.abs((fieldBounds.right - buttonBounds.right).value) <= 1f)
        assertTrue((buttonBounds.top - fieldBounds.bottom) >= 7.dp)
        val item = "Milk " + System.nanoTime()
        entry.performTextInput(item)
        compose.onNodeWithTag("add-item").assertIsDisplayed().assertHasClickAction().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText(item).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("checklist").performScrollToNode(hasText(item))
        compose.onNodeWithText(item).assertIsOff().performClick()
        // The click/import invokes an asynchronous Room write and Flow emission.
        compose.waitUntil(5000) { compose.onAllNodes(hasText(item) and isOn()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(item).assertIsOn()
        val menu = compose.onNodeWithTag(
            "list-actions"
        ).assertIsDisplayed().assertContentDescriptionEquals("List options")
        val bounds = menu.getUnclippedBoundsInRoot()
        assertTrue((bounds.right - bounds.left) >= 48.dp && (bounds.bottom - bounds.top) >= 48.dp)
        menu.performClick()
        compose.onNodeWithText("New list").assertIsDisplayed()
    }
}
