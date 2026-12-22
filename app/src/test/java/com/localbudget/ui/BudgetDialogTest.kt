package com.localbudget.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.localbudget.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * Uses Robolectric's default screen size on purpose: at larger sizes any Material dialog with a
 * text field (even a bare one) keeps Robolectric from ever becoming idle.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BudgetDialogTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun waitForText(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun setsTheBudgetWithoutLeavingTheOverview() {
        waitForText("Set a monthly budget")
        compose.onNodeWithText("Set a monthly budget").performClick()
        compose.onNodeWithTag("budget_input").performTextInput("1000")
        compose.onNodeWithText("Save").performClick()
        waitForText("Left to spend")
        waitForText("$1,000.00")
    }
}
