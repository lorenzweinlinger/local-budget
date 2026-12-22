@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.localbudget.ui.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.localbudget.AppContainer
import com.localbudget.data.Category
import com.localbudget.data.Entry
import com.localbudget.data.EntryType
import com.localbudget.data.NoteSuggestion
import com.localbudget.data.QuickFill
import com.localbudget.domain.Frequency
import com.localbudget.domain.Keypad
import com.localbudget.domain.Money
import com.localbudget.domain.Periods
import com.localbudget.domain.Recurrence
import com.localbudget.ui.LocalMessenger
import com.localbudget.ui.appContainer
import com.localbudget.ui.appViewModel
import com.localbudget.ui.components.CategoryGrid
import com.localbudget.ui.components.DatePickerFor
import com.localbudget.ui.components.TypeSwitch
import com.localbudget.ui.components.amountColor
import com.localbudget.ui.components.friendlyDate
import com.localbudget.ui.theme.LocalMoneyColors
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EntryForm(
    val loaded: Boolean = false,
    val id: Long = 0,
    val type: EntryType = EntryType.EXPENSE,
    val input: String = "",
    val categoryId: Long? = null,
    val note: String = "",
    val date: LocalDate = LocalDate.now(),
    val repeat: Frequency? = null,
    val recurringId: Long? = null,
) {
    val isNew: Boolean get() = id == 0L
    val amount: Long get() = Keypad.toCents(input)
}

/** What saving would do to the budget, shown while typing the amount. */
data class BudgetHint(val text: String, val over: Boolean)

