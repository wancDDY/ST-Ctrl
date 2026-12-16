package com.tavern.app.console.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tavern.app.BuildConfig
import com.tavern.app.console.AgentClient
import com.tavern.app.console.MemoryEmbeddingConfig
import com.tavern.app.console.MemoryModelConfig
import com.tavern.app.console.MemoryModelPreferences
import com.tavern.app.console.MemoryRetrievalMode
import com.tavern.app.console.SettingsState
import com.tavern.app.console.components.AppAlertDialog
import com.tavern.app.console.components.ExpandChevron
import com.tavern.app.console.components.InlineTextAction
import com.tavern.app.console.components.AppProgressBar
import com.tavern.app.console.components.DialogDismissButton
import com.tavern.app.console.components.PageTopBar
import com.tavern.app.console.components.appTextFieldColors
import com.tavern.app.console.memory.MemoryEmbedding
import com.tavern.app.console.memory.MemoryModelPack
import com.tavern.app.console.components.AppSwitch
import com.tavern.app.console.theme.ContinuousCornerShape
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.rowPressable
import com.tavern.app.util.DownloadTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The switches and index controls, moved off the list page.
 *
 * A page rather than a sheet: the model and budget pickers open dialogs of their own, and stacking
 * a dialog on a sheet on a list is where taps get lost.
 */
