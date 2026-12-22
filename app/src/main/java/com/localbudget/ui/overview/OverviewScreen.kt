@file:OptIn(ExperimentalMaterial3Api::class)

package com.localbudget.ui.overview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.localbudget.AppContainer
import com.localbudget.data.AppSettings
import com.localbudget.data.BudgetStatus
import com.localbudget.data.Category
import com.localbudget.data.DueBill
import com.localbudget.data.Entry
import com.localbudget.data.EntryType
import com.localbudget.data.Totals
import com.localbudget.domain.Money
import com.localbudget.domain.Periods
import com.localbudget.ui.appViewModel
import com.localbudget.ui.components.BudgetBar
import com.localbudget.ui.components.BudgetDialog
import com.localbudget.ui.components.CategoryBadge
import com.localbudget.ui.components.EmptyState
import com.localbudget.ui.components.EntryListItem
import com.localbudget.ui.components.LabeledAmount
import com.localbudget.ui.components.SectionCard
import com.localbudget.ui.components.SectionHeader
import com.localbudget.ui.components.dueLabel
import com.localbudget.ui.components.groupedRow
import com.localbudget.ui.theme.LocalMoneyColors
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

data class CategoryBudget(val category: Category, val spent: Long) {
    val budget: Long get() = category.budget ?: 0L
}

data class OverviewState(
    val loaded: Boolean = false,
    val currency: String = "EUR",
    val periodLabel: String = "",
    val totals: Totals = Totals(0, 0),
    /** Null when no monthly budget is set. */
    val budget: BudgetStatus? = null,
    val categoryBudgets: List<CategoryBudget> = emptyList(),
    val upcoming: List<DueBill> = emptyList(),
    val recent: List<Entry> = emptyList(),
)

private const val UPCOMING_DAYS = 14L

class OverviewViewModel(private val container: AppContainer) : ViewModel() {
    val state: StateFlow<OverviewState> =
        combine(container.repository.version, container.settings.state) { _, settings -> load(settings) }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initialState())

    /** The title is known before anything is loaded, so it is there from the first frame. */
    private fun initialState(): OverviewState {
        val startDay = container.settings.state.value.periodStartDay
        return OverviewState(periodLabel = Periods.label(Periods.containing(LocalDate.now(), startDay)))
    }

    private fun load(settings: AppSettings): OverviewState {
        val repo = container.repository
        val today = LocalDate.now()
        val period = Periods.containing(today, settings.periodStartDay)
        val spentByCategory = repo.amountsByCategory(EntryType.EXPENSE, period.start, period.endInclusive)
            .associate { it.category?.id to it.amount }
        val categoryBudgets = repo.categories()
            .filter { it.type == EntryType.EXPENSE && (it.budget ?: 0) > 0 }
            .map { CategoryBudget(it, spentByCategory[it.id] ?: 0L) }
            .sortedByDescending { it.spent.toDouble() / it.budget }
        return OverviewState(
            loaded = true,
            currency = settings.currency,
            periodLabel = Periods.label(period),
            totals = repo.totals(period.start, period.endInclusive),
            budget = repo.budgetStatus(settings, period, today),
            categoryBudgets = categoryBudgets,
            upcoming = repo.dueBills(EntryType.EXPENSE, today.plusDays(UPCOMING_DAYS)),
            recent = repo.recentEntries(6),
        )
    }

    fun setBudget(cents: Long) = container.settings.update { it.copy(monthlyBudget = cents) }
}

@Composable
fun OverviewScreen(
    onOpenEntry: (Long) -> Unit,
    onOpenCategory: (Category) -> Unit,
    onShowHistory: () -> Unit,
    onShowStats: () -> Unit,
    onShowBills: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val vm = appViewModel { OverviewViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    var editBudget by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.periodLabel) },
                actions = {
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, contentDescription = "Settings") }
                },
            )
        },
    ) { padding ->
        if (!state.loaded) return@Scaffold
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item { HeroCard(state, onEditBudget = { editBudget = true }) }
            if (state.totals.income > 0 || state.totals.expense > 0) {
                item { MonthCard(state, onShowStats) }
            }
            if (state.upcoming.isNotEmpty()) {
                item { UpcomingCard(state.upcoming, state.currency, onShowBills) }
            }

            if (state.categoryBudgets.isNotEmpty()) {
                item { SectionHeader("Category budgets") }
                itemsIndexed(state.categoryBudgets, key = { _, it -> "cb" + it.category.id }) { i, item ->
                    CategoryBudgetRow(
                        item,
                        state.currency,
                        Modifier.groupedRow(i, state.categoryBudgets.size).clickable { onOpenCategory(item.category) },
                    )
                }
            }

            item { SectionHeader("Recent", action = if (state.recent.isEmpty()) null else "All", onAction = onShowHistory) }
            if (state.recent.isEmpty()) {
                item {
                    EmptyState(
                        title = "Nothing here yet",
                        message = "Tap + to record your first expense or income. Everything is stored only on this phone.",
                    )
                }
            } else {
                itemsIndexed(state.recent, key = { _, it -> "e" + it.id }) { i, entry ->
                    EntryListItem(
                        entry,
                        state.currency,
                        onOpen = { onOpenEntry(entry.id) },
                        modifier = Modifier.groupedRow(i, state.recent.size),
                        showDate = true,
                    )
                }
            }
        }
    }

    if (editBudget) {
        BudgetDialog(
            initial = state.budget?.budget ?: 0L,
            currency = state.currency,
            onDismiss = { editBudget = false },
            onSave = { vm.setBudget(it); editBudget = false },
        )
    }
}