class EntryViewModel(
    private val container: AppContainer,
    entryId: Long,
    initialType: EntryType,
) : ViewModel() {
    private val repo = container.repository

    // Loaded synchronously (a single-row lookup) so the screen is complete on its first frame
    // and screen transitions animate real content instead of an empty page.
    private val original: Entry? = if (entryId > 0) repo.entry(entryId) else null

    private val _form = MutableStateFlow(
        original?.let { existing ->
            EntryForm(
                loaded = true,
                id = existing.id,
                type = existing.type,
                input = Money.toInput(existing.amount),
                categoryId = existing.categoryId,
                note = existing.note,
                date = existing.date,
                recurringId = existing.recurringId,
            )
        } ?: EntryForm(loaded = true, type = initialType, categoryId = container.settings.lastCategory(initialType)),
    )
    val form: StateFlow<EntryForm> = _form

    val categories: StateFlow<List<Category>> = repo.observe { repo.categories() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.categories())

    /** Frequent entries offered for one-tap filling while the amount is still empty. */
    val quickFills: StateFlow<List<QuickFill>> = _form.map { it.type }.distinctUntilChanged()
        .map { type -> if (original == null) repo.quickFills(type, LocalDate.now().minusDays(120)) else emptyList() }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Notes used before that match what is being typed. */
    val noteSuggestions: StateFlow<List<NoteSuggestion>> = _form.map { it.type to it.note }.distinctUntilChanged()
        .map { (type, note) -> repo.noteSuggestions(type, note) }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val period = container.settings.current.let { Periods.containing(LocalDate.now(), it.periodStartDay) }
    private val spending = flow {
        val byCategory = repo.amountsByCategory(EntryType.EXPENSE, period.start, period.endInclusive)
            .associate { it.category?.id to it.amount }
        emit(byCategory to repo.budgetStatus(container.settings.current, period))
    }.flowOn(Dispatchers.IO)

    /** Only for new expenses in the current month; the category's own budget wins over the overall one. */
    val hint: StateFlow<BudgetHint?> = combine(_form, categories, spending) { form, categories, (byCategory, status) ->
        if (!form.isNew || form.type != EntryType.EXPENSE || form.amount <= 0 || form.date !in period) return@combine null
        val category = effectiveCategory(form, categories)
        val categoryBudget = category?.budget ?: 0L
        val (left, where) = when {
            category != null && categoryBudget > 0 ->
                categoryBudget - (byCategory[category.id] ?: 0L) - form.amount to " for ${category.name}"
            status != null -> status.left - form.amount to ""
            else -> return@combine null
        }
        val amount = Money.format(abs(left), container.settings.current.currency)
        if (left >= 0) BudgetHint("Leaves $amount$where this month", false) else BudgetHint("$amount over budget$where", true)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun fill(quick: QuickFill) = _form.update {
        it.copy(input = Money.toInput(quick.amount), note = quick.note, categoryId = quick.category.id)
    }
    fun useNote(suggestion: NoteSuggestion) = _form.update {
        it.copy(note = suggestion.note, categoryId = suggestion.categoryId ?: it.categoryId)
    }

    fun press(key: Char) = _form.update { it.copy(input = Keypad.press(it.input, key)) }
    fun setType(type: EntryType) = _form.update {
        if (it.type == type) it else it.copy(type = type, categoryId = container.settings.lastCategory(type))
    }
    fun setCategory(id: Long) = _form.update { it.copy(categoryId = id) }
    fun setNote(note: String) = _form.update { it.copy(note = note.take(200)) }
    fun setDate(date: LocalDate) = _form.update { it.copy(date = date) }
    fun setRepeat(repeat: Frequency?) = _form.update { it.copy(repeat = repeat) }

    /** The category that will be saved: the chosen one if valid for the type, else the first of that type. */
    fun effectiveCategory(form: EntryForm, categories: List<Category>): Category? {
        val ofType = categories.filter { it.type == form.type }
        return ofType.firstOrNull { it.id == form.categoryId } ?: ofType.firstOrNull()
    }

    suspend fun save(): Entry? {
        val f = _form.value
        if (f.amount <= 0) return null
        val category = effectiveCategory(f, categories.value)
        val entry = Entry(
            id = f.id,
            type = f.type,
            amount = f.amount,
            categoryId = category?.id,
            note = f.note.trim(),
            date = f.date,
            recurringId = f.recurringId,
            category = category,
        )
        val id = if (f.isNew && f.repeat != null) {
            repo.saveEntryWithRepeat(entry, f.repeat, 1)
        } else {
            repo.saveEntry(entry)
        }
        container.settings.setLastCategory(f.type, category?.id)
        return entry.copy(id = id)
    }

    /** Saves a copy of the entry being edited, dated today. */
    fun repeatToday(onSaved: (Long) -> Unit) {
        val entry = original ?: return
        viewModelScope.launch { onSaved(repo.saveEntry(entry.copy(id = 0, date = LocalDate.now(), recurringId = null))) }
    }

    fun delete(onDeleted: (Entry) -> Unit) {
        val entry = original ?: return
        viewModelScope.launch {
            repo.deleteEntry(entry.id)
            onDeleted(entry)
        }
    }
}

@Composable
fun EntryScreen(entryId: Long, initialType: EntryType, onDone: () -> Unit) {
    val vm = appViewModel { EntryViewModel(it, entryId, initialType) }
    val form by vm.form.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val messenger = LocalMessenger.current
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    if (!form.loaded) return
    val currency = container.settings.current.currency
    val selected = vm.effectiveCategory(form, categories)

    val save: () -> Unit = {
        if (!saving) {
            saving = true
            scope.launch(Dispatchers.Main.immediate) {
                val saved = vm.save()
                if (saved != null) {
                    val what = if (saved.type == EntryType.INCOME) "Income" else "Expense"
                    val amount = Money.format(saved.amount, currency)
                    if (form.isNew) {
                        messenger.show("$what of $amount added", "Undo") {
                            container.scope.launch(Dispatchers.Main.immediate) { container.repository.deleteEntry(saved.id) }
                        }
                    } else {
                        messenger.show("$what updated")
                    }
                    onDone()
                } else {
                    saving = false
                }
            }
        }
    }

    val quickFills by vm.quickFills.collectAsStateWithLifecycle()
    val hint by vm.hint.collectAsStateWithLifecycle()
    val noteSuggestions by vm.noteSuggestions.collectAsStateWithLifecycle()
    var noteFocused by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { TypeSwitch(form.type, vm::setType, Modifier.fillMaxWidth().padding(end = 12.dp)) },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(Icons.Default.Close, contentDescription = "Close") }
                },
                actions = {
                    if (!form.isNew) {
                        IconButton(onClick = {
                            vm.repeatToday { id ->
                                messenger.show("Added again for today", "Undo") {
                                    container.scope.launch { container.repository.deleteEntry(id) }
                                }
                                onDone()
                            }
                        }) { Icon(Icons.Default.ContentCopy, contentDescription = "Add again today") }
                        IconButton(onClick = {
                            vm.delete { deleted ->
                                messenger.show("Entry deleted", "Undo") {
                                    container.scope.launch(Dispatchers.Main.immediate) { container.repository.restoreEntry(deleted) }
                                }
                                onDone()
                            }
                        }) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
                    }
                },
            )
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            val compact = maxHeight < 680.dp
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                AmountDisplay(form, currency, compact)
                // One slot of fixed height, so nothing below it moves while typing.
                Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
                    val current = hint
                    if (form.input.isEmpty()) {
                        QuickFillRow(quickFills, currency, vm::fill)
                    } else if (current != null) {
                        Text(
                            current.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (current.over) LocalMoneyColors.current.over else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp),
                ) {
                    CategoryGrid(categories.filter { it.type == form.type }, selected?.id, vm::setCategory, badgeSize = if (compact) 32.dp else 42.dp)
                    if (form.recurringId != null) {
                        Text(
                            "Booked by a recurring item. Changes here only affect this entry.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
                if (noteFocused && noteSuggestions.isNotEmpty()) {
                    SuggestionRow(noteSuggestions) { vm.useNote(it); focusManager.clearFocus() }
                }
                Row(
                    modifier = Modifier.padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NoteField(form.note, vm::setNote, onFocus = { noteFocused = it }, Modifier.weight(1f))
                    DetailPill(onClick = { showDatePicker = true }) {
                        Icon(Icons.Default.DateRange, contentDescription = "Date", modifier = Modifier.size(18.dp))
                        Text(friendlyDate(form.date), style = MaterialTheme.typography.labelLarge)
                    }
                    if (form.isNew) RepeatPill(form.repeat, vm::setRepeat)
                }
                if (!WindowInsets.isImeVisible) {
                    NumberPad(onKey = vm::press, keyHeight = if (compact) 44.dp else 54.dp)
                }
                Button(
                    onClick = save,
                    enabled = form.amount > 0 && !saving,
                    modifier = Modifier.fillMaxWidth().padding(vertical = if (compact) 8.dp else 12.dp)
                        .height(if (compact) 48.dp else 56.dp).testTag("save"),
                ) {
                    // Naming the category here makes a wrong preselected one hard to miss.
                    Text(
                        if (!form.isNew) "Save changes" else "Add" + (selected?.let { " to ${it.name}" } ?: ""),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (showDatePicker) {
        DatePickerFor(form.date, onDismiss = { showDatePicker = false }, onPick = vm::setDate)
    }
}

private val decimalSeparator: Char get() = DecimalFormatSymbols.getInstance().decimalSeparator

@Composable
private fun AmountDisplay(form: EntryForm, currency: String, compact: Boolean) {
    val sign = if (form.input.isEmpty()) "" else if (form.type == EntryType.INCOME) "+" else "−"
    val number = form.input.ifEmpty { "0" }.replace(Keypad.DECIMAL, decimalSeparator)
    Text(
        text = sign + Money.withSymbol(number, currency),
        style = if (compact) MaterialTheme.typography.displaySmall else MaterialTheme.typography.displayLarge,
        fontWeight = FontWeight.SemiBold,
        color = if (form.input.isEmpty()) MaterialTheme.colorScheme.outline else amountColor(form.type),
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = Modifier.fillMaxWidth().padding(top = if (compact) 0.dp else 8.dp).testTag("amount"),
    )
}

@Composable
private fun QuickFillRow(items: List<QuickFill>, currency: String, onPick: (QuickFill) -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { item ->
            SuggestionChip(
                onClick = { onPick(item) },
                label = {
                    Text("${item.category.emoji} ${item.note.ifBlank { item.category.name }} ${Money.format(item.amount, currency)}")
                },
            )
        }
    }
}

@Composable
private fun SuggestionRow(items: List<NoteSuggestion>, onPick: (NoteSuggestion) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { SuggestionChip(onClick = { onPick(it) }, label = { Text(it.note, maxLines = 1) }) }
    }
}

private val PillHeight = 44.dp
private val PillShape = RoundedCornerShape(14.dp)

@Composable
private fun NoteField(note: String, onChange: (String) -> Unit, onFocus: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val focusManager = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = note,
        onValueChange = onChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        modifier = modifier.testTag("note").onFocusChanged { onFocus(it.isFocused) },
        decorationBox = { field ->
            Row(
                modifier = Modifier.fillMaxWidth().height(PillHeight).clip(PillShape).background(colors.surfaceContainerHigh)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (note.isEmpty()) Text("Add a note", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                    field()
                }
            }
        },
    )
}

@Composable
private fun DetailPill(
    onClick: () -> Unit,
    highlighted: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = PillShape,
        color = if (highlighted) colors.secondaryContainer else colors.surfaceContainerHigh,
        contentColor = if (highlighted) colors.onSecondaryContainer else colors.onSurface,
    ) {
        Row(
            modifier = Modifier.height(PillHeight).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

@Composable
private fun RepeatPill(repeat: Frequency?, onChange: (Frequency?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        DetailPill(onClick = { open = true }, highlighted = repeat != null) {
            Icon(Icons.Default.Autorenew, contentDescription = "Repeat", modifier = Modifier.size(18.dp))
            if (repeat != null) Text(Recurrence.describe(repeat, 1), style = MaterialTheme.typography.labelLarge)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Doesn't repeat") }, onClick = { onChange(null); open = false })
            Frequency.entries.forEach { f ->
                DropdownMenuItem(
                    text = { Text("Repeat ${Recurrence.describe(f, 1).lowercase()}") },
                    onClick = { onChange(f); open = false },
                )
            }
        }
    }
}

@Composable
private fun NumberPad(onKey: (Char) -> Unit, keyHeight: Dp, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val rows = listOf("123", "456", "789", "" + Keypad.DECIMAL + "0" + Keypad.BACKSPACE)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { key ->
                    Surface(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onKey(key)
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.weight(1f).height(keyHeight).testTag("key_$key"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            when (key) {
                                Keypad.BACKSPACE ->
                                    Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = "Delete digit")
                                Keypad.DECIMAL ->
                                    Text(decimalSeparator.toString(), style = MaterialTheme.typography.headlineSmall)
                                else -> Text(key.toString(), style = MaterialTheme.typography.headlineSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
