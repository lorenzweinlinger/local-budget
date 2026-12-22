@file:OptIn(ExperimentalMaterial3Api::class)

package com.localbudget.ui.bills

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.localbudget.AppContainer
import com.localbudget.data.EntryType
import com.localbudget.data.Recurring
import com.localbudget.domain.Money
import com.localbudget.domain.Periods
import com.localbudget.domain.Recurrence
import com.localbudget.ui.appViewModel
import com.localbudget.ui.components.CategoryBadge
import com.localbudget.ui.components.EmptyState
import com.localbudget.ui.components.SectionCard
import com.localbudget.ui.components.SectionHeader
import com.localbudget.ui.components.amountColor
import com.localbudget.ui.components.dueLabel
import com.localbudget.ui.components.groupedRow
import com.localbudget.ui.components.signedAmount
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

data class BillsState(
    val loaded: Boolean = false,
    val currency: String = "EUR",
    val expenses: List<Recurring> = emptyList(),
    val income: List<Recurring> = emptyList(),
    /** Bills not booked yet in the current month. */
    val stillDue: Long = 0,
) {
    val monthlyCosts: Long get() = expenses.filter { it.active }.sumOf { it.monthlyEquivalent }
    val monthlyIncome: Long get() = income.filter { it.active }.sumOf { it.monthlyEquivalent }
}

class BillsViewModel(container: AppContainer) : ViewModel() {
    private val repo = container.repository

    val state: StateFlow<BillsState> = combine(repo.version, container.settings.state) { _, settings ->
        val all = repo.recurring().sortedWith(
            compareBy<Recurring>({ !it.active }, { it.nextDate ?: LocalDate.MAX }),
        )
        BillsState(
            loaded = true,
            currency = settings.currency,
            expenses = all.filter { it.type == EntryType.EXPENSE },
            income = all.filter { it.type == EntryType.INCOME },
            stillDue = repo.dueBills(
                EntryType.EXPENSE,
                Periods.containing(LocalDate.now(), settings.periodStartDay).endInclusive,
            ).sumOf { it.item.amount },
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BillsState())
}

@Composable
fun BillsScreen(onAdd: () -> Unit, onOpen: (Long) -> Unit) {
    val vm = appViewModel { BillsViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Bills & income") },
                actions = {
                    FilledTonalButton(
                        onClick = onAdd,
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                        modifier = Modifier.padding(end = 12.dp).testTag("add_recurring"),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text("New")
                    }
                },
            )
        },
    ) { padding ->
        if (!state.loaded) return@Scaffold
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            if (state.expenses.isNotEmpty() || state.income.isNotEmpty()) {
                item { SummaryCard(state) }
            } else {
                item {
                    EmptyState(
                        title = "No recurring items",
                        message = "Add rent, subscriptions, insurance or your salary. " +
                            "They are booked automatically on their due date, so you never have to enter them again.",
                    )
                }
            }
            if (state.expenses.isNotEmpty()) {
                item { SectionHeader("Bills & subscriptions") }
                itemsIndexed(state.expenses, key = { _, it -> it.id }) { i, item ->
                    RecurringRow(item, state.currency, Modifier.groupedRow(i, state.expenses.size).clickable { onOpen(item.id) })
                }
            }
            if (state.income.isNotEmpty()) {
                item { SectionHeader("Regular income") }
                itemsIndexed(state.income, key = { _, it -> it.id }) { i, item ->
                    RecurringRow(item, state.currency, Modifier.groupedRow(i, state.income.size).clickable { onOpen(item.id) })
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(state: BillsState) {
    fun money(cents: Long) = Money.format(cents, state.currency)
    val content = MaterialTheme.colorScheme.onSecondaryContainer
    SectionCard(color = MaterialTheme.colorScheme.secondaryContainer) {
        Text("Fixed costs per month", style = MaterialTheme.typography.titleSmall, color = content)
        Text(
            money(state.monthlyCosts),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1,
        )
        val details = buildList {
            if (state.stillDue > 0) add("${money(state.stillDue)} still to be booked this month")
            if (state.monthlyIncome > 0) {
                add("${money(state.monthlyIncome - state.monthlyCosts)} left of ${money(state.monthlyIncome)} fixed income")
            }
        }
        details.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = content) }
    }
}

@Composable
private fun RecurringRow(item: Recurring, currency: String, modifier: Modifier) {
    Row(
        modifier = modifier
            .alpha(if (item.active) 1f else 0.5f)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CategoryBadge(item.category)
        Column(Modifier.weight(1f)) {
            Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val next = item.nextDate
            val status = when {
                !item.active -> "Paused"
                next == null -> "Ended"
                else -> dueLabel(next)
            }
            Text(
                Recurrence.describe(item.frequency, item.every) + " · " + status,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            signedAmount(item.type, item.amount, currency),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = amountColor(item.type),
        )
    }
}
