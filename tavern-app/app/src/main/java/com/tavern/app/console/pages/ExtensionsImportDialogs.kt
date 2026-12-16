package com.tavern.app.console.pages

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tavern.app.console.components.AppAlertDialog
import com.tavern.app.console.components.AppProgressLine
import com.tavern.app.console.components.appTextFieldColors
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.AppSpacing

/**
 * Shown while a batch runs. It cannot be dismissed: the import holds files open,
 * and an interrupted batch leaves the reader unsure what landed.
 */
@Composable
internal fun ImportProgressDialog(done: Int, total: Int, onCancel: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = {},
        containerColor = MaterialTheme.colorScheme.surface,
        shape = AppPanelShape,
        title = { Text("正在导入", style = MaterialTheme.typography.titleMedium) },
        text = {
            AppProgressLine(
                label = "已处理 $done / $total 个",
                progress = if (total > 0) done.toFloat() / total else 0f,
            )
        },
        // Stops after the file being read; what already landed stays, and the report says how
        // much that was.
        confirmButton = {
            TextButton(onClick = onCancel) { Text("取消") }
        }
    )
}
/**
 * What a batch import actually did, file by file.
 *
 * A toast answers "did anything happen"; this answers "which folder did my card go
 * into, and why was that one skipped", which is the question sixty files raise.
 */
@Composable
internal fun ImportResultDialog(report: BatchImportReport, onDismiss: () -> Unit) {
    val groups = listOf(
        ImportLineKind.NewFolder to "新建的文件夹",
        ImportLineKind.AddedVersion to "加入的版本",
        ImportLineKind.Duplicate to "跳过：已有相同内容",
        ImportLineKind.Unreadable to "无法识别",
    )
    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = AppPanelShape,
        title = { Text("导入结果", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    batchImportMessage(report),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    groups.forEach { (kind, label) ->
                        val rows = report.lines.filter { it.kind == kind }
                        if (rows.isEmpty()) return@forEach
                        item {
                            Text(
                                "$label（${rows.size}）",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(top = AppSpacing.sm, bottom = AppSpacing.xs)
                            )
                        }
                        rows.forEach { line ->
                            item {
                                Text(
                                    importLineText(line),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("知道了") }
        }
    )
}
/**
 * The import confirmation: name and version, both filled from the card itself.
 *
 * The card already says what it is called and which version it is, so the reader's job here is
 * to disagree, not to type. The line under the fields says where it will land — an existing
 * folder when the name matches one, a new one otherwise — because that is the part an edited
 * name silently changes.
 */
@Composable
internal fun ImportCardDialog(
    pending: PendingImport,
    cards: List<LibraryCard>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var name by remember { mutableStateOf(pending.defaults.name) }
    var typedVersion by remember { mutableStateOf<String?>(null) }
    val cleanName = name.trim()
    val target = cards.firstOrNull { normalizeCardName(it.name) == normalizeCardName(cleanName) }
    // The card's own version wins. Without one, the next free number for the
    // folder the name points at is filled in, so confirming never needs typing —
    // and editing the name updates the suggestion until the reader types their own.
    val version = typedVersion ?: pending.defaults.version.ifBlank {
        nextVersionLabel(target?.versions?.map { it.version } ?: emptyList())
    }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = AppPanelShape,
        title = { Text("导入角色卡", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("角色卡名") },
                    colors = appTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = version,
                    onValueChange = { typedVersion = it },
                    singleLine = true,
                    label = { Text("版本号") },
                    colors = appTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    when {
                        cleanName.isBlank() -> "填一个名字才能导入。"
                        target != null -> "将加入「${target.name}」，作为它的第 ${target.versions.size + 1} 个版本。"
                        else -> "将新建文件夹「$cleanName」。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (pending.defaults.version.isBlank() && typedVersion == null) {
                    Text(
                        "这张卡本身没有版本号，已按该文件夹的顺序生成一个。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(cleanName, version.trim()) },
                enabled = cleanName.isNotBlank() && !busy
            ) { Text(if (busy) "导入中…" else "确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