/** The one number to check before buying something: what is left to spend, or the balance without a budget. */
@Composable
private fun HeroCard(state: OverviewState, onEditBudget: () -> Unit) {
    val content = MaterialTheme.colorScheme.onPrimaryContainer
    val budget = state.budget
    fun money(cents: Long) = Money.format(cents, state.currency)
    SectionCard(
        color = MaterialTheme.colorScheme.primaryContainer,
        onClick = if (budget != null) onEditBudget else null,
    ) {
        val over = budget != null && budget.left < 0
        Text(
            when {
                budget == null -> "Balance"
                over -> "Over budget by"
                else -> "Left to spend"
            },
            style = MaterialTheme.typography.titleSmall,
            color = content,
        )
        Text(
            money(if (budget == null) state.totals.balance else abs(budget.left)),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (over) LocalMoneyColors.current.over else content,
            maxLines = 1,
        )
        if (budget == null) {
            Text(
                "Set a budget to see how much you can still spend each day.",
                style = MaterialTheme.typography.bodyMedium,
                color = content,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onEditBudget) { Text("Set a monthly budget") }
            return@SectionCard
        }
        val days = if (budget.daysLeft == 1) "Last day of the month" else "${budget.daysLeft} days to go"
        Text(
            if (budget.perDay > 0) "${money(budget.perDay)} a day · $days" else days,
            style = MaterialTheme.typography.bodyLarge,
            color = content,
        )
        Spacer(Modifier.height(14.dp))
        BudgetBar(
            fraction = budget.spentFraction,
            reserved = budget.billsFraction,
            height = 12.dp,
            trackColor = content.copy(alpha = 0.14f),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            buildString {
                append("${money(budget.spent)} spent")
                if (budget.billsDue > 0) append(" + ${money(budget.billsDue)} bills to come")
                append(" of ${Money.formatShort(budget.budget, state.currency)}")
            },
            style = MaterialTheme.typography.bodySmall,
            color = content,
        )
    }
}

@Composable
private fun MonthCard(state: OverviewState, onClick: () -> Unit) {
    SectionCard(onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val style = MaterialTheme.typography.titleSmall
            LabeledAmount(
                "Income", Money.format(state.totals.income, state.currency),
                LocalMoneyColors.current.income, style, Modifier.weight(1f),
            )
            LabeledAmount(
                "Expenses", Money.format(state.totals.expense, state.currency),
                MaterialTheme.colorScheme.onSurface, style, Modifier.weight(1f),
            )
            // Without a budget the balance is already the big number above.
            if (state.budget != null) LabeledAmount(
                "Balance", Money.format(state.totals.balance, state.currency, showPlus = true),
                MaterialTheme.colorScheme.onSurface, style, Modifier.weight(1f),
            )
        }
    }
}

/** Upcoming bills in one small card, so they don't push everything else off the screen. */
@Composable
private fun UpcomingCard(upcoming: List<DueBill>, currency: String, onClick: () -> Unit) {
    SectionCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    (if (upcoming.size == 1) "1 bill" else "${upcoming.size} bills") + " in the next $UPCOMING_DAYS days",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                val names = upcoming.take(3).joinToString(" · ") {
                    val due = dueLabel(it.date)
                    "${it.item.name} " + if (due.first().isDigit()) due else due.lowercase()
                }
                Text(
                    names,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                Money.format(upcoming.sumOf { it.item.amount }, currency),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CategoryBudgetRow(item: CategoryBudget, currency: String, modifier: Modifier) {
    val left = item.budget - item.spent
    Row(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(item.category, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(
                    item.category.name,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (left >= 0) "${Money.formatShort(left, currency)} left" else "${Money.formatShort(-left, currency)} over",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (left < 0) LocalMoneyColors.current.over else MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(6.dp))
            BudgetBar(item.spent.toFloat() / item.budget, height = 6.dp)
        }
    }
}
