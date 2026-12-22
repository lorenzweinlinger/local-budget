package com.localbudget.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.localbudget.BudgetApp
import com.localbudget.MainActivity
import com.localbudget.data.Entry
import com.localbudget.data.EntryType
import com.localbudget.data.Recurring
import com.localbudget.domain.Frequency
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/**
 * Renders the main screens with sample data to PNG files, to check the design without a phone:
 * `SCREENSHOT_DIR=/tmp/shots ./gradlew testDebugUnitTest --tests '*ScreenshotTest*'`. Skipped otherwise.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
open class ScreenshotTest {
    private val dir: String? = System.getenv("SCREENSHOT_DIR")
    protected open val suffix = ""
    val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() { assumeTrue(dir != null); if (seedData) seed() }
    }).around(compose)
    protected open val seedData = true

    private fun seed() = runBlocking {
        val c = ApplicationProvider.getApplicationContext<BudgetApp>().container
        c.settings.update { it.copy(currency = "EUR", monthlyBudget = 120000) }
        val cats = c.repository.categories().associateBy { it.name }
        c.repository.saveCategory(cats["Groceries"]!!.copy(budget = 30000))
        c.repository.saveCategory(cats["Eating out"]!!.copy(budget = 12000))
        val today = LocalDate.now()
        suspend fun e(cat: String, amount: Long, daysAgo: Long, note: String = "") {
            val k = cats[cat]!!
            c.repository.saveEntry(Entry(type = k.type, amount = amount, categoryId = k.id, note = note, date = today.minusDays(daysAgo)))
        }
        e("Groceries", 4312, 0, "Weekly shop"); e("Eating out", 1450, 0, "Ramen with Alex")
        e("Transport", 380, 1); e("Groceries", 1289, 2); e("Shopping", 5999, 3, "Winter boots")
        e("Entertainment", 1400, 4, "Cinema"); e("Eating out", 3890, 5, "Birthday dinner"); e("Health", 1295, 6)
        e("Groceries", 6120, 8); e("Eating out", 8450, 10, "Team dinner"); e("Gifts", 3500, 12, "Secret Santa")
        repeat(3) { e("Eating out", 320, 9L + 3 * it, "Coffee") }
        repeat(2) { e("Transport", 2450, 11L + 9 * it, "Train ticket") }
        for (m in 1..5) {
            val d = 30L * m
            e("Salary", 240000, d); e("Groceries", 21000L + 1500 * m, d + 3); e("Shopping", 9000L * (m % 3 + 1), d + 6); e("Housing", 65000, d + 1)
        }
        suspend fun r(name: String, cat: String, amount: Long, f: Frequency, start: LocalDate) {
            val k = cats[cat]!!
            c.repository.saveRecurring(Recurring(name = name, type = k.type, amount = amount, categoryId = k.id, frequency = f,
                every = 1, startDate = start, endDate = null, postedCount = 0, active = true))
        }
        r("Rent", "Housing", 65000, Frequency.MONTHLY, today.withDayOfMonth(1)); r("Salary", "Salary", 240000, Frequency.MONTHLY, today.withDayOfMonth(1))
        r("Spotify", "Subscriptions", 1099, Frequency.MONTHLY, today.plusDays(2)); r("Gym", "Health", 2990, Frequency.MONTHLY, today.plusDays(6))
        r("Liability insurance", "Other", 6500, Frequency.YEARLY, today.plusDays(20))
        c.repository.processRecurring()
        Unit
    }

    /** Draws the activity and any dialog / menu / sheet windows above it into one bitmap. */
    private fun drawWindows(): Bitmap {
        val base = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val global = Class.forName("android.view.WindowManagerGlobal")
        val instance = global.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val roots = global.getDeclaredField("mViews").apply { isAccessible = true }.get(instance) as List<View>
        roots.forEach { root ->
            val params = root.layoutParams as? WindowManager.LayoutParams
            if (root !== base && params != null && params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) {
                canvas.drawColor(Color.argb((params.dimAmount * 255).toInt(), 0, 0, 0))
            }
            val at = IntArray(2).also(root::getLocationOnScreen)
            canvas.save()
            canvas.translate(at[0].toFloat(), at[1].toFloat())
            root.draw(canvas)
            canvas.restore()
        }
        return bmp
    }

    protected fun shot(name: String) {
        compose.waitForIdle(); Thread.sleep(250); compose.waitForIdle()
        val bmp = compose.runOnUiThread { drawWindows() }
        File(dir!!).mkdirs()
        File(dir, "$name$suffix.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    /** Neighbouring tab pages are composed too, so pick the node that is on screen. */
    private fun clickVisible(text: String) {
        val nodes = compose.onAllNodesWithText(text)
        val width = compose.onRoot().fetchSemanticsNode().size.width
        nodes[nodes.fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.width > 0 && it.boundsInRoot.left in 0f..width.toFloat() }].performClick()
    }

    @Test fun screens() {
        compose.waitUntil(8000) { compose.onAllNodesWithTag("tab_overview").fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(500)
        shot("01-overview")
        if (!seedData) return
        compose.onNodeWithTag("pages").performTouchInput { swipeUp() }; shot("02-overview-b")
        compose.onNodeWithTag("tab_history").performClick(); shot("03-history")
        compose.onNodeWithTag("tab_stats").performClick(); shot("04-stats")
        compose.onNodeWithTag("pages").performTouchInput { swipeUp() }; shot("05-stats-b")
        compose.onNodeWithTag("tab_recurring").performClick(); shot("06-recurring")
        compose.onNodeWithTag("add_recurring").performClick(); shot("07-recurring-edit")
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithTag("tab_overview").performClick()
        compose.onNodeWithTag("add_entry").performClick(); shot("08-entry")
        listOf('2', '4', '.', '5').forEach { compose.onNodeWithTag("key_$it").performClick() }
        shot("09-entry-typed")
        compose.onNodeWithTag("note").performClick(); shot("10-entry-note")
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithTag("tab_history").performClick()
        clickVisible("Ramen with Alex"); shot("11-entry-edit")
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithTag("tab_stats").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("pages").performTouchInput { swipeUp(startY = centerY, endY = centerY / 2) }; compose.waitForIdle()
        clickVisible("Eating out"); shot("12-category")
    }
}

@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
class DarkScreenshotTest : ScreenshotTest() { override val suffix = "-dark" }

/** A small phone, large text and German number formats. */
@Config(qualifiers = "de-rDE-w360dp-h640dp-xhdpi", fontScale = 1.15f)
class SmallScreenshotTest : ScreenshotTest() { override val suffix = "-small" }

@Config(qualifiers = "w411dp-h891dp-xhdpi")
class EmptyScreenshotTest : ScreenshotTest() {
    override val suffix = "-empty"
    override val seedData = false
}
