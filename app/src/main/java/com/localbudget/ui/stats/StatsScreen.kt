@file:OptIn(ExperimentalMaterial3Api::class)

package com.localbudget.ui.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.localbudget.AppContainer
import com.localbudget.data.Category
import com.localbudget.data.CategoryAmount
import com.localbudget.data.EntryType
import com.localbudget.data.Projection
import com.localbudget.data.Totals
import com.localbudget.domain.Money
import com.localbudget.domain.Period
import com.localbudget.domain.Periods
import com.localbudget.ui.appViewModel
import com.localbudget.ui.components.BarGroup
import com.localbudget.ui.components.BudgetBar
import com.localbudget.ui.components.CategoryBadge
import com.localbudget.ui.components.DonutChart
import com.localbudget.ui.components.EmptyState
import com.localbudget.ui.components.LabeledAmount
import com.localbudget.ui.components.LegendDot
import com.localbudget.ui.components.MonthBars
import com.localbudget.ui.components.PaceChart
import com.localbudget.ui.components.PeriodTopBar
import com.localbudget.ui.components.SectionCard
import com.localbudget.ui.components.Slice
import com.localbudget.ui.components.groupedRow
import com.localbudget.ui.theme.LocalMoneyColors
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class StatsState(
    val loaded: Boolean = false,
    val currency: String = "EUR",
    val periodLabel: String = "",
    val offset: Int = 0,
    val mode: EntryType = EntryType.EXPENSE,
    val totals: Totals = Totals(0, 0),
    val byCategory: List<CategoryAmount> = emptyList(),
    val months: List<BarGroup> = emptyList(),
    val cumulative: List<Long> = emptyList(),
    val totalDays: Int = 30,
    val daysElapsed: Int = 0,
    val budget: Long = 0,
    val everydayPerDay: Long = 0,
    /** Expected total for the running month, or null if it's over or too young to tell. */
    val projected: Long? = null,
)

class StatsViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.repository
    private val offset = container.periodOffset
    private val mode = MutableStateFlow(EntryType.EXPENSE)

    val state: StateFlow<StatsState> = combine(repo.version, container.settings.state, offset, mode) { _, settings, offset, mode ->
        val today = LocalDate.now()
        val period = Periods.relative(today, settings.periodStartDay, offset)
        val months = recentMonths(today, settings.periodStartDay, offset) { p ->
            repo.totals(p.start, p.endInclusive).let { listOf(it.income, it.expense) }
        }
        val elapsed = period.daysElapsed(today)
        val daily = repo.dailyExpenses(period.start, period.endInclusive)
        var running = 0L
        val cumulative = (0 until elapsed).map { day ->
            running += daily[period.start.plusDays(day.toLong())] ?: 0L
            running
        }
        val totals = repo.totals(period.start, period.endInclusive)
        val billsBooked = repo.recurringExpenses(period.start, period.endInclusive)
        val everyday = totals.expense - billsBooked
        val projected = if (offset == 0 && elapsed >= Projection.MIN_DAYS && elapsed < period.days) {
            val billsDue = repo.dueBills(EntryType.EXPENSE, period.endInclusive).sumOf { it.item.amount }
            Projection.total(billsBooked, billsDue, everyday, elapsed, period.days)
        } else {
            null
        }
        StatsState(
            loaded = true,
            currency = settings.currency,
            periodLabel = Periods.label(period),
            offset = offset,
            mode = mode,
            totals = totals,
            byCategory = repo.amountsByCategory(mode, period.start, period.endInclusive),
            months = months,
            cumulative = cumulative,
            totalDays = period.days,
            daysElapsed = elapsed,
            budget = settings.monthlyBudget,
            everydayPerDay = everyday / elapsed.coerceAtLeast(1),
            projected = projected,
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsState())

    fun shift(by: Int) = offset.update { it + by }
    fun reset() { offset.value = 0 }
    fun select(month: Int) { offset.value = month }
    fun setMode(type: EntryType) { mode.value = type }
}

/** Six months of bars ending with the current one, or with [offset] when that lies outside them. */
fun recentMonths(today: LocalDate, startDay: Int, offset: Int, values: (Period) -> List<Long>): List<BarGroup> {
    val last = if (offset in -5..0) 0 else offset
    return (last - 5..last).map { o ->
        val p = Periods.relative(today, startDay, o)
        BarGroup(Periods.shortLabel(p), values(p), o)
    }
}

