@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.localbudget.ui.bills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.localbudget.AppContainer
import com.localbudget.data.Category
import com.localbudget.data.EntryType
import com.localbudget.data.Recurring
import com.localbudget.domain.Frequency
import com.localbudget.domain.Money
import com.localbudget.domain.Recurrence
import com.localbudget.ui.LocalMessenger
import com.localbudget.ui.appContainer
import com.localbudget.ui.appViewModel
import com.localbudget.ui.components.CategoryGrid
import com.localbudget.ui.components.DatePickerFor
import com.localbudget.ui.components.TypeSwitch
import com.localbudget.ui.components.currencyPrefix
import com.localbudget.ui.components.currencySuffix
import com.localbudget.ui.components.friendlyDate
import com.localbudget.ui.components.isAmountInput
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecurringForm(
    val loaded: Boolean = false,
    val name: String = "",
    val amountText: String = "",
    val type: EntryType = EntryType.EXPENSE,
    val categoryId: Long? = null,
    val frequency: Frequency = Frequency.MONTHLY,
    val every: Int = 1,
    val nextDate: LocalDate = LocalDate.now(),
    val endDate: LocalDate? = null,
    val active: Boolean = true,
) {
    val amount: Long get() = Money.parse(amountText) ?: 0L
    val valid: Boolean get() = name.isNotBlank() && amount > 0
}

class RecurringEditorViewModel(private val container: AppContainer, private val id: Long) : ViewModel() {
    private val repo = container.repository

    // Loaded synchronously so the screen is complete on its first frame (see EntryViewModel).
    private val original: Recurring? = if (id > 0) repo.recurring(id) else null

    private val _form = MutableStateFlow(
        original?.let { existing ->
            RecurringForm(
                loaded = true,
                name = existing.name,
                amountText = Money.toInput(existing.amount),
                type = existing.type,
                categoryId = existing.categoryId,
                frequency = existing.frequency,
                every = existing.every,
                nextDate = existing.nextDate ?: LocalDate.now(),
                endDate = existing.endDate,
                active = existing.active,
            )
        } ?: RecurringForm(loaded = true),
    )
    val form: StateFlow<RecurringForm> = _form

    val categories: StateFlow<List<Category>> = repo.observe { repo.categories() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.categories())

    val isNew: Boolean get() = id == 0L

    fun update(transform: (RecurringForm) -> RecurringForm) = _form.update(transform)

    fun effectiveCategory(form: RecurringForm, categories: List<Category>): Category? {
        val ofType = categories.filter { it.type == form.type }
        return ofType.firstOrNull { it.id == form.categoryId } ?: ofType.firstOrNull()
    }

    suspend fun save(): Boolean {
        val f = _form.value
        if (!f.valid) return false
        val old = original
        // If the schedule changed, restart the series from the chosen next date.
        val scheduleChanged = old == null || old.frequency != f.frequency || old.every != f.every || old.nextDate != f.nextDate
        val item = Recurring(
            id = id,
            name = f.name.trim(),
            type = f.type,
            amount = f.amount,
            categoryId = effectiveCategory(f, categories.value)?.id,
            frequency = f.frequency,
            every = f.every,
            startDate = if (scheduleChanged) f.nextDate else old!!.startDate,
            endDate = f.endDate,
            postedCount = if (scheduleChanged) 0 else old!!.postedCount,
            active = f.active,
        )
        repo.saveRecurring(item)
        // Book it right away if the first date is today or in the past.
        repo.processRecurring()
        return true
    }

    suspend fun delete() {
        if (id > 0) repo.deleteRecurring(id)
    }
}

