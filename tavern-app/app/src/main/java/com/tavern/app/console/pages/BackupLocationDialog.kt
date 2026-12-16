package com.tavern.app.console.pages

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.tavern.app.console.components.AppAlertDialog
import com.tavern.app.console.components.ConfirmDialog
import com.tavern.app.console.components.DialogDismissButton
import com.tavern.app.console.components.ListRow
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.rowSelectable

/**
 * Where backups go, edited in one place.
 *
 * The data tab and the create screen both open this, so the same setting cannot end up looking
 * like two different features.
 *
 * Every row is one of a set of choices: the chosen one carries a filled radio and the rest a
 * hollow one, and the set is read back as one group. Removing a folder is an action on that row
 * rather than a second meaning for its tail, so it sits in the row's own menu on every row — the
 * one in use included — and asks first, in the words that particular removal calls for.
 */
@Composable
internal fun BackupLocationDialog(
    title: String,
    location: String,
    savedTrees: List<Pair<String, String>>,
    currentTree: String,
    onDismiss: () -> Unit,
    onPrivate: () -> Unit,
    onSelectTree: (String) -> Unit,
    onRemoveTree: (String) -> Unit,
    onAddFolder: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // The folder waiting for its confirmation. Removing one changes where the next backup goes,
    // which is not something a slip of the thumb should decide.
    var pendingRemoval by remember { mutableStateOf<Pair<String, String>?>(null) }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = AppCardShape,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // The choices as one set: the rows announce themselves as options of a group
                // rather than as buttons, which is what the reader is picking between.
                Column(modifier = Modifier.selectableGroup()) {
                    ListRow(
                        icon = Icons.Outlined.Lock,
                        title = "应用私有目录",
                        // The second line says what the place is, on every row: with a subtitle
                        // only on the chosen one the list stepped between two heights.
                        subtitle = "随应用卸载一并删除",
                        onClick = null,
                        horizontalPadding = 0.dp,
                        modifier = Modifier
                            .clip(AppCardShape)
                            .rowSelectable(selected = location == "private", onClick = onPrivate),
                        trailing = { ChoiceMark(selected = location == "private") },
                    )
                    savedTrees.forEach { (uri, name) ->
                        val active = location == "public" && uri == currentTree
                        val label = name.ifBlank { "未命名文件夹" }
                        ListRow(
                            icon = Icons.Outlined.Folder,
                            title = label,
                            subtitle = "手机上的目录，卸载应用后仍在",
                            onClick = null,
                            horizontalPadding = 0.dp,
                            modifier = Modifier
                                .clip(AppCardShape)
                                .rowSelectable(selected = active, onClick = { onSelectTree(uri) }),
                            trailingMaxWidth = 156.dp,
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ChoiceMark(selected = active)
                                    Box {
                                        var menuOpen by remember { mutableStateOf(false) }
                                        IconButton(onClick = { menuOpen = true }) {
                                            Icon(
                                                Icons.Outlined.MoreVert,
                                                contentDescription = "更多",
                                                tint = muted,
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = menuOpen,
                                            onDismissRequest = { menuOpen = false },
                                            containerColor = MaterialTheme.colorScheme.surface,
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text("移除", style = MaterialTheme.typography.labelMedium)
                                                },
                                                onClick = {
                                                    menuOpen = false
                                                    pendingRemoval = uri to label
                                                },
                                            )
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
                ListRow(
                    icon = Icons.Outlined.Add,
                    title = "添加文件夹",
                    subtitle = "选择手机上的另一个目录",
                    onClick = onAddFolder,
                    horizontalPadding = 0.dp,
                    modifier = Modifier.clip(AppCardShape),
                )
            }
        },
        confirmButton = {},
        dismissButton = { DialogDismissButton(onClick = onDismiss) },
    )

    pendingRemoval?.let { (uri, label) ->
        // Two facts, two sentences. The removal in use sends the next backup back to the private
        // directory; removing a folder nobody uses changes nothing about where it goes.
        val inUse = location == "public" && uri == currentTree
        ConfirmDialog(
            title = "移除「$label」",
            message = if (inUse) {
                "移除后，备份位置会退回应用私有目录。"
            } else {
                "从列表里移除，不影响当前备份位置。"
            },
            confirmText = "移除",
            onConfirm = {
                pendingRemoval = null
                onRemoveTree(uri)
            },
            onDismiss = { pendingRemoval = null },
        )
    }
}

/**
 * The console's single-choice mark.
 *
 * Drawn on every row of a set, filled for the chosen one: a tick said "done" rather than "this
 * one of several", and a mark only on the chosen row left the others looking like plain links
 * instead of the rest of the choice.
 */
@Composable
private fun ChoiceMark(selected: Boolean) {
    RadioButton(
        selected = selected,
        onClick = null,
        modifier = Modifier.padding(end = AppSpacing.xs),
    )
}
