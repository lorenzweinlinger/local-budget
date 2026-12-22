package com.localbudget.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.localbudget.domain.Frequency
import com.localbudget.domain.Period
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class BudgetRepositoryTest {
    private lateinit var db: BudgetDatabase
    private lateinit var repo: BudgetRepository

    @Before fun setUp() {
        db = BudgetDatabase(ApplicationProvider.getApplicationContext(), name = null) // in-memory
        repo = BudgetRepository(db)
    }

    @After fun tearDown() = db.close()

    private fun d(s: String) = LocalDate.parse(s)
    private fun groceries() = repo.categories().first { it.name == "Groceries" }
    private fun salary() = repo.categories().first { it.name == "Salary" }

    @Test fun seedsDefaultCategories() {
        val categories = repo.categories()
        assertTrue(categories.any { it.type == EntryType.EXPENSE })
        assertTrue(categories.any { it.type == EntryType.INCOME })
    }

    @Test fun savesEntriesAndComputesTotals() = runBlocking {
        repo.saveEntry(Entry(type = EntryType.EXPENSE, amount = 1250, categoryId = groceries().id, note = "Milk", date = d("2026-11-03")))
        repo.saveEntry(Entry(type = EntryType.EXPENSE, amount = 750, categoryId = groceries().id, note = "", date = d("2026-11-04")))
        repo.saveEntry(Entry(type = EntryType.INCOME, amount = 300000, categoryId = salary().id, note = "", date = d("2026-11-01")))
        repo.saveEntry(Entry(type = EntryType.EXPENSE, amount = 999, categoryId = null, note = "", date = d("2026-10-31")))

        val totals = repo.totals(d("2026-11-01"), d("2026-11-30"))
        assertEquals(2000L, totals.expense)
        assertEquals(300000L, totals.income)

        val entries = repo.entries(d("2026-11-01"), d("2026-11-30"))
        assertEquals(3, entries.size)
        assertEquals("Groceries", entries.first().category?.name)

        val byCategory = repo.amountsByCategory(EntryType.EXPENSE, d("2026-11-01"), d("2026-11-30"))
        assertEquals(listOf(2000L), byCategory.map { it.amount })

        assertEquals(1, repo.search("milk").size)
    }

    @Test fun deletingCategoryKeepsEntries() = runBlocking {
        val cat = groceries()
        val id = repo.saveEntry(Entry(type = EntryType.EXPENSE, amount = 100, categoryId = cat.id, note = "", date = d("2026-11-03")))
        repo.deleteCategory(cat.id)
        val entry = repo.entry(id)!!
        assertNull(entry.categoryId)
        assertNull(entry.category)
    }

    @Test fun deleteAndRestoreEntry() = runBlocking {
        val id = repo.saveEntry(Entry(type = EntryType.EXPENSE, amount = 100, categoryId = null, note = "x", date = d("2026-11-03")))
        val entry = repo.entry(id)!!
        repo.deleteEntry(id)
        assertNull(repo.entry(id))
        repo.restoreEntry(entry)
        assertEquals("x", repo.entry(id)?.note)
    }

    @Test fun processesRecurringOnceAndCatchesUp() = runBlocking {
        repo.saveRecurring(
            Recurring(
                name = "Rent", type = EntryType.EXPENSE, amount = 90000, categoryId = null,
                frequency = Frequency.MONTHLY, every = 1, startDate = d("2026-09-01"), endDate = null,
                postedCount = 0, active = true,
            ),
        )
        assertEquals(3, repo.processRecurring(d("2026-11-24")))
        assertEquals(0, repo.processRecurring(d("2026-11-24"))) // idempotent
        val rent = repo.recurring().single()
        assertEquals(3, rent.postedCount)
        assertEquals(d("2026-12-01"), rent.nextDate)
        val entries = repo.entries(d("2026-01-01"), d("2026-12-31"))
        assertEquals(3, entries.size)
        assertTrue(entries.all { it.recurringId == rent.id && it.note == "Rent" })
        assertEquals(1, repo.processRecurring(d("2026-12-01")))
    }

    private fun bill(name: String, amount: Long, start: String, frequency: Frequency = Frequency.MONTHLY, active: Boolean = true) = Recurring(
        name = name, type = EntryType.EXPENSE, amount = amount, categoryId = null, frequency = frequency, every = 1,
        startDate = d(start), endDate = null, postedCount = 0, active = active,
    )

    @Test fun budgetSetsMoneyAsideForBillsStillDue() = runBlocking {
        val settings = AppSettings(currency = "EUR", periodStartDay = 1, monthlyBudget = 100000)
        val november = Period(d("2026-11-01"), d("2026-11-30"))
        repo.saveRecurring(bill("Rent", 50000, "2026-11-01")) // booked on the 1st, next one is outside November
        repo.saveRecurring(bill("Gym", 3000, "2026-11-25"))
        repo.saveRecurring(bill("Cleaner", 1000, "2026-11-22", Frequency.WEEKLY)) // due on the 22nd and 29th
        repo.saveRecurring(bill("Paused", 9999, "2026-11-25", active = false))
        repo.processRecurring(d("2026-11-21"))
        repo.saveEntry(Entry(type = EntryType.EXPENSE, amount = 20000, categoryId = null, note = "", date = d("2026-11-10")))

        val before = repo.budgetStatus(settings, november, d("2026-11-21"))!!
        assertEquals(70000L, before.spent)
        assertEquals(5000L, before.billsDue)
        assertEquals(25000L, before.left)
        assertEquals(2500L, before.perDay) // 10 days including today
        assertEquals(50000L, repo.recurringExpenses(november.start, november.endInclusive))

        // Booking the bills moves money from "due" to "spent"; what's left doesn't jump.
        repo.processRecurring(d("2026-11-30"))
        val after = repo.budgetStatus(settings, november, d("2026-11-30"))!!
        assertEquals(0L, after.billsDue)
        assertEquals(before.left, after.left)

        assertNull(repo.budgetStatus(settings.copy(monthlyBudget = 0), november))
    }

    @Test fun projectionCountsBillsOnce() {
        // 600 rent booked, 50 still due, 100 of daily spending in 10 of 30 days -> 300 for the month.
        assertEquals(95000L, Projection.total(60000, 5000, 10000, daysElapsed = 10, totalDays = 30))
        assertEquals(65000L, Projection.total(60000, 5000, 0, daysElapsed = 0, totalDays = 30))
    }

    @Test fun suggestsRepeatedEntriesAndNotes() = runBlocking {
        suspend fun add(note: String, amount: Long, date: String, category: Category = groceries()) =
            repo.saveEntry(Entry(type = category.type, amount = amount, categoryId = category.id, note = note, date = d(date)))
        val eatingOut = repo.categories().first { it.name == "Eating out" }
        add("Coffee", 320, "2026-11-01")
        add("coffee", 320, "2026-11-05", eatingOut)
        add("Coffee", 320, "2026-11-08", eatingOut)
        add("Milk", 129, "2026-11-08")
        add("Salary", 300000, "2026-11-01", salary())

        val quick = repo.quickFills(EntryType.EXPENSE, since = d("2026-10-01")).single()
        assertEquals(320L, quick.amount)
        assertEquals("Eating out", quick.category.name)
        assertTrue(repo.quickFills(EntryType.EXPENSE, since = d("2026-11-07")).isEmpty())

        val notes = repo.noteSuggestions(EntryType.EXPENSE, "")
        assertEquals(listOf("Coffee", "Milk"), notes.map { it.note })
        assertEquals(eatingOut.id, notes.first().categoryId) // the most recently used category
        assertEquals(listOf("Milk"), repo.noteSuggestions(EntryType.EXPENSE, "mi").map { it.note })
        assertTrue(repo.noteSuggestions(EntryType.EXPENSE, "milk").isEmpty()) // already complete
        assertEquals(2, repo.entriesInCategory(EntryType.EXPENSE, eatingOut.id, d("2026-11-01"), d("2026-11-30")).size)
    }

    @Test fun pausedRecurringIsNotBooked() = runBlocking {
        repo.saveRecurring(
            Recurring(
                name = "Gym", type = EntryType.EXPENSE, amount = 3000, categoryId = null,
                frequency = Frequency.MONTHLY, every = 1, startDate = d("2026-09-01"), endDate = null,
                postedCount = 0, active = false,
            ),
        )
        assertEquals(0, repo.processRecurring(d("2026-11-24")))
    }

    @Test fun entryWithRepeatCreatesSeries() = runBlocking {
        repo.saveEntryWithRepeat(
            Entry(type = EntryType.EXPENSE, amount = 1299, categoryId = null, note = "Netflix", date = d("2026-10-15")),
            Frequency.MONTHLY, 1,
        )
        val series = repo.recurring().single()
        assertEquals("Netflix", series.name)
        assertEquals(d("2026-11-15"), series.nextDate)
        assertEquals(1, repo.processRecurring(d("2026-11-24")))
        assertEquals(2, repo.entryCount())
    }

    @Test fun backupRoundTrip() = runBlocking {
        repo.saveEntry(Entry(type = EntryType.EXPENSE, amount = 1250, categoryId = groceries().id, note = "Milk, \"fresh\"", date = d("2026-11-03")))
        repo.saveRecurring(
            Recurring(
                name = "Salary", type = EntryType.INCOME, amount = 300000, categoryId = salary().id,
                frequency = Frequency.MONTHLY, every = 1, startDate = d("2026-12-01"), endDate = null,
                postedCount = 0, active = true,
            ),
        )
        val settings = AppSettings(currency = "CHF", periodStartDay = 25, monthlyBudget = 150000, transition = ScreenTransition.SLIDE)
        val json = Backup.toJson(repo.snapshot(), settings)

        val other = BudgetRepository(BudgetDatabase(ApplicationProvider.getApplicationContext(), name = null))
        val (snapshot, restoredSettings) = Backup.fromJson(json)
        other.replaceAll(snapshot)
        assertEquals(settings, restoredSettings)
        assertEquals(repo.snapshot().entries.map { it.copy(category = null) }, other.snapshot().entries.map { it.copy(category = null) })
        assertEquals(repo.categories(), other.categories())
        assertEquals(repo.recurring(), other.recurring())

        val csv = Backup.toCsv(repo.snapshot().entries)
        assertTrue(csv.contains("2026-11-03,expense,12.50,Groceries,\"Milk, \"\"fresh\"\"\""))
    }
}