@Composable
fun RecurringEditorScreen(recurringId: Long, onDone: () -> Unit) {
    val vm = appViewModel { RecurringEditorViewModel(it, recurringId) }
    val form by vm.form.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val messenger = LocalMessenger.current
    val currency = appContainer().settings.current.currency
    val scope = rememberCoroutineScope()
    var pickNext by rememberSaveable { mutableStateOf(false) }
    var pickEnd by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    if (!form.loaded) return
    val selected = vm.effectiveCategory(form, categories)

    val save: () -> Unit = {
        scope.launch(Dispatchers.Main.immediate) {
            if (vm.save()) {
                messenger.show(if (vm.isNew) "Recurring item added" else "Recurring item saved")
                onDone()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    TypeSwitch(
                        form.type,
                        onChange = { type -> vm.update { if (it.type == type) it else it.copy(type = type, categoryId = null) } },
                        Modifier.fillMaxWidth().padding(end = 12.dp),
                    )
                },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.Default.Close, contentDescription = "Close") } },
                actions = {
                    if (!vm.isNew) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                    }
                },
            )
        },
        bottomBar = {
            Button(
                onClick = save,
                enabled = form.valid,
                modifier = Modifier.navigationBarsPadding().imePadding().fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp).height(56.dp).testTag("save_recurring"),
            ) {
                Text(if (vm.isNew) "Add recurring item" else "Save", style = MaterialTheme.typography.titleMedium)
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
                OutlinedTextField(
                    value = form.name,
                    onValueChange = { v -> vm.update { it.copy(name = v.take(60)) } },
                    label = { Text("Name") },
                    placeholder = { Text(if (form.type == EntryType.EXPENSE) "Rent, gym, …" else "Salary, …", maxLines = 1) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    modifier = Modifier.weight(1.4f),
                )
                OutlinedTextField(
                    value = form.amountText,
                    onValueChange = { v -> if (isAmountInput(v)) vm.update { it.copy(amountText = v) } },
                    label = { Text("Amount") },
                    prefix = currencyPrefix(currency),
                    suffix = currencySuffix(currency),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    modifier = Modifier.weight(1f),
                )
            }

            EditorLabel("Category")
            CategoryGrid(
                categories.filter { it.type == form.type },
                selected?.id,
                onSelect = { id -> vm.update { it.copy(categoryId = id) } },
            )

            EditorLabel("Repeats")
            RepeatPicker(form.frequency, form.every) { frequency, every ->
                vm.update { it.copy(frequency = frequency, every = every) }
            }

            Spacer(Modifier.height(8.dp))
            EditorRow("Next date", "Missed dates are booked too if this is in the past.".takeIf { form.nextDate.isBefore(LocalDate.now()) }) {
                TextButton(onClick = { pickNext = true }) { Text(friendlyDate(form.nextDate)) }
            }
            EditorRow("Ends") {
                if (form.endDate != null) {
                    IconButton(onClick = { vm.update { it.copy(endDate = null) } }) {
                        Icon(Icons.Default.Close, contentDescription = "Never ends")
                    }
                }
                TextButton(onClick = { pickEnd = true }) { Text(form.endDate?.let(::friendlyDate) ?: "Never") }
            }
            if (!vm.isNew) {
                EditorRow("Active", "Paused items are not booked.") {
                    Switch(checked = form.active, onCheckedChange = { v -> vm.update { it.copy(active = v) } })
                }
            }
            Text(
                "Booked automatically on each due date, so you never have to enter it again.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
    }

    if (pickNext) {
        DatePickerFor(form.nextDate, onDismiss = { pickNext = false }) { d -> vm.update { it.copy(nextDate = d) } }
    }
    if (pickEnd) {
        DatePickerFor(form.endDate ?: form.nextDate.plusYears(1), onDismiss = { pickEnd = false }) { d ->
            vm.update { it.copy(endDate = d) }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete “${form.name}”?") },
            text = { Text("No more entries will be created. Entries that were already booked are kept.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch(Dispatchers.Main.immediate) {
                        vm.delete()
                        messenger.show("Recurring item deleted")
                        onDone()
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EditorLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
private fun EditorRow(label: String, hint: String? = null, control: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        control()
    }
}

private val repeatPresets = listOf(Frequency.WEEKLY to 1, Frequency.MONTHLY to 1, Frequency.MONTHLY to 3, Frequency.YEARLY to 1)

/** One tap for the usual intervals; "Custom" opens a stepper for everything else. */
@Composable
private fun RepeatPicker(frequency: Frequency, every: Int, onChange: (Frequency, Int) -> Unit) {
    var custom by rememberSaveable { mutableStateOf((frequency to every) !in repeatPresets) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeatPresets.forEach { (f, n) ->
            FilterChip(
                selected = !custom && f == frequency && n == every,
                onClick = { custom = false; onChange(f, n) },
                label = { Text(Recurrence.describe(f, n)) },
            )
        }
        FilterChip(
            selected = custom,
            onClick = { custom = true },
            label = { Text(if (custom) Recurrence.describe(frequency, every) else "Custom") },
        )
    }
    if (custom) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Every", modifier = Modifier.padding(end = 4.dp))
            IconButton(onClick = { onChange(frequency, (every - 1).coerceAtLeast(1)) }) {
                Icon(Icons.Default.Remove, contentDescription = "Shorter interval")
            }
            Text(every.toString(), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { onChange(frequency, (every + 1).coerceAtMost(52)) }) {
                Icon(Icons.Default.Add, contentDescription = "Longer interval")
            }
            Spacer(Modifier.width(4.dp))
            FrequencyPicker(frequency, every) { onChange(it, every) }
        }
    }
}

@Composable
private fun FrequencyPicker(frequency: Frequency, every: Int, onChange: (Frequency) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val plural = every > 1
    fun label(f: Frequency) = when (f) {
        Frequency.WEEKLY -> if (plural) "weeks" else "week"
        Frequency.MONTHLY -> if (plural) "months" else "month"
        Frequency.YEARLY -> if (plural) "years" else "year"
    }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text(label(frequency))
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Frequency.entries.forEach { f ->
                DropdownMenuItem(text = { Text(label(f)) }, onClick = { onChange(f); open = false })
            }
        }
    }
}
