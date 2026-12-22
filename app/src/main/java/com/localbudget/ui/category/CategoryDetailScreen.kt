@file:OptIn(ExperimentalMaterial3Api::class)

package com.localbudget.ui.category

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.runtime.remember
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
import com.localbudget.data.Category
import com.localbudget.data.Entry
import com.localbudget.data.EntryType
import com.localbudget.domain.Money
import com.localbudget.domain.Periods
import com.localbudget.ui.appViewModel
import com.localbudget.ui.components.BarGroup
import com.localbudget.ui.components.BudgetBar
import com.localbudget.ui.components.CategoryBadge
import com.localbudget.ui.components.EmptyState
import com.localbudget.ui.components.EntryListItem
import com.localbudget.ui.components.MonthBars
import com.localbudget.ui.components.SectionCard
import com.localbudget.ui.components.SectionHeader
import com.localbudget.ui.components.groupedRow
import com.localbudget.ui.settings.CategoryDialog
import com.localbudget.ui.stats.recentMonths
import com.localbudget.ui.theme.LocalMoneyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

data class CategoryDetailState(
    val currency: String,
    /** Null for "Uncategorized" (also after the category was deleted). */
    val category: Category?,
    val periodLabel: String,
    val offset: Int,
    val amount: Long,
    /** Average of the previous months shown that have entries; null without any. */
    val usual: Long?,
    val months: List<BarGroup>,
    val entries: List<Entry>,
)

class CategoryDetailViewModel(
    private val container: AppContainer,
    private val categoryId: Long?,
    private val type: EntryType,
) : ViewModel() {
    private val repo = container.repository
    private val offset = container.periodOffset

    // The first state is loaded synchronously so that opening the page animates real content.
    val state: StateFlow<CategoryDetailState> =
        combine(repo.version, container.settings.state, offset) { _, settings, offset -> load(settings, offset) }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), load(container.settings.current, offset.value))

    private fun load(settings: AppSettings, offset: Int): CategoryDetailState {
        val today = LocalDate.now()
        val period = Periods.relative(today, settings.periodStartDay, offset)
        val entries = repo.entriesInCategory(type, categoryId, period.start, period.endInclusive)
        val months = recentMonths(today, settings.periodStartDay, offset) { p ->
            listOf(repo.entriesInCategory(type, categoryId, p.start, p.endInclusive).sumOf { it.amount })
        }
        val others = months.filter { it.offset < offset }.map { it.values.first() }.filter { it > 0 }
        return CategoryDetailState(
            currency = settings.currency,
            category = repo.categories().firstOrNull { it.id == categoryId },
            periodLabel = Periods.label(period),
            offset = offset,
            amount = entries.sumOf { it.amount },
            usual = if (others.isEmpty()) null else others.sum() / others.size,
            months = months,
            entries = entries,
        )
    }

    fun select(month: Int) { offset.value = month }
}

/** Everything about one category: this month's total and budget, the last months, and the entries behind it. */
@Composable
fun CategoryDetailScreen(categoryId: Long?, type: EntryType, onBack: () -> Unit, onOpenEntry: (Long) -> Unit) {
    val vm = appViewModel { CategoryDetailViewModel(it, categoryId, type) }
    val state by vm.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Category?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CategoryBadge(state.category, size = 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(state.category?.name ?: "Uncategorized", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    state.category?.let { category ->
                        IconButton(onClick = { editing = category }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit category and budget")
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item { AmountCard(state) }
            item {
                SectionCard {
                    MonthBars(state.months, listOf(MaterialTheme.colorScheme.primary), state.offset, vm::select)
                }
            }
            item { SectionHeader("Entries") }
            if (state.entries.isEmpty()) {
                item { EmptyState("No entries", "Nothing in this category for ${state.periodLabel}.") }
            }
            itemsIndexed(state.entries, key = { _, it -> it.id }) { i, entry ->
                EntryListItem(
                    entry,
                    state.currency,
                    onOpen = { onOpenEntry(entry.id) },
                    modifier = Modifier.groupedRow(i, state.entries.size),
                    showDate = true,
                    showCategory = false,
                )
            }
        }
    }

    editing?.let { CategoryDialog(initial = it, currency = state.currency, onDismiss = { editing = null }, onDeleted = onBack) }
}

@Composable
private fun AmountCard(state: CategoryDetailState) {
    val budget = state.category?.budget ?: 0L
    fun money(cents: Long) = Money.format(cents, state.currency)
    SectionCard {
        Text(state.periodLabel, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(money(state.amount), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
        state.usual?.let {
            Text(
                "Usually about ${Money.formatShort(it, state.currency)} a month",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (budget > 0) {
            val left = budget - state.amount
            Spacer(Modifier.height(12.dp))
            BudgetBar(state.amount.toFloat() / budget)
            Spacer(Modifier.height(8.dp))
            Text(
                if (left >= 0) {
                    "${money(left)} left of ${Money.formatShort(budget, state.currency)}"
                } else {
                    "${money(-left)} over the ${Money.formatShort(budget, state.currency)} budget"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (left < 0) LocalMoneyColors.current.over else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
