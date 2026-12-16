package com.tavern.app.console.pages

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tavern.app.backup.BackupState
import com.tavern.app.console.AgentClient
import com.tavern.app.console.ConsoleViewModel
import com.tavern.app.console.MemoryScanState
import com.tavern.app.console.components.LoadingState
import com.tavern.app.console.components.PageScaffold
import com.tavern.app.console.components.SoftActionButton
import com.tavern.app.console.components.TaskTerminal
import com.tavern.app.console.memoryChatKey
import com.tavern.app.console.tasks.TaskCenter
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.util.AppToast
import kotlinx.coroutines.launch

/**
 * One page for every task the island counts: plugin installs and updates, memory passes, the
 * memory scan, and backups or restores while they run.
 *
 * The island is one narrow slot and names at most a count, so this is where each running task is
 * spelled out. It reads the same sources the island does — the centre's own snapshot plus the
 * shared task flows — and keeps the one record the memory jobs leave behind: a pass keeps reading
 * after the reader leaves the chat page, a rebuild runs for half an hour, an index build for
 * longer, and the lines here are what this page has watched happen, not a log the runtime keeps.
 *
 * Backups and restores arrive as a summary on purpose. The data tab's own pages carry the
 * per-file terminal; a reader who came here to see what is still running wants to know how far
 * it is and how to stop it, not which file it is on.
 */
