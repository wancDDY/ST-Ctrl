package com.tavern.app.console.pages

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.tavern.app.console.AgentClient
import com.tavern.app.console.MemoryEmbeddingConfig
import com.tavern.app.console.MemoryRuntimeState
import com.tavern.app.console.MemoryTaskState
import com.tavern.app.console.memoryChatKey
import com.tavern.app.console.components.InlineTextAction
import com.tavern.app.console.components.SkeletonRow
import com.tavern.app.console.components.ListRow
import com.tavern.app.console.components.PageTopBar
import com.tavern.app.console.components.SectionLabel
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.rowPressable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatListPage(
    state: AgentClient.ChatMemoryState?,
    warmPending: Int,
    warmRunning: Boolean,
    /** The chat the index queue is on, and how many of its sentences are done. */
    warmTitle: String,
    warmFilled: Int,
    warmTotal: Int,
    warmStarting: Boolean,
    onWarmAll: () -> Unit,
    /** Archives built to an older standard than the running build writes. */
    staleChats: List<AgentClient.ChatMemory>,
    loading: Boolean,
    /** Why the list is empty, when the state never arrived. */
    stateFailure: MemoryReadFailure = MemoryReadFailure.NONE,
    onRetry: () -> Unit = {},
    task: MemoryTaskState.Running?,
    enabled: Boolean,
    takeover: Boolean,
    takeoverReady: Boolean,
    onToggle: (Boolean) -> Unit,
    onToggleTakeover: (Boolean) -> Unit,
    ghostEnabled: Boolean,
    onToggleGhost: (Boolean) -> Unit,
    autoThreshold: Int,
    onPickAutoThreshold: (Int) -> Unit,
    memoryBudget: Int,
    onPickMemoryBudget: (Int) -> Unit,
    onRunAll: () -> Unit,
    /** Runs the action, or explains the progress counters first. */
    requestRun: (() -> Unit) -> Unit,
    onOpen: (AgentClient.ChatMemory) -> Unit,
    onBack: () -> Unit,
    embedding: MemoryEmbeddingConfig,
    recall: AgentClient.RecallStatus?,
    onOpenRetrieval: () -> Unit,
    onCleanOrphans: () -> Unit,
) {
    // Every pass the runtime is running, asked of it rather than remembered here. A pass started
    // from the task page, or before this screen was opened, is invisible to a flag held in this
    // page — and the list's whole job is answering "which chat needs a pass, which is having one".
    // The poll itself lives in MemoryRuntimeState, keyed by character and chat as the runtime is.
    val passes by MemoryRuntimeState.passes.collectAsState()
    Column(modifier = Modifier.fillMaxSize()) {
        // The page has one job: which chat needs a pass. The switches and the index controls sit
        // one tap away behind the menu, so the list starts at the top of the screen.
        var menuOpen by remember { mutableStateOf(false) }
        var settingsOpen by remember { mutableStateOf(false) }
        var stalePickerOpen by remember { mutableStateOf(false) }
        // A page opened by a flag has to close by the same flag. Without this the system back key
        // left the whole memory screen from the settings page, so the list was gone and the reader
        // landed on the extensions tab with no way back except the button they had just pressed.
        BackHandler(enabled = settingsOpen) { settingsOpen = false }
        BackHandler(enabled = menuOpen) { menuOpen = false }

        // A pass over every chat is why most readers open this page, so it belongs in the bar
        // rather than behind the overflow menu. The two facts the bar needs are whether it can run
        // and, when it cannot, which of them the reader can change.
        val runAllBlocked = task != null || passes.isNotEmpty()
        // A chat with nothing pending is read by no pass; a backlog, a skipped stretch or a failure
        // waiting for a retry is work, and an archive built to older rules is work of its own.
        val nothingPending = state != null && staleChats.isEmpty() &&
            state.chats.none { it.pending > 0 || it.skippedFloors > 0 || it.lastError.isNotEmpty() }
        val canRunAll = !runAllBlocked && enabled && takeover && takeoverReady && !nothingPending
        // Worded as the pass itself refuses, so a greyed action and a refusal say the same thing.
        // With memory switched off the row at the top of the list already explains it and offers
        // the switch, so the bar leaves that one to the row.
        val runAllReason: String? = when {
            runAllBlocked -> "另一个聊天正在整理，请待其结束后重试"
            !enabled -> null
            takeover && !takeoverReady -> "记忆服务尚未读取这次切换，请稍后重试"
            !takeover -> "整理需要调用模型：先开启「用模型整理」开关"
            nothingPending -> "没有待整理"
            else -> null
        }

        if (settingsOpen) {
            MemorySettingsPage(
                enabled = enabled,
                onToggle = onToggle,
                takeover = takeover,
                onToggleTakeover = onToggleTakeover,
                ghostEnabled = ghostEnabled,
                onToggleGhost = onToggleGhost,
                autoThreshold = autoThreshold,
                onPickAutoThreshold = onPickAutoThreshold,
                memoryBudget = memoryBudget,
                onPickMemoryBudget = onPickMemoryBudget,
                state = state,
                embedding = embedding,
                recall = recall,
                onOpenRetrieval = onOpenRetrieval,
                onCleanOrphans = onCleanOrphans,
                onBack = { settingsOpen = false },
            )
            return@Column
        }

        PageTopBar(
            title = "记忆库",
            onBack = onBack,
            actions = {
                InlineTextAction(
                    text = if (runAllBlocked) "整理中…" else "全部整理",
                    enabled = canRunAll,
                    onClick = { requestRun(onRunAll) },
                )
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "更多")
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        DropdownMenuItem(
                            text = { Text("设置") },
                            onClick = {
                                menuOpen = false
                                settingsOpen = true
                            },
                        )
                    }
                }
            },
        )


        val listMotion = LocalFluentMotion.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = AppSpacing.xxl),
        ) {
            if (runAllReason != null) {
                item {
                    // One line, above the rows it is about: the bar's action is greyed and this is
                    // the only place that says why.
                    Text(
                        runAllReason,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
                    )
                }
            }
            if (!enabled) {
                item {
                    // The switch itself lives in settings; a second copy here was two controls for
                    // one setting. What the list still owes the reader is why nothing is moving.
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "记忆已关闭",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { settingsOpen = true }) {
                            Text("前往设置开启", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            // No banner here: each row already says what is happening to that chat, and the
            // banner repeated the same sentence at the top of the list — two places claiming one
            // state, which reads as two states.
            if (state != null) {
                if (staleChats.isNotEmpty() || warmPending > 0 || warmRunning || warmStarting) {
                    item {
                        MemoryTodoCard(
                            staleCount = staleChats.size,
                            warmPending = warmPending,
                            warmRunning = warmRunning,
                            warmStarting = warmStarting,
                            warmTitle = warmTitle,
                            filled = warmFilled,
                            total = warmTotal,
                            onWarmAll = onWarmAll,
                            // A single stale chat opens straight into its archive. A list of them
                            // would otherwise open one at random while the card speaks in plural.
                            onOpenStale = {
                                if (staleChats.size == 1) onOpen(staleChats.first())
                                else stalePickerOpen = true
                            },
                        )
                    }
                }
            }
            // Only while nothing has been written by a model: once an archive has rows, the page
            // is showing what this setting produces, and the line would be describing a state the
            // reader is no longer in.
            if (enabled && !takeover && state?.chats?.none { it.liveEntries > 0 } == true) {
                item {
                    Text(
                        "只按原文归类。摘要、条目与场景需要「用模型整理」，开关在设置里。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
                    )
                }
            }
            item {
                SectionLabel("聊天")
            }

            when {
                // The rows here lead with a 22dp glyph, not the 44dp avatar of a card list.
                loading -> items(8) {
                    SkeletonRow(withSubtitle = true, leadingSize = AppDimens.iconInline)
                }
                state == null -> item {
                    // A read that timed out is not a service that is down, and the two are told
                    // apart here so a retry is offered where one helps.
                    RetryHint(text = readFailureText(stateFailure), onRetry = onRetry)
                }
                state.chats.isEmpty() -> item {
                    MemoryEmptyState()
                }
                else -> items(
                    state.chats.sortedWith(
                        // Chats that are behind come first: the list exists to answer "which one
                        // needs a pass", and scan order is the order of the files on disk.
                        compareByDescending<AgentClient.ChatMemory> { it.pending }
                            .thenByDescending { it.updatedAt }
                    ),
                    key = { it.characterId + "/" + it.chatId }
                ) { chat ->
                    val pass = passes[memoryChatKey(chat.characterId, chat.chatId)]
                    ListRow(
                        icon = Icons.Outlined.StickyNote2,
                        modifier = rowShift(listMotion),
                        title = memoryChatTitle(chat.chatId),
                        // The row says what is happening to it right now; a pending count
                        // under a chat that is being read this second reads as though nothing is.
                        subtitle = if (pass != null) "整理中，" + pass.passLabel() else describe(chat),
                        onClick = { onOpen(chat) },
                        // A status is a word or two, but it still has to survive a large font: at
                        // 96dp and one line, a four-digit backlog was cut off mid-phrase. The
                        // column takes two lines and a wider cap instead of a smaller face.
                        trailingMaxWidth = 128.dp,
                        trailing = { ChatStatus(chat) },
                    )
                }
            }
        }

        if (stalePickerOpen) {
            ModalBottomSheet(
                onDismissRequest = { stalePickerOpen = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(start = AppSpacing.lg, end = AppSpacing.lg, bottom = AppSpacing.xxl),
                ) {
                    Text("需要重做的聊天", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "这些记忆是按旧版本整理的。选择一条进入它的记忆。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    staleChats.forEach { chat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppRadius.sm))
                                .rowPressable {
                                    stalePickerOpen = false
                                    onOpen(chat)
                                }
                                .padding(horizontal = AppSpacing.xs, vertical = AppSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                memoryChatTitle(chat.chatId),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(AppDimens.iconSm),
                            )
                        }
                    }
                }
            }
        }
    }
}
/**
 * Nothing has been chatted in yet.
 *
 * An empty list and a stopped service are two different pages to land on, and both leave the
 * area above the section label bare: a heading and a sentence say which one this is, and what
 * puts a chat in the list.
 */