@Composable
internal fun MemorySettingsPage(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    takeover: Boolean,
    onToggleTakeover: (Boolean) -> Unit,
    ghostEnabled: Boolean,
    onToggleGhost: (Boolean) -> Unit,
    autoThreshold: Int,
    onPickAutoThreshold: (Int) -> Unit,
    memoryBudget: Int,
    onPickMemoryBudget: (Int) -> Unit,
    state: AgentClient.ChatMemoryState?,
    embedding: MemoryEmbeddingConfig,
    recall: AgentClient.RecallStatus?,
    onOpenRetrieval: () -> Unit,
    onCleanOrphans: () -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        PageTopBar(title = "记忆设置", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = AppSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
            item {
                SwitchCard(
                    keywordOnly = embedding.mode == MemoryRetrievalMode.KEYWORD,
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
                )
            }
            item {
                RetrievalCard(
                    config = embedding,
                    recall = recall,
                    onOpen = onOpenRetrieval,
                )
            }
            state?.let { current ->
                item { SummaryLine(current.chats) }
                if (current.orphanCount > 0) {
                    item {
                        OrphanRow(
                            count = current.orphanCount,
                            bytes = current.orphanBytes,
                            onClean = onCleanOrphans,
                        )
                    }
                }
            }
        }
    }
}
@Composable
private fun GroupLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = LocalAppColors.current.accent,
        modifier = Modifier.padding(
            start = AppSpacing.md,
            end = AppSpacing.md,
            top = AppSpacing.md,
            bottom = AppSpacing.xs,
        ),
    )
}
@Composable
private fun SwitchCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    takeover: Boolean,
    onToggleTakeover: (Boolean) -> Unit,
    ghostEnabled: Boolean,
    onToggleGhost: (Boolean) -> Unit,
    autoThreshold: Int,
    onPickAutoThreshold: (Int) -> Unit,
    memoryBudget: Int,
    onPickMemoryBudget: (Int) -> Unit,
    state: AgentClient.ChatMemoryState?,
    keywordOnly: Boolean = false,
) {
    val ctx = LocalContext.current
    var advancedOpen by remember { mutableStateOf(false) }
    var thresholdPickerOpen by remember { mutableStateOf(false) }
    var budgetPickerOpen by remember { mutableStateOf(false) }
    var modelPickerOpen by remember { mutableStateOf(false) }
    // Read once per entry; the pref is written on every pick, so this is the only copy in the UI.
    var keepOpen by remember { mutableStateOf(false) }
    var keepFloors by remember { mutableStateOf(
        com.tavern.app.console.SettingsState.chatMemoryKeepFloors()
    ) }
    // The unit the archive is cut in, and the unit the hidden range follows.
    var blockOpen by remember { mutableStateOf(false) }
    var blockFloors by remember { mutableStateOf(
        com.tavern.app.console.SettingsState.chatMemoryBlockFloors()
    ) }
    var injectUser by remember { mutableStateOf(
        com.tavern.app.console.SettingsState.chatMemoryInjectUser()
    ) }
    // Read once per entry and after a save. The file is the source of truth for the pass, so the
    // row shows what that file says rather than a second copy of it in memory.
    var modelSummary by remember { mutableStateOf(MemoryModelPreferences.summary(ctx)) }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(vertical = AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 4.dp)) {
                Column(modifier = Modifier.weight(1f).padding(end = AppSpacing.md)) {
                    Text("启用记忆功能", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 2.dp))
                    Text(
                        if (enabled) {
                            "每个聊天单独保存记忆；生成只带入本聊天的内容，整理也只读取本聊天。"
                        } else {
                            "关闭后不再带入记忆，整理同时停止。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary),
                    )
                }
                AppSwitch(checked = enabled, onCheckedChange = onToggle)
            }
            GroupLabel("整理")
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 4.dp)) {
                Column(modifier = Modifier.weight(1f).alpha(if (enabled) 1f else 0.45f).padding(end = AppSpacing.md)) {
                    Text("用模型整理", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 2.dp))
                    Text(
                        if (takeover) {
                            "调用模型生成摘要、条目与场景；每次整理至少一次调用，产生费用。"
                        } else {
                            "只按原文归类；摘要、条目与场景需要打开这个开关。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary),
                    )
                }
                AppSwitch(
                    checked = takeover,
                    enabled = enabled,
                    onCheckedChange = onToggleTakeover,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 4.dp)) {
                Column(modifier = Modifier.weight(1f).alpha(if (enabled && takeover) 1f else 0.45f)) {
                    Text("整理用的模型", style = MaterialTheme.typography.bodySmall)
                    Text(
                        modelSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary),
                    )
                }
                InlineTextAction(
                    text = "设置",
                    onClick = { modelPickerOpen = true },
                    enabled = enabled && takeover,
                )
            }
            // Everything below is a parameter of how the pass runs, not a decision the reader
            // has to make: the defaults work, and the four numbers in a row read as a form to fill
            // in. One row opens them for whoever wants to tune it.
            Spacer(Modifier.height(AppSpacing.sm))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                // The row sits inside a rounded card, so its highlight is rounded to the same
                // shape: a square band inside a card whose own corners are round reads as a
                // second, differently shaped surface.
                // The gutter is split between the outside and the inside of the highlight, so the
                // label stays on the same vertical line as the rows above it while the fill keeps
                // a margin from the card's edge.
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.xs)
                    // Concentric with the card: its radius minus the gutter this row leaves
                    // outside the fill. Two rounded corners of the same size, four points apart,
                    // do not look nested — they look like two shapes crowding each other.
                    .clip(ContinuousCornerShape(AppRadius.sm))
                    // The row keeps its height, and the ripple is cut to the card's own radius
                    // by the clip above.
                    .rowPressable { advancedOpen = !advancedOpen }
                    .padding(horizontal = AppSpacing.sm, vertical = 6.dp),
            ) {
                // The group labels above are the section headings; this row opens one, so it is
                // set in their type rather than in the type of the settings it reveals.
                Text(
                    "高级",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = LocalAppColors.current.accent,
                    modifier = Modifier.weight(1f),
                )
                ExpandChevron(
                    expanded = advancedOpen,
                    tint = LocalAppColors.current.accent,
                )
            }
            if (advancedOpen) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 4.dp)) {
                Column(modifier = Modifier.weight(1f).alpha(if (enabled && takeover) 1f else 0.45f)) {
                    // The state lives on the button to the right, so putting it in the title as
                        // well read as "automatic (off) ... off" — the same word twice on one line.
                    Text("自动整理", style = MaterialTheme.typography.bodySmall)
                    Text(
                        if (autoThreshold > 0) {
                            "待整理达到 $autoThreshold 层、且没有回复正在生成时整理，一次一个聊天，" +
                                "最近聊过的优先。"
                        } else {
                            "仅手动整理。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary),
                    )
                }
                InlineTextAction(
                    text = if (autoThreshold > 0) "$autoThreshold 层" else "关闭",
                    onClick = { thresholdPickerOpen = true },
                    enabled = enabled && takeover,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 4.dp)) {
                Column(modifier = Modifier.weight(1f).alpha(if (enabled) 1f else 0.45f).padding(end = AppSpacing.md)) {
                    // A block size, not a schedule: the old wording ("organise once every N floors") read as
                    // how often a pass runs, which is what the automatic switch above decides.
                    Text("每段摘要 $blockFloors 层", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 2.dp))
                    Text(
                        "一段一条摘要，按楼层范围排列，可查看与修改。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary),
                    )
                }
                InlineTextAction(
                    text = "$blockFloors 层",
                    onClick = { blockOpen = true },
                    enabled = enabled,
                )
            }
            GroupLabel("带入")
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 4.dp)) {
                Column(modifier = Modifier.weight(1f).alpha(if (enabled) 1f else 0.45f)) {
                    Text("每轮最多带入多少字", style = MaterialTheme.typography.bodySmall)
                    Text(
                        if (memoryBudget > 0) {
                            "每次生成最多带入 $memoryBudget 字。"
                        } else {
                            "按模型窗口的 6% 计算，范围 600–4000 字。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary),
                    )
                }
                // The automatic ceiling is a share of a prompt window that only the last turn
                // could measure, so it is named from that turn instead of being described.
                // Without the number the two choices cannot be compared.
                val automatic = state?.lastInjectedBudget ?: 0
                InlineTextAction(
                    text = when {
                        memoryBudget > 0 -> "$memoryBudget 字"
                        automatic > 0 -> "自动（$automatic 字）"
                        else -> "自动"
                    },
                    onClick = { budgetPickerOpen = true },
                    enabled = enabled,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 4.dp)) {
                Column(modifier = Modifier.weight(1f).alpha(if (enabled) 1f else 0.45f).padding(end = AppSpacing.md)) {
                    Text("记忆放在系统消息里", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 2.dp))
                    Text(
                        if (injectUser) "并入当前这条消息。" else "单独一条，与当前消息分开。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary),
                    )
                }
                AppSwitch(
                    // The switch means "put it back inside my sentence", so it reads off when the
                    // block has a turn of its own.
                    checked = injectUser,
                    enabled = enabled,
                    onCheckedChange = {
                        injectUser = it
                        com.tavern.app.console.SettingsState.setChatMemoryInjectUser(ctx, it)
                    },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 4.dp)) {
                Column(modifier = Modifier.weight(1f).alpha(if (enabled && takeover) 1f else 0.45f).padding(end = AppSpacing.md)) {
                    Text("旧消息换成记忆", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 2.dp))
                    Text(
                        ghostHint(enabled = enabled, takeover = takeover) + "保留最近 $keepFloors 层。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary),
                    )
                }
                InlineTextAction(
                    text = "$keepFloors 层",
                    onClick = { keepOpen = true },
                    enabled = enabled && takeover,
                )
                AppSwitch(
                    checked = ghostEnabled && enabled && takeover,
                    enabled = enabled && takeover,
                    onCheckedChange = onToggleGhost,
                )
            }
            }
            // The count in front of the reader: the switch decides when a pass may start, and that
            // decision is otherwise invisible until it happens. "Ten rows" read as "one pass per
            // ten rows" only because nothing on the page showed the backlog against it.
            if (autoThreshold > 0 && state != null) {
                val live = state.lastInjectedChat.removeSuffix(".jsonl")
                val liveCharacter = state.lastInjectedCharacter
                val backlog = if (live.isBlank()) null
                else state.chats.firstOrNull {
                    it.chatId == live && (liveCharacter.isBlank() || it.characterId == liveCharacter)
                }?.pending
                if (backlog != null) {
                    Text(
                        modifier = Modifier.padding(horizontal = AppSpacing.md),
                        text = when {
                            backlog >= autoThreshold ->
                                "最近读过的聊天待整理 $backlog 层，达到层数后自动整理。"
                            backlog > 0 ->
                                "最近读过的聊天待整理 $backlog 层，还差 ${autoThreshold - backlog} 层启动自动整理。"
                            else -> "最近读过的聊天没有待整理的楼层。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (backlog >= autoThreshold) {
                            LocalAppColors.current.accent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Spacer(Modifier.height(AppSpacing.xs))
            Text(
                modifier = Modifier.padding(horizontal = AppSpacing.md),
                text = state?.lastInjectedChars?.let {
                    // One bracket pair, not two in a row: the excerpt count belongs to the memory
                    // being described, and the time to the event, so they read as two clauses
                    // rather than as a bracket inside a bracket.
                    "上次生成带了 $it 字记忆" +
                        (if (state.lastInjectedExcerpts > 0) "（含 ${state.lastInjectedExcerpts} 段原文）" else "") +
                        "，" + formatTime(state.lastInjectedAt)
                } ?: if (enabled) "尚未带入记忆；开启后生成会带入本聊天的记忆。" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // A turn that brought nothing is the moment the switch is worth its cost, and the only
            // moment the reader has a reason to care. One sentence, with the number beside it.
            if (keywordOnly && state != null && state.lastInjectedChars == 0 && state.lastInjectedAt > 0) {
                Spacer(Modifier.height(AppSpacing.xs))
                Text(
                    "这一轮没有带入记忆。开启「按意思匹配」后，同一批问句的命中数约多一成。",
                    modifier = Modifier.padding(horizontal = AppSpacing.md),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Cue coverage is the number that decides whether a reworded question can still reach
            // an older row. An archive can look complete and fail every paraphrase, and nothing
            // else on this page would show it.
            state?.takeIf { it.cueEntries > 0 }?.let { current ->
                Spacer(Modifier.height(AppSpacing.xs))
                Text(
                    modifier = Modifier.padding(horizontal = AppSpacing.md),
                    text = if (current.cuedEntries >= current.cueEntries) {
                        "措辞不同也能命中的记忆已覆盖 ${current.cueEntries} 条"
                    } else {
                        "措辞不同也能命中的记忆 ${current.cuedEntries} / ${current.cueEntries} 条"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // An empty archive has several causes and one next step. Naming the cause would be a
            // history lesson; the reader standing on an empty page only needs the step. The step
            // costs a model call, so it is only offered while the switch above allows one.
            if (state?.emptyArchive == true && takeover) {
                Spacer(Modifier.height(AppSpacing.sm))
                Text(
                    "尚未整理。可从右上角菜单「全部整理」开始。",
                    modifier = Modifier.padding(horizontal = AppSpacing.md),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (thresholdPickerOpen) {
        AppAlertDialog(
            shape = AppPanelShape,
            onDismissRequest = { thresholdPickerOpen = false },
            title = { Text("积压多少层时开始整理") },
            text = {
                Column {
                    Text(
                        "待整理达到此层数后启动，没有回复正在生成时才开始。每次启动至少一次模型调用。" +
                            "分批大小与提示条数无关。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    listOf(0, 10, 20, 30, 50, 100).forEach { floors ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppRadius.sm))
                                .rowPressable {
                                    onPickAutoThreshold(floors)
                                    thresholdPickerOpen = false
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = autoThreshold == floors,
                                onClick = {
                                    onPickAutoThreshold(floors)
                                    thresholdPickerOpen = false
                                },
                            )
                            Text(
                                if (floors == 0) "关闭，只手动整理" else "$floors 层",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { thresholdPickerOpen = false }) { Text("取消") }
            },
        )
    }
    if (keepOpen) {
        AppAlertDialog(
            shape = AppPanelShape,
            onDismissRequest = { keepOpen = false },
            title = { Text("保留最近几层") },
            text = {
                Column {
                    Text(
                        "更早的楼层标成隐藏，不再发送给模型；关掉开关会把这里标过的楼层恢复。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    listOf(10, 20, 30, 40, 60, 80, 120).forEach { floors ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppRadius.sm))
                                .rowPressable {
                                    keepFloors = floors
                                    com.tavern.app.console.SettingsState.setChatMemoryKeepFloors(ctx, floors)
                                    keepOpen = false
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = keepFloors == floors,
                                onClick = {
                                    keepFloors = floors
                                    com.tavern.app.console.SettingsState.setChatMemoryKeepFloors(ctx, floors)
                                    keepOpen = false
                                },
                            )
                            Text(
                                "$floors 层",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { keepOpen = false }) { Text("取消") }
            },
        )
    }

    if (blockOpen) {
        AppAlertDialog(
            shape = AppPanelShape,
            onDismissRequest = { blockOpen = false },
            title = { Text("每段摘要多少层") },
            text = {
                Column {
                    Text(
                        "每一段单独生成一条摘要，按楼层范围排列。改小会多几次调用，改大则一次读得更久。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    listOf(20, 30, 40, 50, 75, 100, 150).forEach { floors ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppRadius.sm))
                                .rowPressable {
                                    blockFloors = floors
                                    com.tavern.app.console.SettingsState.setChatMemoryBlockFloors(ctx, floors)
                                    blockOpen = false
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = blockFloors == floors,
                                onClick = {
                                    blockFloors = floors
                                    com.tavern.app.console.SettingsState.setChatMemoryBlockFloors(ctx, floors)
                                    blockOpen = false
                                },
                            )
                            Text(
                                "$floors 层",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { blockOpen = false }) { Text("取消") }
            },
        )
    }

    if (budgetPickerOpen) {
        AppAlertDialog(
            shape = AppPanelShape,
            onDismissRequest = { budgetPickerOpen = false },
            title = { Text("记忆的字数上限") },
            text = {
                Column {
                    Text(
                        "每次生成最多带入的字数。数值越大，带入的条目越多，聊天原文可用空间越少。" +
                            "「自动」按模型窗口的 6% 计算（600–4000 字）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    SettingsState.MEMORY_BUDGET_CHOICES.forEach { chars ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppRadius.sm))
                                .rowPressable {
                                    onPickMemoryBudget(chars)
                                    budgetPickerOpen = false
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = memoryBudget == chars,
                                onClick = {
                                    onPickMemoryBudget(chars)
                                    budgetPickerOpen = false
                                },
                            )
                            Text(
                                if (chars == 0) "自动" else "$chars 字",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { budgetPickerOpen = false }) { Text("取消") }
            },
        )
    }
    if (modelPickerOpen) {
        MemoryModelDialog(
            initial = MemoryModelPreferences.load(ctx),
            onSave = { config ->
                MemoryModelPreferences.save(ctx, config)
                modelSummary = MemoryModelPreferences.summary(ctx)
                modelPickerOpen = false
            },
            onDismiss = { modelPickerOpen = false },
        )
    }
}
/**
 * Which connection the consolidation pass uses.
 *
 * Two choices, because there are two honest answers: the model already configured in the core,
 * or one picked for this job. The second is worth offering — consolidation reads whole chats and
 * is the most expensive thing the feature does — but it is not the default, since a reader who
 * configured one connection expects the console to use it.
 */
@Composable
private fun MemoryModelDialog(
    initial: MemoryModelConfig,
    onSave: (MemoryModelConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    var reuse by remember { mutableStateOf(initial.reuse) }
    var endpoint by remember { mutableStateOf(initial.endpoint) }
    var model by remember { mutableStateOf(initial.model) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    val ready = reuse || (endpoint.isNotBlank() && model.isNotBlank())

    AppAlertDialog(
        shape = AppPanelShape,
        onDismissRequest = onDismiss,
        title = { Text("整理用的模型") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                RetrievalModeRow(
                    label = "复用核心里的模型",
                    note = "与核心使用同一个模型。",
                    selected = reuse,
                    onPick = { reuse = true },
                )
                RetrievalModeRow(
                    label = "单独指定",
                    note = "整理需读取整段聊天；可指定成本更低的模型，聊天页仍使用核心模型。",
                    selected = !reuse,
                    onPick = { reuse = false },
                )
                if (!reuse) {
                    Spacer(Modifier.height(AppSpacing.sm))
                    OutlinedTextField(
                        value = endpoint,
                        onValueChange = { endpoint = it.trim() },
                        label = { Text("接口地址") },
                        placeholder = { Text("https://api.example.com/v1") },
                        singleLine = true,
                        colors = appTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it.trim() },
                        label = { Text("模型名") },
                        placeholder = { Text("my-model-7b") },
                        singleLine = true,
                        colors = appTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it.trim() },
                        label = { Text("密钥") },
                        singleLine = true,
                        colors = appTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    Text(
                        "地址与模型名填写完整后启用此连接；本机服务通常不需要密钥。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = {
                    // The fields are kept when switching back to reuse: the mode, not an empty
                    // box, is what decides, so nothing stale can be used by accident — and the
                    // alternative is retyping a key to compare two models.
                    onSave(MemoryModelConfig(reuse = reuse, endpoint = endpoint, model = model, apiKey = apiKey))
                },
            ) { Text("保存") }
        },
        dismissButton = {
            DialogDismissButton(onClick = onDismiss)
        },
    )
}
/**
 * The last request broken down by message.
 *
 * Memory is only one contributor and usually a small one; the window is mostly spent by the card,
 * the lore book and the history, none of which is ever shown as a size anywhere. The six largest
 * messages with their opening words are enough for the reader to name the part that has to go.
 */
@Composable
internal fun RequestShapeBlock(state: AgentClient.ChatMemoryState) {
    val over = state.lastWindow > 0 && state.lastSpent > state.lastWindow
    DiagnosisCard(
        title = "上一楼请求",
        summary = buildString {
            append("用了 ${tokenSize(state.lastSpent)} token")
            if (state.lastWindow > 0) append("，窗口 ${tokenSize(state.lastWindow)}")
            if (over) append("，超出 ${tokenSize(state.lastSpent - state.lastWindow)}")
            append("。")
        },
        summaryColor = if (over) MaterialTheme.colorScheme.error
        else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        val timing = buildList {
            state.lastBuildMs?.let { add("记忆准备 " + durationText(it)) }
            state.lastFirstByteMs?.let { add("等待回应 " + durationText(it)) }
            state.lastFirstTextMs?.let { add("出现首字 " + durationText(it)) }
        }
        if (timing.isNotEmpty()) {
            Text(
                timing.joinToString("，") + "。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = AppSpacing.xs),
            )
        }
        if (state.lastProviderStatus > 0) {
            Text(
                "这一楼没有生成：" + providerErrorText(state.lastProviderStatus, state.lastProviderDetail),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        when (state.lastSkipped) {
            "prompt-full" -> Text(
                "历史已经占满窗口，这一楼没有带记忆。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            "no-room" -> Text(
                "窗口剩下的空间不够放记忆，这一楼没有带记忆。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.lastParts.forEach { part ->
            Text(
                "${requestRoleName(part.role)} ${tokenSize(part.tokens)}：${part.head}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/**
 * How the excerpt half of the memory finds an old turn.
 *
 * Two ways to miss: the reader asked in other words, or the reader asked about something the
 * archive never recorded. Only the first is a retrieval problem, and this card exists to make the
 * difference visible — plus to say plainly when the local model is not loaded, because a silent
 * fallback to word matching is indistinguishable from a memory that simply forgot.
 */
@Composable
private fun RetrievalCard(
    config: MemoryEmbeddingConfig,
    recall: AgentClient.RecallStatus?,
    onOpen: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("原文检索", style = MaterialTheme.typography.bodySmall)
                    Text(
                        // The two modes' numbers come from the same 52 questions on one archive, so
                        // the comparison is the reason to switch rather than a slogan.
                        when (config.mode) {
                            MemoryRetrievalMode.KEYWORD ->
                                "只比对字面，措辞不同时匹配不到。同一批问句命中 73%。"
                            MemoryRetrievalMode.LOCAL ->
                                "在本机计算向量后比对，措辞不同也能匹配。同一批问句命中 87%，首次会慢一些。"
                            MemoryRetrievalMode.SERVICE ->
                                "向填写的地址发送句子以计算向量；每次生成发送一次请求。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary),
                    )
                }
                TextButton(onClick = onOpen) { Text("设置") }
            }
            recallLine(config, recall)?.let { line ->
                Spacer(Modifier.height(AppSpacing.xs))
                Text(
                    line,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
/**
 * What the ranking was told before it looked, not what it found.
 *
 * Phrased as weighted-by rather than a bare list: a list of names above an empty result reads as
 * the matches, and an empty answer then looks self-contradictory to whoever asked.
 */
internal fun sceneLine(search: AgentClient.MemorySearch?): String {
    if (search == null) return ""
    val parts = mutableListOf<String>()
    if (search.people.isNotEmpty()) parts += "在场 " + search.people.joinToString("、")
    if (search.place.isNotBlank()) parts += "地点 " + search.place
    return if (parts.isEmpty()) {
        "排序时没有在场人物和地点可用"
    } else {
        "排序时按" + parts.joinToString("、") + "加权"
    }
}
/**
 * What is wrong with a service address, said as the fix rather than the symptom.
 *
 * The failures people hit are the same three every time: a trailing slash, a missing `/v1`, and a
 * chat model in a field that wants an embedding model. Each one already has a known repair, so the
 * dialog says it while the field is being typed instead of leaving a failed first request to
 * explain it afterwards.
 */
internal fun serviceAddressIssue(endpoint: String, model: String): String? {
    val address = endpoint.trim()
    val name = model.trim()
    if (address.isEmpty() || name.isEmpty()) return null
    if (!address.startsWith("http://") && !address.startsWith("https://")) {
        return "地址以 http:// 或 https:// 开头"
    }
    if (address.endsWith("/")) return "去掉地址末尾的斜杠"
    if (!address.contains("/v1")) return "地址通常以 /v1 结尾"
    // A chat model answers on a different path with a different shape; sending sentences to one is
    // the most common "configured but never used" report.
    val looksLikeChat = listOf("gpt-4o", "gpt-4", "gpt-3.5", "claude", "deepseek-chat", "gemini-pro", "glm-4", "qwen-max")
        .any { name.lowercase().contains(it) }
    val looksLikeEmbedding = listOf("embed", "bge", "m3e", "gte").any { name.lowercase().contains(it) }
    if (looksLikeChat && !looksLikeEmbedding) return "这里填向量模型，不是聊天模型，如 text-embedding-3-small"
    return null
}
private fun recallLine(config: MemoryEmbeddingConfig, recall: AgentClient.RecallStatus?): String? {
    if (!config.retrieval) return null
    if (recall == null) return null
    if (config.mode == MemoryRetrievalMode.SERVICE) {
        return "接口：" + config.model.trim() + "（" + config.endpoint.trim() + "）"
    }
    return when {
        // "Ready" answers whether the model can respond, not what it costs to use. Turning this on
        // starts a pass over every sentence of the chat, and on a long role-play that pass runs for
        // tens of minutes on the device — so the line says the price as well as the state, instead
        // of reporting readiness and leaving the fan noise to explain the rest.
        recall.ok -> "本地模型已就绪。首次使用需为这个聊天建立索引，耗时随篇幅增加，期间占用处理器。"
        // The model is a separate download now. "Not loaded" would read as a fault when the
        // answer is a button one screen away.
        // The model ships inside the app, so "not downloaded" would send the reader looking for a
        // download that does not exist: what is wrong is the copy on disk, and reinstalling is
        // the one action that puts it back.
        recall.detail == "missing" -> "本地模型文件缺失，检索先按字面进行。"
        // A load was started within the last few seconds. Saying "not loaded" there reads as a
        // failure at the exact moment it is succeeding.
        recall.detail == "loading" -> "本地模型正在加载，期间按字面检索。"
        recall.detail.isNotBlank() && recall.detail != "ready" ->
            "本地模型未加载（${recall.detail}），检索按字面进行。"
        else -> "本地模型未加载，检索按字面进行。"
    }
}
/** State of the model download; owned by the dialog that starts it. */
private data class ModelInstallState(
    val running: Boolean = false,
    val progress: Float = 0f,
    val speed: String = "",
    val message: String = "",
)

/**
 * Runs the download and unpack off the dialog's composition.
 *
 * The copy is hundreds of megabytes; launched from the page's own scope, leaving the dialog
 * cancelled it partway and left a truncated archive in the staging directory. It finishes here
 * whether or not the dialog is still open, and the next visit reads the result from the disk.
 */
private object ModelInstallTask {
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun run(block: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = worker.launch { block() }
    }
}
@Composable
internal fun RetrievalDialog(
    initial: MemoryEmbeddingConfig,
    onDismiss: () -> Unit,
    onModelInstalled: () -> Unit,
    onSave: (MemoryEmbeddingConfig) -> Unit,
    /** First visit: the three ways are explained before they are chosen. */
    firstRun: Boolean = false,
) {
    var mode by remember { mutableStateOf(initial.mode) }
    var endpoint by remember { mutableStateOf(initial.endpoint) }
    var model by remember { mutableStateOf(initial.model) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var throttle by remember { mutableStateOf(initial.throttle) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Asked once, not per recomposition: the answer only changes through the button below, and a
    // file check on every keystroke in the service fields is work nobody asked for.
    var modelReady by remember { mutableStateOf(MemoryModelPack.installed(ctx)) }
    var install by remember { mutableStateOf(ModelInstallState()) }
    val addressIssue = if (mode == MemoryRetrievalMode.SERVICE) serviceAddressIssue(endpoint, model) else null
    val ready = mode != MemoryRetrievalMode.SERVICE
        || (endpoint.isNotBlank() && model.isNotBlank() && addressIssue == null)

    // Shared by both ways in: the outcome is "a directory appeared", and what to tell the page
    // afterwards does not depend on how the archive arrived.
    val settle: (String?) -> Unit = { failure ->
        if (failure != null) {
            install = ModelInstallState(message = failure)
        } else {
            modelReady = true
            install = ModelInstallState()
        }
    }

    // Asked after the session is open, not when the files land. The card reads its line from the
    // engine, and an engine that has not loaded yet answers "not-loaded" — so telling the page
    // first means it asks, gets "not loaded", and keeps showing that until the next refresh.
    val announce = suspend {
        withContext(Dispatchers.IO) { MemoryEmbedding.retry(ctx) }
        onModelInstalled()
    }

    val download: () -> Unit = {
        if (!install.running) {
            install = ModelInstallState(running = true)
            ModelInstallTask.run {
                val archive = MemoryModelPack.archiveFile(ctx)
                try {
                    withContext(Dispatchers.IO) { MemoryModelPack.clearStaging(ctx) }
                    DownloadTask(BuildConfig.MEMORY_MODEL_URL, archive) { progress, _, _, speed ->
                        install = install.copy(progress = progress, speed = speed)
                    }.start()
                    val failure = withContext(Dispatchers.IO) {
                        MemoryModelPack.installInto(archive, MemoryModelPack.dir(ctx))
                    }
                    archive.delete()
                    settle(failure)
                    if (failure == null) announce()
                } catch (error: Exception) {
                    archive.delete()
                    settle(error.message ?: "下载没有完成")
                }
            }
        }
    }

    // The same archive, handed over from wherever the reader already has it. A download that
    // cannot start — no network, a mirror that moved — is not a dead end, and neither is a phone
    // that reaches the internet only through another machine.
    val pickArchive = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            install = ModelInstallState(running = true)
            ModelInstallTask.run {
                val copy = MemoryModelPack.archiveFile(ctx)
                val failure = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openInputStream(uri)?.use { input ->
                            copy.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                        } ?: error("读不到这个文件")
                        MemoryModelPack.installInto(copy, MemoryModelPack.dir(ctx))
                    }.getOrElse { it.message ?: "读不到这个文件" }
                }
                copy.delete()
                settle(failure)
                if (failure == null) announce()
            }
        }
    }

    AppAlertDialog(
        shape = AppPanelShape,
        onDismissRequest = onDismiss,
        title = { Text(if (firstRun) "选择检索方式" else "检索方式") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (firstRun) {
                    Text(
                        "决定如何从较早消息中检索内容，可在记忆设置中修改。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(AppSpacing.md))
                }
                RetrievalModeRow(
                    label = "按字面匹配",
                    note = "仅带入含有相同文字的消息。",
                    selected = mode == MemoryRetrievalMode.KEYWORD,
                    onPick = { mode = MemoryRetrievalMode.KEYWORD },
                )
                RetrievalModeRow(
                    label = "按意思匹配（本机模型）",
                    note = "在本机计算向量并比对相似度；占用常驻内存，首次使用较慢。",
                    selected = mode == MemoryRetrievalMode.LOCAL,
                    onPick = { mode = MemoryRetrievalMode.LOCAL },
                    // Inside the option it configures. Standing between this option and the
                    // next one it read as belonging to neither, and a switch the reader cannot
                    // place is a switch they will not touch.
                    body = if (mode == MemoryRetrievalMode.LOCAL) {
                        {
                            Spacer(Modifier.height(AppSpacing.sm))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f).padding(end = AppSpacing.md)) {
                                    Text("建立索引时降低占用", style = MaterialTheme.typography.bodySmall)
                                    // A title and its explanation were set flush against each other, and
                                    // the paragraph then ran into the switch: the pair read as one dense
                                    // block at the moment the reader has to decide something.
                                    Spacer(Modifier.height(AppSpacing.xs))
                                    Text(
                                        "开启后分批计算，发热与卡顿减少，索引耗时增加；" +
                                            "关闭后连续计算，耗时较短，占用较高。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                AppSwitch(checked = throttle, onCheckedChange = { throttle = it })
                            }
                        }
                    } else {
                        null
                    },
                )
                if (mode == MemoryRetrievalMode.LOCAL && !modelReady) {
                    ModelDownloadBlock(
                        state = install,
                        onDownload = download,
                        onPickFile = { pickArchive.launch(arrayOf("application/zip", "application/octet-stream")) },
                    )
                }
                RetrievalModeRow(
                    label = "外部向量接口",
                    note = "兼容 /embeddings 的接口；每次生成发送一次请求，按服务额度计费。",
                    selected = mode == MemoryRetrievalMode.SERVICE,
                    onPick = { mode = MemoryRetrievalMode.SERVICE },
                )
                if (mode == MemoryRetrievalMode.SERVICE) {
                    Spacer(Modifier.height(AppSpacing.sm))
                    OutlinedTextField(
                        value = endpoint,
                        onValueChange = { endpoint = it.trim() },
                        label = { Text("接口地址") },
                        placeholder = { Text("https://api.example.com/v1") },
                        singleLine = true,
                        colors = appTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it.trim() },
                        label = { Text("模型名") },
                        placeholder = { Text("my-embed-model") },
                        singleLine = true,
                        colors = appTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it.trim() },
                        label = { Text("密钥") },
                        singleLine = true,
                        colors = appTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(AppSpacing.sm))
                Text(
                    addressIssue ?: "地址与模型名填写完整后启用；否则使用本机模型。",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (addressIssue != null) LocalAppColors.current.warning
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = {
                    onSave(
                        MemoryEmbeddingConfig(
                            retrieval = mode != MemoryRetrievalMode.KEYWORD,
                            // Leaving the address in place while picking the local model would keep
                            // the service alive; the switch is what the engine reads.
                            endpoint = if (mode == MemoryRetrievalMode.SERVICE) endpoint else "",
                            model = if (mode == MemoryRetrievalMode.SERVICE) model else "",
                            apiKey = if (mode == MemoryRetrievalMode.SERVICE) apiKey else "",
                            autoIndex = initial.autoIndex,
                            throttle = throttle,
                        )
                    )
                },
            ) { Text("保存") }
        },
        dismissButton = {
            DialogDismissButton(onClick = onDismiss)
        },
    )
}
/**
 * The download prompt that sits under the local model option.
 *
 * It is part of the option rather than a separate page because the model has no meaning on its
 * own: it is what "local model" needs in order to work, and the cost of saying yes is one tap and
 * a wait, shown here rather than discovered later by a memory that quietly kept using words.
 */
@Composable
private fun ModelDownloadBlock(
    state: ModelInstallState,
    onDownload: () -> Unit,
    onPickFile: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = AppSpacing.xxl, end = AppSpacing.xs, bottom = AppSpacing.xs),
        shape = RoundedCornerShape(AppRadius.sm),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    ) {
        Column(modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm)) {
            when {
                state.running -> {
                    Text(
                        "正在下载模型" + if (state.speed.isBlank()) "" else "（${state.speed}）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(AppSpacing.xs))
                    AppProgressBar(progress = state.progress)
                    Spacer(Modifier.height(AppSpacing.xs))
                    Text(
                        if (state.progress > 0f) "${(state.progress * 100).toInt()}%" else "正在连接",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.message.isNotBlank() -> {
                    Text(
                        "下载没有完成：${state.message}",
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalAppColors.current.error,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDownload) { Text("重试") }
                        TextButton(onClick = onPickFile) { Text("从文件安装") }
                    }
                }
                else -> {
                    Text(
                        "模型随应用提供，在本机计算向量。文件缺失时可重新下载或从文件安装。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // Both ways in, from the start: a reader whose network cannot reach the
                    // download host should not have to fail once to discover the other door.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDownload) { Text("下载") }
                        TextButton(onClick = onPickFile) { Text("从文件安装") }
                    }
                }
            }
        }
    }
}
@Composable
private fun RetrievalModeRow(
    label: String,
    note: String,
    selected: Boolean,
    onPick: () -> Unit,
    body: (@Composable () -> Unit)? = null,
) {
    Row(
        // Centred against a one-line option, but pinned to the top once the option carries a
        // block of its own: a radio halfway down three paragraphs is no longer marking the
        // first line it sits beside.
        verticalAlignment = if (body == null) Alignment.CenterVertically else Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            // This option opens a settings block, so the row is taller after it expands than
            // when the press starts; a size-derived ripple radius would then leave the corners
            // uncovered. A fixed radius large enough for the expanded row keeps the disc filling
            // the whole rounded plate at every height.
            .clip(RoundedCornerShape(AppRadius.sm))
            .rowPressable(radius = 480.dp, onClick = onPick)
            .padding(vertical = 4.dp),
    ) {
        RadioButton(selected = selected, onClick = onPick)
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary),
            )
            body?.invoke()
        }
    }
}