@Composable
fun TaskCenterScreen(onBack: () -> Unit) {
    val tasks by MemoryBoardState.tasks.collectAsState()
    val logs = MemoryBoardState.logs
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val scan by MemoryScanState.running.collectAsState()
    val installs by ExtensionInstall.tasks.collectAsState()
    val sources by TaskCenter.sources.collectAsState()
    // Which row is waiting on a call that can take minutes. One entry per action, so a stop and a
    // rebuild on the same row do not share a spinner.
    var busy by remember { mutableStateOf(setOf<String>()) }

    val backupRun = sources?.backupOp as? ConsoleViewModel.OpState.Running
    val restoreRun = sources?.restoreOp as? ConsoleViewModel.OpState.Running
    val autoBackup = sources?.backupRunning == true && backupRun == null
    val memoryWork = logs.values.isNotEmpty() || scan != null
    val anything = backupRun != null || restoreRun != null || autoBackup ||
        installs.isNotEmpty() || memoryWork

    PageScaffold(title = "任务中心", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpacing.page, vertical = AppSpacing.md)
        ) {
            if (tasks == null && !anything) {
                // A task is a terminal card whose height follows how many lines it has printed,
                // so there is no shape to stand in for it; the placeholder only covers the read
                // of the memory jobs, which is the one part that has to be asked for.
                LoadingState(text = "正在读取任务")
            } else if (tasks != null && !anything) {
                Text(
                    "现在没有任务",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            backupRun?.let { run ->
                TaskTerminal(
                    command = "backup",
                    lines = emptyList(),
                    status = if (run.current > 0) "正在备份 ${run.current}/${run.total}" else "正在备份",
                    running = true,
                    fraction = if (run.total > 0) run.current.toFloat() / run.total else null,
                    cancelLabel = "取消备份",
                    onCancel = { BackupState.requestCancel() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(AppSpacing.md))
            }
            // An automatic backup runs outside the page that owns the manual one; while that one
            // runs it already holds the backup slot above, so only one backup card is shown.
            if (autoBackup) {
                TaskTerminal(
                    command = "backup --auto",
                    lines = emptyList(),
                    status = "自动备份中",
                    running = true,
                    fraction = sources?.let { held ->
                        if (held.backupTotal > 0) {
                            held.backupCurrent.toFloat() / held.backupTotal
                        } else {
                            null
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(AppSpacing.md))
            }
            restoreRun?.let { run ->
                TaskTerminal(
                    command = "restore",
                    lines = emptyList(),
                    status = if (run.current > 0) "正在还原 ${run.current}/${run.total}" else "正在还原",
                    running = true,
                    fraction = if (run.total > 0) run.current.toFloat() / run.total else null,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(AppSpacing.md))
            }

            // Keyed by the run's own id: cancelling the first card leaves the second where it
            // is, instead of that card's terminal scrolling and timers carrying over to it.
            installs.forEach { task ->
                key(task.id) {
                // The full install report: command, steps, bytes and the cancel that abandons
                // this transfer alone.
                TaskTerminal(
                    command = task.command,
                    lines = task.lines,
                    status = task.phase,
                    running = true,
                    fraction = task.fraction,
                    downloaded = task.downloaded,
                    total = task.total,
                    cancelLabel = task.cancelLabel,
                    onCancel = { ExtensionInstall.cancel(task.id) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 10,
                )
                Spacer(Modifier.height(AppSpacing.md))
                }
            }

            scan?.let { running ->
                Text(
                    "收录旧聊天",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(6.dp))
                TaskTerminal(
                    command = "memory --scan",
                    lines = running.text.split('\n').filter { it.isNotBlank() },
                    status = running.text.replace('\n', ' '),
                    running = true,
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 10,
                )
                TextButton(onClick = { MemoryScanState.cancel() }) {
                    Text("停止收录")
                }
                Spacer(Modifier.height(AppSpacing.md))
            }

            // One key per job buffer, as for the installs: taking one card out keeps the rest's
            // terminals on their own state.
            logs.forEach { (logId, log) ->
                key(logId) {
                Text(
                    log.headline,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(6.dp))
                TaskTerminal(
                    command = log.command,
                    lines = log.lines,
                    status = log.status,
                    running = log.running,
                    fraction = log.fraction,
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 12,
                )
                if (log.canContinue) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        val runToken = "continue/" + log.kind + "/" +
                            memoryChatKey(log.characterId, log.chatId)
                        SoftActionButton(
                            text = "继续建立",
                            loading = runToken in busy,
                            enabled = runToken !in busy,
                            onClick = {
                                scope.launch {
                                    busy = busy + runToken
                                    try {
                                        val port = AgentClient.findPort() ?: return@launch
                                        // Read the truth before asking for more work. This log is a
                                        // record of the pass that once ran; the count it ends on can
                                        // be behind the archive.
                                        val now = AgentClient.memoryWarmStatus(port, log.chatId, log.characterId)
                                        if (now != null && now.total > 0 && now.filled >= now.total) {
                                            log.conclude(now.filled, now.total)
                                            AppToast.show(ctx, "已经全部建立完成", Toast.LENGTH_SHORT)
                                            return@launch
                                        }
                                        val started = AgentClient.startMemoryWarm(port, log.chatId, log.characterId)
                                        // A silent no-op is indistinguishable from a broken button.
                                        if (!started) {
                                            AppToast.show(ctx, "无法开始：可能已有任务正在进行，请稍后重试", Toast.LENGTH_SHORT)
                                        }
                                    } finally {
                                        busy = busy - runToken
                                    }
                                }
                            },
                        )
                    }
                }
                if (log.canRebuild) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        val rebuildToken = "rebuild/" + log.kind + "/" +
                            memoryChatKey(log.characterId, log.chatId)
                        SoftActionButton(
                            text = "重新整理",
                            color = MaterialTheme.colorScheme.primary,
                            loading = rebuildToken in busy,
                            enabled = rebuildToken !in busy,
                            onClick = {
                                scope.launch {
                                    busy = busy + rebuildToken
                                    val port = try {
                                        AgentClient.findPort()
                                    } catch (e: Exception) {
                                        null
                                    }
                                    val outcome = try {
                                        port?.let {
                                            AgentClient.memoryRebuild(it, log.chatId, log.characterId)
                                        }
                                    } finally {
                                        busy = busy - rebuildToken
                                    }
                                    when {
                                        outcome == null ->
                                            AppToast.show(ctx, "没有收到回应，请稍后重试", Toast.LENGTH_LONG)
                                        outcome.started ->
                                            AppToast.show(ctx, "已开始重新整理", Toast.LENGTH_SHORT)
                                        // The runtime names why it refused, and the common one — an
                                        // address nothing answers on — is the reader's to fix. The
                                        // generic line that stood here hid exactly that.
                                        outcome.detail.isNotBlank() ->
                                            AppToast.show(ctx, outcome.detail, Toast.LENGTH_LONG)
                                        else ->
                                            AppToast.show(ctx, "没能开始，请稍后重试", Toast.LENGTH_LONG)
                                    }
                                }
                            },
                        )
                    }
                }
                Spacer(Modifier.height(AppSpacing.md))
                }
            }
        }
    }
}
