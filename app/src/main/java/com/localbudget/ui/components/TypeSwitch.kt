@file:OptIn(ExperimentalMaterial3Api::class)

package com.localbudget.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.localbudget.data.EntryType

/** Expense / Income, used as the title of the editors. */
@Composable
fun TypeSwitch(type: EntryType, onChange: (EntryType) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier) {
        listOf(EntryType.EXPENSE to "Expense", EntryType.INCOME to "Income").forEachIndexed { index, (option, label) ->
            SegmentedButton(
                selected = type == option,
                onClick = { onChange(option) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
                icon = {},
                modifier = Modifier.testTag("type_${option.name.lowercase()}"),
            ) { Text(label, maxLines = 1) }
        }
    }
}
