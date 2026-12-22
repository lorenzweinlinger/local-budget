package com.localbudget.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.localbudget.domain.Money

private val AMOUNT_INPUT = Regex("""\d{0,9}([.,]\d{0,2})?""")

/** Whether [text] can be (the start of) an amount typed on the system keyboard. */
fun isAmountInput(text: String): Boolean = text.matches(AMOUNT_INPUT)

/** Currency symbol for text fields, on the side the locale expects it. */
fun currencyPrefix(currency: String): (@Composable () -> Unit)? =
    if (Money.symbolFirst()) ({ Text(Money.symbol(currency)) }) else null

fun currencySuffix(currency: String): (@Composable () -> Unit)? =
    if (Money.symbolFirst()) null else ({ Text(Money.symbol(currency)) })

/** Asks for the overall monthly budget; saves 0 when left empty. */
@Composable
fun BudgetDialog(initial: Long, currency: String, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var value by remember {
        val text = if (initial > 0) Money.toInput(initial) else ""
        mutableStateOf(TextFieldValue(text, selection = TextRange(0, text.length)))
    }
    val focus = remember { FocusRequester() }
    val save = { onSave(Money.parse(value.text) ?: 0L) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Monthly budget") },
        text = {
            Column {
                Text(
                    "The most you want to spend per month, bills included. Leave empty for no budget.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { v -> if (isAmountInput(v.text)) value = v },
                    prefix = currencyPrefix(currency),
                    suffix = currencySuffix(currency),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("budget_input"),
                )
                // Has to run inside the dialog: its content is composed later than this function.
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
        },
        confirmButton = { TextButton(onClick = save) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