@Composable
private fun MemoryEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "还没有聊天记录",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(AppSpacing.xs))
        Text(
            text = "在酒馆里开始一次对话后，这里会出现它的记忆",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
/**
 * The memory of chats that no longer exist.
 *
 * It is one line and one button: there is nothing to open, and the only ending worth offering is
 * deletion. Keeping a second move-to-trash path doubled the controls for a file the reader cannot
 * open from this page anyway.
 */
@Composable
internal fun OrphanRow(count: Int, bytes: Long, onClean: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("$count 份已删除聊天的记忆", style = MaterialTheme.typography.bodySmall)
            Text(
                formatBytes(bytes) + "，不在列表里。删除后无法恢复。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(
            onClick = onClean,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) { Text("删除") }
    }
}
private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1048576.0)
    bytes >= 1024L -> "${bytes / 1024} KB"
    else -> "$bytes B"
}
@Composable
internal fun SummaryLine(chats: List<AgentClient.ChatMemory>) {
    // Live rows only. `entries` counts the retired ones too, and the detail page they open does
    // not show those — so the total and the sum of the pages disagreed by however many rows a
    // pass had retired, which reads as lost memory.
    val entries = chats.sumOf { it.liveEntries }
    val pending = chats.sumOf { it.pending }
    val colours = LocalAppColors.current
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                append("${chats.size} 个聊天，$entries 条记忆，")
            }
            if (pending > 0) {
                withStyle(SpanStyle(color = colours.accent)) { append("还有 $pending 层没记") }
            } else {
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                    append("没有待整理")
                }
            }
        },
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
    )
}
/**
 * The archive was written under an older set of rules, and only a re-read applies the current one.
 *
 * A pass appends: it reads floors the archive has never seen and leaves the rows already there
 * alone. So a chat organised months ago keeps that build's idea of what was worth writing, for as
 * long as the chat exists. The page says what the reader can act on — that the rules changed, and
 * that the chat would be read again — rather than the version numbers that decide it, which are
 * an implementation detail nobody chose and nobody can compare.
 */
