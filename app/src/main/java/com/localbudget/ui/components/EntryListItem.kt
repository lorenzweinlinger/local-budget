package com.localbudget.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.localbudget.data.Entry
import com.localbudget.ui.LocalMessenger
import com.localbudget.ui.appContainer
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * An entry in a list: tap to edit, long-press for a menu with
 * Edit / Add again today / Delete (with Undo).
 */
@Composable
fun EntryListItem(
    entry: Entry,
    currency: String,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    showDate: Boolean = false,
    showCategory: Boolean = true,
) {
    val container = appContainer()
    val messenger = LocalMessenger.current
    val haptics = LocalHapticFeedback.current
    var menuOpen by remember { mutableStateOf(false) }

    Box(modifier) {
        EntryRow(
            entry = entry,
            currency = currency,
            onClick = onOpen,
            showDate = showDate,
            showCategory = showCategory,
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                menuOpen = true
            },
        )
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            offset = DpOffset(72.dp, 0.dp),
        ) {
            DropdownMenuItem(
                text = { Text("Edit") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onOpen()
                },
            )
            DropdownMenuItem(
                text = { Text("Add again today") },
                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                onClick = {
                    menuOpen = false
                    container.scope.launch {
                        val copy = entry.copy(id = 0, date = LocalDate.now(), recurringId = null)
                        val id = container.repository.saveEntry(copy)
                        messenger.show("Added again for today", "Undo") {
                            container.scope.launch { container.repository.deleteEntry(id) }
                        }
                    }
                },
            )
            DropdownMenuItem(
                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                },
                onClick = {
                    menuOpen = false
                    container.scope.launch {
                        container.repository.deleteEntry(entry.id)
                        messenger.show("Entry deleted", "Undo") {
                            container.scope.launch { container.repository.restoreEntry(entry) }
                        }
                    }
                },
            )
        }
    }
}