@Composable
fun StatsScreen(onOpenCategory: (Category?, EntryType) -> Unit) {
    val vm = appViewModel { StatsViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { PeriodTopBar(state.periodLabel, state.offset, onShift = vm::shift, onReset = vm::reset) },
    ) { padding ->
        if (!state.loaded) return@Scaffold
        val total = state.byCategory.sumOf { it.amount }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item { MonthsCard(state, onSelect = vm::select) }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    listOf(EntryType.EXPENSE to "Expenses", EntryType.INCOME to "Income").forEachIndexed { i, (type, label) ->
                        SegmentedButton(
                            selected = state.mode == type,
                            onClick = { vm.setMode(type) },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                            icon = {},
                        ) { Text(label) }
                    }
                }
            }
            if (state.byCategory.isEmpty()) {
                item {
                    EmptyState(
                        if (state.mode == EntryType.EXPENSE) "No expenses" else "No income",
                        "Nothing recorded for this month.",
                    )
                }
            } else {
                item { CategoryDonut(state, total) }
                itemsIndexed(state.byCategory, key = { _, it -> "c" + (it.category?.id ?: -1) }) { i, item ->
                    CategoryLine(
                        item,
                        total,
                        state.currency,
                        Modifier.groupedRow(i, state.byCategory.size).clickable { onOpenCategory(item.category, state.mode) },
                    )
                }
            }
            if (state.mode == EntryType.EXPENSE && state.daysElapsed > 0 && state.totals.expense > 0) {
                item { PaceCard(state) }
            }
        }
    }
}

/** Income, expenses and what was saved in the selected month; the bars below switch months. */
@Composable
private fun MonthsCard(state: StatsState, onSelect: (Int) -> Unit) {
    val incomeColor = LocalMoneyColors.current.income
    val expenseColor = MaterialTheme.colorScheme.primary
    SectionCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LegendAmount("Income", state.totals.income, state.currency, incomeColor, Modifier.weight(1f))
            LegendAmount("Expenses", state.totals.expense, state.currency, expenseColor, Modifier.weight(1f))
            val saved = state.totals.balance
            val rate = if (state.totals.income > 0 && saved > 0) " (%d%%)".format(saved * 100 / state.totals.income) else ""
            LabeledAmount(
                if (saved >= 0) "Saved$rate" else "Overspent",
                Money.format(abs(saved), state.currency),
                if (saved >= 0) MaterialTheme.colorScheme.onSurface else LocalMoneyColors.current.over,
                MaterialTheme.typography.titleSmall,
                Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        MonthBars(state.months, listOf(incomeColor, expenseColor), state.offset, onSelect)
    }
}

@Composable
private fun LegendAmount(label: String, cents: Long, currency: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        LegendDot(color, label)
        Text(
            Money.format(cents, currency),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun CategoryDonut(state: StatsState, total: Long) {
    val fallback = MaterialTheme.colorScheme.outline
    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
        DonutChart(
            slices = state.byCategory.map { Slice(it.category?.let { c -> Color(c.color) } ?: fallback, it.amount) },
            size = 184.dp,
            thickness = 22.dp,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (state.mode == EntryType.EXPENSE) "Spent" else "Earned",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    Money.format(total, state.currency),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun CategoryLine(item: CategoryAmount, total: Long, currency: String, modifier: Modifier) {
    val share = if (total > 0) item.amount.toFloat() / total else 0f
    val overBudget = (item.category?.budget ?: 0L).let { if (it > 0) item.amount - it else 0L }
    Row(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(item.category, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.category?.name ?: "Uncategorized",
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(Money.format(item.amount, currency), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BudgetBar(
                    share,
                    Modifier.weight(1f),
                    height = 6.dp,
                    color = item.category?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline,
                )
                Text(
                    "%.0f%%".format(share * 100),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (overBudget > 0) {
                Text(
                    "${Money.format(overBudget, currency)} over its budget",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalMoneyColors.current.over,
                )
            }
        }
    }
}

@Composable
private fun PaceCard(state: StatsState) {
    fun money(cents: Long) = Money.format(cents, state.currency)
    Spacer(Modifier.height(10.dp))
    SectionCard(title = "Spending pace") {
        state.projected?.let { projected ->
            val over = state.budget > 0 && projected > state.budget
            Text(
                "About ${Money.formatShort(projected, state.currency)} by the end of the month",
                style = MaterialTheme.typography.titleMedium,
                color = if (over) LocalMoneyColors.current.over else MaterialTheme.colorScheme.onSurface,
            )
            if (state.budget > 0) {
                Text(
                    "${Money.formatShort(abs(projected - state.budget), state.currency)} " +
                        (if (over) "over" else "under") + " your budget",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        PaceChart(
            cumulative = state.cumulative,
            totalDays = state.totalDays,
            budget = state.budget,
            lineColor = MaterialTheme.colorScheme.primary,
            budgetColor = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendDot(MaterialTheme.colorScheme.primary, "Spent")
            if (state.budget > 0) LegendDot(MaterialTheme.colorScheme.outline, "Budget, spread evenly")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "${money(state.everydayPerDay)} a day on average, not counting recurring bills",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