@Composable
internal fun StaleArchiveCard(
    floorCount: Int,
    running: Boolean,
    /** A model has to be callable: the rewind is only worth doing when a reading follows it. */
    canRebuild: Boolean,
    /**
     * Rows that do not say who they are about. They are the one gap the pass behind the button in
     * the bar can close without reading the chat again, so the card names it and points there
     * instead of leaving the rewind as the only visible way out.
     */
    untagged: Int,
    onRebuild: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("记忆是早前整理的", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                InlineTextAction(
                    text = "重新整理",
                    enabled = canRebuild && !running,
                    onClick = onRebuild,
                )
            }
            Spacer(Modifier.height(AppSpacing.xs))
            Text(
                buildString {
    // Written for someone who never saw a prompt and cannot edit one. "earlier rules"
                    // and version numbers mean nothing here: the only fact the reader needs is
                    // that the app got better at this after this chat was last done.
                    append("App 更新后整理方式有变化，需按当前方式重做。")
                    append("重做从第 1 层读起（")
                    append(floorCount)
                    append(" 层），耗时随篇幅增加。手写记忆、固定记忆和已忘掉的话题保留。")
                    if (untagged > 0) {
                        append("也可只补一部分：其中 ")
                        append(untagged)
                        append(" 条缺少人物标注。点上方「整理」只补这一块，不重读聊天。")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
/**
 * Whether what is missing from the index is genuinely uncomputable rather than work left over.
 *
 * A finished pass leaves a handful of sentences the model returns nothing for - very short
 * fragments, markup carried in from an imported page - and no number of retries changes that.
 * Those are a few lines out of however many thousand, never a share of the chat: 9 of 3225 reads
 * normal, while 15211 of 15224 is a run that never got going, and calling that "normal" would tell
 * the reader to stop while almost everything is still unindexed.
 */
internal fun indexSettled(status: AgentClient.WarmStatus?): Boolean {
    val total = status?.total ?: 0
    val filled = status?.filled ?: 0
    if (total <= 0 || filled <= 0) return false
    return total - filled <= leftoverTolerance(total)
}
/**
 * The line under a running pass: which batch, or how far it has read.
 *
 * A pass reports a floor range only once its first batch lands; before that the counter is the
 * only number that moves, and a page that waits for the range says nothing for minutes.
 */
private fun AgentClient.MemoryTask.passLabel(): String = when {
    from >= 0 && to >= 0 -> "第 $batch 批，第 ${from + 1}–${to + 1} 层"
    total > 0 -> "已整理 $done / $total 层"
    else -> "正在读取聊天"
}
/**
 * How many sentences a finished pass may leave behind and still count as done.
 *
 * Counted in lines, not in percent: a short chat that loses three of twenty-three is fine, while a
 * long one short of a hundred is not, even though the second is the smaller fraction. Two percent
 * caps it so a big chat cannot write off a large share, and five is the floor because that many
 * fragments is ordinary in any chat.
 */
private fun leftoverTolerance(total: Int): Int =
    maxOf(5, minOf(SETTLED_LEFTOVER, total / 50))

/** The most sentences a finished pass may leave behind, however long the chat is. */
private const val SETTLED_LEFTOVER = 20
/**
 * The state of this chat's vector index.
 *
 * Reports the size of the job before it starts — "13,430 sentences" is the only honest way to say
 * what a run costs on this device — and then the progress, which continues while the reader is
 * elsewhere on the app.
 */
@Composable
internal fun WarmCard(status: AgentClient.WarmStatus?, onWarm: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        // Tighter at the top than at the sides: the card starts right under the tab strip, and an
        // even padding left the label floating a further twelve points below its own border.
        Column(
            modifier = Modifier.padding(
                start = AppSpacing.md,
                end = AppSpacing.md,
                top = AppSpacing.xs,
                bottom = AppSpacing.md,
            )
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("检索索引", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                // The button keeps its place while the index runs. Replacing it with a percentage
                // collapsed the card's right side the moment the reader pressed it; only the label
                // changes now, inside a width that fits the longest of them.
                val running = status?.running == true
                InlineTextAction(
                    text = when {
                        running -> "建立中…"
                        (status?.filled ?: 0) <= 0 -> "建立索引"
                        indexSettled(status) -> "重新建立"
                        else -> "继续建立"
                    },
                    enabled = !running && status != null,
                    onClick = onWarm,
                    modifier = Modifier.widthIn(min = 88.dp),
                )
            }
            Spacer(Modifier.height(AppSpacing.xs))
            Text(
                when {
                    status == null -> "正在读取索引状态"
                    status.running -> "正在建立：" + status.filled + " / " + status.total +
                        " 句，任务在后台继续。"
                    status.total == 0 -> "暂无可建立索引的内容。"
                    status.filled >= status.total -> "已建立 " + status.total + " 句。"
                    // Two different things wear the same shape here, and saying the wrong one
                    // wastes an hour: a few sentences that no pass can ever convert, or a run that
                    // stopped early with most of the chat still to do.
                    indexSettled(status) -> "已建立 " + status.filled + " / " + status.total +
                        " 句；其余 " + (status.total - status.filled) + " 句无法计算向量。"
                    // What actually continues it: the top-up after the next pass over this chat.
                    // The old sentence promised a background job that nothing starts, and the
                    // number then never moved no matter how long the page stayed open.
                    else -> "已建立 " + status.filled + " / " + status.total +
                        " 句；其余 " + (status.total - status.filled) + " 句在下次整理后继续补。"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Why the number stops where it does. Without this the short count reads as work still
            // owed, and it never moves no matter how many times the button is pressed: the
            // sentences left out are ones the model can make no vector of, and a retry asks the
            // same question again. They are not lost - the literal path still finds them.
            if (status != null && !status.running && status.filled > 0 && indexSettled(status) &&
                status.filled < status.total
            ) {
                Spacer(Modifier.height(2.dp))
                Text(
                    "极短片段和网页代码无法计算有效向量，建立索引时跳过；按字面检索仍可命中。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
            }
        }
    }
}
/**
 * Subtitle: when the chat is from, how much it holds and the last failure. The state belongs to
 * the trailing label instead; repeating it here made each row say the same thing twice.
 */
private fun describe(chat: AgentClient.ChatMemory): String {
    val parts = mutableListOf<String>()
    memoryChatBranch(chat.chatId).takeIf { it.isNotEmpty() }?.let { parts += "分支「$it」" }
    memoryChatStamp(chat.chatId).takeIf { it.isNotEmpty() }?.let { parts += it }
    parts += "共 ${chat.messageCount} 层"
    // The row carries when and how much. The entry count belongs to the chat's own page, and a
    // failure belongs in the status chip, where it is the one thing that reads as news.
    return parts.joinToString("，")
}
/** The single status a row carries, so the pending count is stated once. */
@Composable
private fun ChatStatus(chat: AgentClient.ChatMemory) {
    val progress = chat.progress
    when {
        // Ahead of everything else: the archive is gone from the live path, and every other
        // caption here describes work on an archive that is still there.
        chat.damagedFile != null -> StatusText(
            label = "档案损坏",
            color = MaterialTheme.colorScheme.error,
            detail = "原文件已保留",
        )
        // Nothing is lost here: the archive is intact and only unreadable to this build, so the
        // row says what will not happen rather than reporting a failure.
        chat.incompatibleSchema != null -> StatusText(
            label = "版本不兼容",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            detail = "记忆未改动",
        )
        // The batch is what tells "moving" from "stuck"; a bare spinner said neither.
        progress != null -> StatusText(
            label = if (progress.restarted) "重读中" else "第 ${progress.batch} 批",
            color = MaterialTheme.colorScheme.primary,
        )
        chat.busy -> CircularProgressIndicator(
            modifier = Modifier.size(AppDimens.iconMd),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary,
        )
        // A switched-off chat is not lagging behind: its backlog is deliberately not being read,
        // and a pending count on that row would read as work waiting to happen.
        chat.disabled -> StatusText(
            label = "已关闭记忆",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // A chat sitting out a backoff is waiting, not paused: the wait has an end, so the row
        // says when. Which pass is waiting is part of the sentence — a bare duration alone reads as a
        // restriction on the feature. Split over two lines, which is what fits the column: the
        // sentence on one line took a third of the row and pushed the title into three.
        chat.retryAt > System.currentTimeMillis() -> StatusText(
            label = "稍后重试",
            color = MaterialTheme.colorScheme.error,
            detail = retryInText(chat.retryAt - System.currentTimeMillis()) + "后继续",
        )
        // A failed attempt is the row's one piece of news: the archive may still be up to date, but
        // the next pass is what the reader has to know about. It outranks the backlog, which is the
        // normal state of a chat that has simply been read since the last pass. The cause sits under
        // the label: the full sentence explains itself on the diagnosis page.
        chat.lastError.isNotEmpty() -> StatusText(
            label = "未完成",
            color = MaterialTheme.colorScheme.error,
            detail = memoryErrorShort(chat.lastError),
        )
        chat.pending > 0 -> StatusText(
            // The count leads. With a leading word, a four-digit backlog wrapped and lost its tail
            // to the ellipsis; as a state phrase it wraps where the units begin.
            label = "${chat.pending} 层待整理",
            color = MaterialTheme.colorScheme.primary,
        )
        // A stepped-over stretch is not pending and not organised, so the row must not claim the
        // chat is finished.
        chat.skippedFloors > 0 -> StatusText(
            label = "${chat.skippedFloors} 层被跳过",
            color = LocalAppColors.current.warning,
        )
        chat.lastIndex < 0 -> StatusText(
            label = "未开始",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else -> StatusText(
            label = "已记到最新",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * A row's trailing cell: one short label, plus a second line where the label alone would
 * leave the reader guessing.
 *
 * Both lines wrap to two and then ellipsize. One line each was sized for the default font scale:
 * at 1.3 and above a backlog of a few thousand floors and its cause were both cut off, and the
 * label the reader came for was the part that went.
 */
@Composable
private fun StatusText(label: String, color: Color, detail: String? = null) {
    Column(horizontalAlignment = Alignment.End) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (detail != null) {
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = color.copy(alpha = AppAlpha.onSurfaceSecondary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
/**
 * A chat id is "<character> - <yyyy-MM-dd>@<HH>h<mm>m<ss>s<ms>ms", and a branched chat keeps
 * going after that (" - Branch #1"). The list shows the character on the title line and the rest
 * on the next one; the raw id repeated all of it and wrapped over three lines.
 */
internal fun memoryChatTitle(chatId: String): String {
    val match = CHAT_ID.matchEntire(chatId.trim()) ?: return chatId
    return match.groupValues[1].trim().ifEmpty { chatId }
}
/** The chat's own timestamp, formatted for the subtitle; empty when the id carries none. */
internal fun memoryChatStamp(chatId: String): String {
    val match = CHAT_ID.matchEntire(chatId.trim()) ?: return ""
    return "${match.groupValues[2]}-${match.groupValues[3]}-${match.groupValues[4]} " +
        "${match.groupValues[5]}:${match.groupValues[6]}"
}
/** The branch a chat belongs to, when the character was branched; empty otherwise. */
internal fun memoryChatBranch(chatId: String): String {
    val match = CHAT_ID.matchEntire(chatId.trim()) ?: return ""
    return match.groupValues[9].trim()
}
