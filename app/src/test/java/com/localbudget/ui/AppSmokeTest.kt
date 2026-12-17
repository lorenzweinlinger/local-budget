package com.localbudget.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.localbudget.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Drives the real app UI: add entries with the number pad, swipe between tabs, use the long-press menu. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AppSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun waitForText(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForNoText(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    private val tabTags = listOf("tab_overview", "tab_history", "tab_stats", "tab_recurring")

    /** Asserts the bottom bar shows [tag] as selected; on failure says what the screen shows instead. */
    private fun assertTab(tag: String, step: String) {
        compose.waitForIdle()
        try {
            compose.onNodeWithTag(tag).assertIsSelected()
        } catch (e: AssertionError) {
            val selected = tabTags.filter {
                compose.onNodeWithTag(it).fetchSemanticsNode().config
                    .getOrNull(SemanticsProperties.Selected) == true
            }
            throw AssertionError("$step: expected $tag, selected=$selected\n" + compose.onRoot().printToString(maxDepth = 8), e)
        }
    }

    @Test fun addExpenseAndBrowseScreens() {
        waitForText("Nothing here yet")
        compose.onNodeWithTag("add_entry").performClick()

        compose.onNodeWithTag("save").assertIsNotEnabled()
        listOf('4', '2', '.', '5').forEach { compose.onNodeWithTag("key_$it").performClick() }
        compose.onNodeWithTag("amount").assertTextContains("42.5", substring = true)
        compose.onNodeWithText("🍔  Eating out").performClick()
        compose.onNodeWithTag("note").performTextInput("Pizza")
        compose.onNodeWithTag("save").assertIsEnabled().performClick()

        // Back on the overview: the entry shows up in "Recent".
        waitForText("Today · Pizza")

        // Add an income via the type toggle.
        compose.onNodeWithTag("add_entry").performClick()
        compose.onNodeWithTag("type_income").performClick()
        listOf('1', '0', '0').forEach { compose.onNodeWithTag("key_$it").performClick() }
        compose.onNodeWithTag("save").performClick()
        waitForText("Salary")

        // Swipe from the overview to the history page.
        compose.onNodeWithTag("pages").performTouchInput { swipeLeft() }
        assertTab("tab_history", "after swipe left")
        compose.onNodeWithContentDescription("Search").assertIsDisplayed()

        // Long-press an entry: delete it, then undo.
        compose.onNodeWithText("Pizza").performTouchInput { longClick() }
        compose.onNodeWithText("Delete").performClick()
        waitForNoText("Pizza")
        waitForText("Entry deleted")
        compose.onNodeWithText("Undo").performClick()
        waitForText("Pizza")

        // Long-press → "Add again today" duplicates it.
        compose.onNodeWithText("Pizza").performTouchInput { longClick() }
        compose.onNodeWithText("Add again today").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Pizza").fetchSemanticsNodes().size == 2 }
        assertTab("tab_history", "after long-press menu")

        // Tabs via the bottom bar.
        compose.onNodeWithTag("tab_stats").performClick()
        waitForText("Statistics")
        assertTab("tab_stats", "after tapping stats")
        compose.onNodeWithTag("tab_recurring").performClick()
        waitForText("No recurring items")
        assertTab("tab_recurring", "after tapping recurring")

        // Create a recurring bill.
        compose.onNodeWithTag("add_recurring").performClick()
        compose.onNodeWithText("Name").performTextInput("Rent")
        compose.onNodeWithText("Amount").performTextInput("900")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        waitForText("Bills & subscriptions")
        assertTrue(compose.onAllNodesWithText("Rent").fetchSemanticsNodes().isNotEmpty())

        // Swipe back towards the overview, then open settings.
        assertTab("tab_recurring", "after saving a recurring item")
        compose.onNodeWithTag("pages").performTouchInput { swipeRight() }
        assertTab("tab_stats", "after swipe right")
        compose.onNodeWithText("Statistics").assertIsDisplayed()
        compose.onNodeWithTag("tab_overview").performClick()
        waitForText("Set a monthly budget")
        compose.onNodeWithContentDescription("Settings").performClick()
        waitForText("Export backup")
    }
}
