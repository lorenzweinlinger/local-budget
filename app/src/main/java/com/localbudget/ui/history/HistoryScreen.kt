@file:OptIn(ExperimentalMaterial3Api::class)

package com.localbudget.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.localbudget.AppContainer
import com.localbudget.data.Entry
import com.localbudget.data.EntryType
import com.localbudget.domain.Money
import com.localbudget.domain.Periods
import com.localbudget.ui.appViewModel
import com.localbudget.ui.components.EmptyState
import com.localbudget.ui.components.EntryListItem
import com.localbudget.ui.components.LabeledAmount
import com.localbudget.ui.components.PeriodTopBar
import com.localbudget.ui.components.friendlyDate
import com.localbudget.ui.components.groupedRow
import com.localbudget.ui.theme.LocalMoneyColors
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class DayGroup(val date: LocalDate, val entries: List<Entry>) {
    val net: Long get() = entries.sumOf { if (it.type == EntryType.INCOME) it.amount else -it.amount }
}

data class HistoryState(
    val loaded: Boolean = false,
    val currency: String = "EUR",
    val periodLabel: String = "",
    val offset: Int = 0,
    val searching: Boolean = false,
    val query: String = "",
    val filter: EntryType? = null,
    val days: List<DayGroup> = emptyList(),
    val income: Long = 0,
    val expense: Long = 0,
)

class HistoryViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.repository
    private val offset = container.periodOffset
    private val searching = MutableStateFlow(false)
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow<EntryType?>(null)

    val state: StateFlow<HistoryState> = combine(
        combine(repo.version, container.settings.state) { _, s -> s },
        offset, searching, query, filter,
    ) { settings, offset, searching, query, filter ->
        val period = Periods.relative(LocalDate.now(), settings.periodStartDay, offset)
        val all = if (searching && query.isNotBlank()) {
            repo.search(query)
        } else {
            repo.entries(period.start, period.endInclusive)
        }
        val shown = if (filter == null) all else all.filter { it.type == filter }
        HistoryState(
            loaded = true,
            currency = settings.currency,
            periodLabel = Periods.label(period),
            offset = offset,
            searching = searching,
            query = query,
            filter = filter,
            days = shown.groupBy { it.date }.map { (date, entries) -> DayGroup(date, entries) },
            income = all.filter { it.type == EntryType.INCOME }.sumOf { it.amount },
            expense = all.filter { it.type == EntryType.EXPENSE }.sumOf { it.amount },
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryState())

    fun shift(by: Int) = offset.update { it + by }
    fun resetPeriod() { offset.value = 0 }
    fun setSearching(on: Boolean) {
        searching.value = on
        if (!on) query.value = ""
    }
    fun setQuery(text: String) { query.value = text }
    /** Shows only [type], or everything again if it was already selected. */
    fun toggleFilter(type: EntryType) = filter.update { if (it == type) null else type }
}

@Composable
fun HistoryScreen(onOpenEntry: (Long) -> Unit) {
    val vm = appViewModel { HistoryViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            if (state.searching) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                TopAppBar(
                    title = {
                        TextField(
                            value = state.query,
                            onValueChange = vm::setQuery,
                            placeholder = { Text("Search notes and categories") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { vm.setSearching(false) }) {
                            Icon(Icons.Default.Close, contentDescription = "Close search")
                        }
                    },
                )
            } else {
                PeriodTopBar(state.periodLabel, state.offset, onShift = vm::shift, onReset = vm::resetPeriod) {
                    IconButton(onClick = { vm.setSearching(true) }) {
                        Icon(Icons.Default.Search, contentDescription = "Search")
                    }
                }
            }
        },
    ) { padding ->
        if (!state.loaded) return@Scaffold
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TotalFilter(
                        "Income", Money.format(state.income, state.currency), LocalMoneyColors.current.income,
                        selected = state.filter == EntryType.INCOME, modifier = Modifier.weight(1f),
                    ) { vm.toggleFilter(EntryType.INCOME) }
                    TotalFilter(
                        "Expenses", Money.format(state.expense, state.currency), MaterialTheme.colorScheme.onSurface,
                        selected = state.filter == EntryType.EXPENSE, modifier = Modifier.weight(1f),
                    ) { vm.toggleFilter(EntryType.EXPENSE) }
                }
            }

            if (state.days.isEmpty()) {
                item {
                    EmptyState(
                        title = if (state.searching) "No matches" else "No entries",
                        message = if (state.searching) {
                            "Try a different word."
                        } else {
                            "Nothing recorded in this period yet."
                        },
                    )
                }
            }

            state.days.forEach { day ->
                item(key = "d" + day.date.toEpochDay()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 32.dp, top = 16.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            friendlyDate(day.date),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        Text(
                            Money.format(day.net, state.currency, showPlus = true),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                itemsIndexed(day.entries, key = { _, it -> "e" + it.id }) { i, entry ->
                    EntryListItem(
                        entry,
                        state.currency,
                        onOpen = { onOpenEntry(entry.id) },
                        modifier = Modifier.groupedRow(i, day.entries.size),
                    )
                }
            }
        }
    }
}

/** A total that doubles as a filter: tap it to see only these entries, tap again for all. */
@Composable
private fun TotalFilter(
    label: String,
    value: String,
    color: Color,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (selected) scheme.secondaryContainer else Color.Transparent)
            .border(1.dp, if (selected) Color.Transparent else scheme.outlineVariant, shape)
            .toggleable(value = selected, role = Role.Checkbox) { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LabeledAmount(label, value, color, MaterialTheme.typography.titleSmall, Modifier.weight(1f))
        Icon(
            if (selected) Icons.Default.Close else Icons.Default.FilterList,
            contentDescription = if (selected) "Show all" else "Show only ${label.lowercase()}",
            modifier = Modifier.size(18.dp),
            tint = scheme.onSurfaceVariant,
        )
    }
}
