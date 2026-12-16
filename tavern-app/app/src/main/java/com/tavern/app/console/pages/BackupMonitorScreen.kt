package com.tavern.app.console.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tavern.app.backup.BackupState
import com.tavern.app.console.components.PageScaffold
import com.tavern.app.console.components.TaskTerminal
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors

/**
 * Live output for an automatic backup. The backup runs outside the manual create-backup
 * screen, so this page follows the shared state and never starts a second copy.
 */
@Composable
fun BackupMonitorScreen(onBack: () -> Unit) {
    val running by BackupState.running.collectAsState()
    val detail by BackupState.detail.collectAsState()
    val current by BackupState.current.collectAsState()
    val total by BackupState.total.collectAsState()
    val lines by BackupState.log.collectAsState()
    val failure by BackupState.failure.collectAsState()
    // The log alone could not tell the two endings apart: a copy that failed wrote nothing, so the
    // page reported an ending it never had.
    val status = when {
        running -> detail ?: "准备中…"
        failure != null -> "备份失败"
        lines.isNotEmpty() -> "备份已完成"
        else -> "等待备份"
    }
    val fraction = if (total > 0) current.toFloat() / total.toFloat() else null

    PageScaffold(title = "备份", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = AppSpacing.page, vertical = AppSpacing.md)
        ) {
            Text(
                text = if (running) "自动备份中" else status,
                style = MaterialTheme.typography.titleMedium,
                color = if (failure != null && !running) {
                    LocalAppColors.current.error
                } else {
                    MaterialTheme.colorScheme.onBackground
                },
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = when {
                    running -> "备份期间可以停留在这里查看进度"
                    failure != null -> "备份失败：$failure"
                    lines.isNotEmpty() -> "已完成，可以返回备份记录"
                    else -> "到达计划的日期后在这里显示进度"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (failure != null && !running) {
                    LocalAppColors.current.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(modifier = Modifier.height(AppSpacing.md))
            TaskTerminal(
                command = "backup --auto",
                lines = lines.ifEmpty { listOf("等待备份输出…") },
                status = status,
                running = running,
                fraction = fraction,
                modifier = Modifier.fillMaxWidth(),
                maxLines = 16,
            )
            if (running) {
                Spacer(modifier = Modifier.height(AppSpacing.sm))
                TextButton(onClick = { BackupState.requestCancel() }) {
                    Text("取消备份")
                }
            }
        }
    }
}
