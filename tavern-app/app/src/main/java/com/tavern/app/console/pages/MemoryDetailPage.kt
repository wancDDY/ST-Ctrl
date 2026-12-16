package com.tavern.app.console.pages

import com.tavern.app.console.components.AppAlertDialog
import com.tavern.app.console.components.InlineTextAction
import com.tavern.app.console.components.ExpandChevron
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import com.tavern.app.console.theme.cardPressSpring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs
import com.tavern.app.console.AgentClient
import com.tavern.app.console.MemoryEmbeddingConfig
import com.tavern.app.console.components.ConfirmDialog
import com.tavern.app.console.components.SwipeAction
import com.tavern.app.console.components.SwipeActionRow
import com.tavern.app.console.components.DialogConfirmButton
import com.tavern.app.console.components.DialogDismissButton
import com.tavern.app.console.components.LoadingState
import com.tavern.app.console.components.PageTopBar
import com.tavern.app.console.components.appTextFieldColors
import com.tavern.app.console.memory.MemoryTimeline
import com.tavern.app.console.memory.MemoryTimelineGroup
import com.tavern.app.console.components.AppSwitch
import com.tavern.app.console.theme.LocalAppColors
import androidx.compose.foundation.lazy.LazyItemScope
import com.tavern.app.console.theme.FluentMotionSpec
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.theme.enterExpand
import com.tavern.app.console.theme.exitShrink
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.offsetSpring
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect

@Composable
internal fun DetailPage(
    chat: AgentClient.ChatMemory,
    detail: AgentClient.MemoryDetail?,
    loading: Boolean,
    /** Why [detail] is empty, when the read never came back. */
    detailFailure: MemoryReadFailure = MemoryReadFailure.NONE,
    /** Reads this chat again; the same call the page's own refresh makes. */
    onRetryDetail: () -> Unit = {},
    running: Boolean,
    progressText: String?,
    enabled: Boolean,
    /** Whether the running service already allows a model call; the switch alone is not enough. */
    takeoverReady: Boolean,
    /** Whether a model writes this archive at all; off means the rows come from the rule ledger. */
    takeover: Boolean = true,
    onBack: () -> Unit,
    onRun: () -> Unit,
    /** Puts the watermark back to the first skipped floor and reads it again. */
    onRewindSkipped: () -> Unit,
    /** Runs the action, or explains the progress counters first. */
    requestRun: (() -> Unit) -> Unit,
    /** Asks the running pass to stop. The menu offers it in place of starting one. */
    onStop: () -> Unit,
    /** A stop was asked for and the pass has not unwound yet. */
    stopping: Boolean,
    onDeleteEntry: (AgentClient.MemoryEntry) -> Unit,
    /** Opens the editor for one archive row: the reader's own account of a block of floors. */
    onEditScene: (AgentClient.MemoryScene) -> Unit,
    onPin: (AgentClient.MemoryEntry, Boolean) -> Unit,
    onAddEntry: () -> Unit,
    onUndo: () -> Unit,
    onForget: () -> Unit,
    onClear: () -> Unit,
    onSource: (Int, Int) -> Unit,
    onOpenGraph: () -> Unit,
    onToggleDisabled: (Boolean) -> Unit,
    embedding: MemoryEmbeddingConfig,
    warm: AgentClient.WarmStatus?,
    onWarm: () -> Unit,
    probe: AgentClient.ProbeResult?,
    probing: Boolean,
    onProbe: () -> Unit,
    search: AgentClient.MemorySearch?,
    preview: AgentClient.MemoryPreview? = null,
    searching: Boolean,
    onSearch: (String) -> Unit,
    /** The version the running build writes, to compare this archive against. */
    currentPromptVersion: Int,
    onRebuild: () -> Unit,
    /** Set while the runtime is reading this chat: which batch, or how far it has got. */
    passLabel: String? = null,
    /** Shown as a toast when the button is pressed with nothing to do. */
    onExplain: (String) -> Unit = {},
    /**
     * The last generation's own numbers. The trace belongs to whichever chat generated last, so
     * the page shows it only for that chat: a request measured on another chat says nothing here.
     */
    request: AgentClient.ChatMemoryState? = null,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // The two actions that change or remove what this page is showing. They sat at the end of
        // a timeline that runs to a hundred-odd rows, so reaching them meant scrolling past
        // everything the reader had already read.
        var menuOpen by remember { mutableStateOf(false) }
        // A press that re-reads the chat from the top replaces every row the archive holds, so it is
        // named for what it does and asks first. Under the label for an incremental pass the same
        // press rewrote a 178-row archive without a word and left the reader watching an empty
        // timeline.
        var rewriteOpen by remember { mutableStateOf(false) }
        PageTopBar(
            title = memoryChatTitle(chat.chatId),
            onBack = onBack,
            actions = {
                // The bar carries the pass itself plus one menu. Everything rarer, and everything
                // that removes something, stays inside that menu so the title keeps its room.
                val busyNow = running || passLabel != null
                // Only the states in which a pass cannot start at all. Whether there is work is
                // the service's answer to give: predicting it here meant a reader who pressed the
                // button was told to wait for five more messages, when the floors that were left
                // out were the two the pass holds back on purpose.
                val blocked = when {
                    busyNow -> "正在整理这个聊天"
                    !enabled -> "记忆总开关关着"
                    !takeoverReady -> "模型接管是关的"
                    detail == null -> "还没读到这个聊天的记忆"
                    else -> ""
                }
                // Starting at the first floor is not a resume: the archive has nothing to compare
                // the chat against, so the pass reads it whole and rewrites what it holds.
                val rewritesAll = detail?.let { it.restarted && it.rebuildFrom <= 0 } == true
                if (rewriteOpen) {
                    ConfirmDialog(
                        title = "重新整理这个聊天",
                        message = "档案缺少可用的楼层指纹，将从第 1 层重读并重写全部记忆。" +
                            (detail?.entries?.size?.takeIf { it > 0 }?.let { "现有 $it 条会被替换。" } ?: ""),
                        confirmText = "重新整理",
                        onConfirm = {
                            rewriteOpen = false
                            onRun()
                        },
                        onDismiss = { rewriteOpen = false },
                    )
                }
                // The pass is what this page is for, so it stays in the bar instead of sitting one
                // tap deeper inside the menu. A state that cannot start is greyed rather than
                // disabled: the press still has to be able to say why nothing happened.
                TextButton(
                    onClick = {
                        when {
                            busyNow -> onStop()
                            blocked.isNotEmpty() -> onExplain(blocked)
                            rewritesAll -> rewriteOpen = true
                            else -> requestRun(onRun)
                        }
                    },
                    enabled = !stopping,
                ) {
                    Text(
                        text = when {
                            stopping -> "停止中…"
                            busyNow -> "停止整理"
                            rewritesAll -> "重新整理"
                            else -> "整理"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (!stopping && (busyNow || blocked.isEmpty())) {
                            LocalAppColors.current.accent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = AppAlpha.onSurfaceTertiary)
                        },
                    )
                }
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
                            text = { Text("关系图") },
                            enabled = detail != null,
                            onClick = {
                                menuOpen = false
                                onOpenGraph()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("忘掉一个话题") },
                            onClick = {
                                menuOpen = false
                                onForget()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("清空此聊天的记忆") },
                            onClick = {
                                menuOpen = false
                                onClear()
                            },
                        )
                    }
                }
            },
        )
        when {
            loading -> LoadingState(text = "正在读取记忆")
            detail == null -> RetryHint(
                text = readFailureText(detailFailure),
                onRetry = onRetryDetail,
            )
            else -> {
                // Three pages, because one page meant scrolling past ten blocks of running
                // information to reach the rows — the thing this screen exists for. Each pane
                // answers one question: what does it remember, what does it think is true now,
                // and is it working.
                var pane by remember(detail.chatId) { mutableStateOf(MemoryPane.Memory) }
                MemoryPaneHeader(
                    detail = detail,
                    pending = detail.pending,
                    skipped = chat.skippedFloors,
                    selected = pane,
                    onSelect = { pane = it },
                )
                val groups = remember(detail.entries, detail.scenes) {
                    MemoryTimeline.group(detail.entries, detail.scenes)
                }
                val motion = LocalFluentMotion.current
                // The three panes swap their rows in place. Without a transition the old rows
                // vanish and the new ones appear between two frames, which reads as the page
                // being redrawn rather than turned. A short slide in the direction of travel is
                // enough: the reader already knows which way they tapped.
                AnimatedContent(
                    targetState = pane,
                    transitionSpec = {
                        val forward = targetState.ordinal > initialState.ordinal
                        val shift = { full: Int -> if (forward) full / 10 else -full / 10 }
                        (fadeIn(tween(motion.normalMs, easing = motion.easing)) +
                            slideInHorizontally(
                                animationSpec = motion.offsetSpring(motion.pageF),
                                initialOffsetX = shift,
                            )).togetherWith(
                            fadeOut(tween(motion.quickMs, easing = motion.easingOut)),
                        )
                    },
                    label = "memoryPane",
                ) { current ->
                    // Inner rows keep their original indentation; rebasing three hundred lines
                    // to save four spaces would bury the edit in whitespace.
                    val pane = current
                // One row open at a time, owned here: a row cannot see its siblings, and two open
                // rows make the list look like it has two selections.
                var openEntryId by remember { mutableStateOf<String?>(null) }
                val timelineState = rememberLazyListState()
                // Scrolling away from an open row leaves a delete button parked in the middle of
                // the screen with no memory of what it belongs to.
                //
                // isScrollInProgress alone fired the moment the list won a mostly-horizontal drag,
                // so a finger that wobbled vertically watched the row it had just opened snap shut.
                // The close now waits for one gesture to travel a few points, and the flow outlives
                // a scroll's start and stop instead of restarting on both.
                val closeThresholdPx = with(LocalDensity.current) { AppSpacing.sm.roundToPx() }
                LaunchedEffect(timelineState) {
                    var travelled = 0
                    var previous = timelineState.firstVisibleItemScrollOffset
                    snapshotFlow {
                        timelineState.isScrollInProgress to timelineState.firstVisibleItemScrollOffset
                    }
                        .distinctUntilChanged()
                        .collect { (scrolling, offset) ->
                            // Distance is summed over the gesture: a slow drag moves a point or two
                            // per frame, and comparing frames alone would never reach the threshold.
                            if (scrolling) {
                                travelled += abs(offset - previous)
                                if (travelled >= closeThresholdPx) openEntryId = null
                            } else {
                                travelled = 0
                            }
                            previous = offset
                        }
                }
                LazyColumn(
                state = timelineState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = AppSpacing.lg,
                    end = AppSpacing.lg,
                    // The tab strip already carries four points below it; another eight put the
                    // first card far enough from the strip to read as a separate section.
                    top = AppSpacing.xs,
                    bottom = AppSpacing.xxl,
                ),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
            ) {
                // First, because it answers the question the page raises before anything else:
                // why the numbers below are about to change on their own.
                if (passLabel != null) {
                    item {
                        // Card colour with a bar down the left, not the wash the selected options
                        // use: a pass is something the app is doing, not something the reader
                        // picked, and the tint made it read as a highlighted choice.
                        val accent = LocalAppColors.current.accent
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = AppCardShape,
                            color = MaterialTheme.colorScheme.surface,
                        ) {
                            Row(
                                modifier = Modifier.padding(
                                    horizontal = AppSpacing.md,
                                    vertical = AppSpacing.sm,
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(28.dp)
                                        .background(accent, RoundedCornerShape(2.dp)),
                                )
                                Spacer(Modifier.width(AppSpacing.sm))
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(AppSpacing.sm))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        if (stopping) "正在停止" else "正在整理这个聊天",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        // The batch line comes from the service and keeps naming
                                        // the call it is in until that call returns; repeating it
                                        // after a stop reads as the stop having been ignored.
                                        if (stopping) "当前这一步结束后停下" else passLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                // When the task island has no entry for this chat, the pass still has a progress
                // line. It sits with the status rather than under the tools, for the same reason
                // the failure does: a chat being read is the first thing the page should say.
                if (passLabel == null && progressText != null) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(AppSpacing.sm))
                            Text(
                                if (stopping) "正在停止，当前这一步结束后停下" else "正在整理，$progressText",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                // What went wrong comes first: this tab is opened to find out why the numbers
                // stopped, and a red line below six cards of tooling is the one thing a reader
                // scrolls past. The same order holds for the two other states that leave part of
                // the chat unread and for the archive that predates the current prompt.
                if (pane == MemoryPane.Diagnosis && detail.lastError.isNotEmpty()) {
                    item {
                        val wait = detail.retryAt - System.currentTimeMillis()
                        Column {
                            Text(
                                "上次整理未完成：" + memoryErrorText(detail.lastError),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            if (wait > 0) {
                                // Whose wait this is, and that the button is not affected. The old
                                // line named no subject, so it read as the app holding the feature
                                // back rather than the automatic pass backing off.
                                Text(
                                    "自动整理将在 " + retryInText(wait) + "后继续；期间可手动整理。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                // The claim is about the model switch, so it belongs to the state where memory is
                // on and that switch is off. With memory off there is no grouping at all, and the
                // row's own status already says so.
                if (pane == MemoryPane.Diagnosis && enabled && !takeover) {
                    item {
                        Text(
                            "当前只按原文归类。生成摘要与条目需开启「用模型整理」，开关在设置里。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // Above the cards that show what the archive holds: the reader is looking at rows
                // written to an older standard, and until they know that, the rows read as the
                // best this chat can do.
                if (pane == MemoryPane.Diagnosis && chat.staleAgainst(currentPromptVersion)) {
                    item {
                        StaleArchiveCard(
                            floorCount = chat.messageCount,
                            running = running,
                            canRebuild = enabled,
                            untagged = chat.untagged,
                            onRebuild = onRebuild,
                        )
                    }
                }
                // Above the switch: whether this chat can be found by meaning is the first
                // thing the page should answer, and it is the one item here that costs minutes.
                if (pane == MemoryPane.Diagnosis && embedding.retrieval) {
                    item { WarmCard(status = warm, onWarm = onWarm) }
                }
                // What the last request was made of. A request the provider refused for length
                // could not be explained from inside either app: the window is spent by a card
                // and a lore book that never appear as sizes, so the total looked arbitrary.
                if (pane == MemoryPane.Diagnosis && request != null && request.lastSpent > 0 &&
                    request.lastInjectedChat.removeSuffix(".jsonl") == chat.chatId &&
                    (request.lastInjectedCharacter.isBlank() || request.lastInjectedCharacter == chat.characterId)
                ) {
                    item { RequestShapeBlock(request) }
                }
                // Beside the check that costs minutes, one that costs nothing: quote turns of this
                // chat and see whether the excerpt search finds them again. No model call, so the
                // answer is there before the reader lifts their finger off the button.
                if (pane == MemoryPane.Diagnosis) item {
                    DiagnosisCard(
                        title = "核对原文",
                        summary = probeNote(probe),
                        action = {
                            InlineTextAction(
                                text = if (probing) "正在检测…" else "检测",
                                enabled = !probing,
                                onClick = onProbe,
                            )
                        },
                    )
                }
                // A row without cue words can only be reached by the words it happens to share. The
                // ratio was already on the settings page; the way to close it was not.
                // Only when there is a gap to close. A card that reports "all covered" is a block
                // of noise on a page the reader opens to find what is wrong.
                if (pane == MemoryPane.Diagnosis && chat.cuedEntries < chat.liveEntries) item {
                    CueCard(chat = chat, running = running, onRun = onRun)
                }
                val skippedFloors = chat.skippedFloors
                if (pane == MemoryPane.Diagnosis && skippedFloors > 0) item {
                    SkippedCard(
                        count = skippedFloors,
                        from = chat.skippedFrom,
                        to = chat.skippedTo,
                        running = running,
                        onRun = onRewindSkipped,
                    )
                }
                // The same search the prompt runs, asked by hand: typing a question here returns the
                // lines the block would have carried, with the people and the place it ranked them by.
                if (pane == MemoryPane.Diagnosis) item {
                    MemoryTestCard(
                        search = search,
                        preview = preview,
                        searching = searching,
                        onSearch = onSearch,
                    )
                }
                if (pane == MemoryPane.Diagnosis) item {
                    DiagnosisCard(
                        title = "此聊天使用记忆",
                        summary = if (chat.disabled) {
                            "已关闭：整理与带入均已停止。打开后从上次位置继续。"
                        } else {
                            "关闭后停止整理与带入；重新打开时从原位置继续。"
                        },
                        action = {
                            AppSwitch(
                                checked = !chat.disabled,
                                onCheckedChange = { onToggleDisabled(!it) },
                            )
                        },
                    )
                }
                val pinned = detail.entries.filter { it.pinned }
                // Always shown, even with nothing pinned: this card carries the only way to write a
                // row the pass never noticed, and a card that appears only once something is pinned
                // hides that way from the reader who needs it.
                if (pane == MemoryPane.Memory) item {
                    PinnedCard(
                        entries = pinned,
                        onUnpin = { onPin(it, false) },
                        onSource = onSource,
                        onAdd = onAddEntry,
                    )
                }
                if (pane == MemoryPane.Context) {
                    item { DigestCard(detail) }
                }
                if (pane == MemoryPane.Context) detail.state?.let { view ->
                    item { StateCard(view, onSource) }
                }
                if (pane == MemoryPane.Context && detail.entities.isNotEmpty()) {
                    item { CastCard(detail.entities) }
                }
                if (pane == MemoryPane.Context && detail.attributes.isNotEmpty()) {
                    item { AttributeCard(detail.attributes) }
                }
                if (pane == MemoryPane.Context && detail.events.isNotEmpty()) {
                    item { EventsCard(detail.events) }
                }
                if (pane == MemoryPane.Diagnosis && (detail.journal.isNotEmpty() || detail.forgotten.isNotEmpty())) {
                    item {
                        EditsCard(
                            journal = detail.journal,
                            forgotten = detail.forgotten,
                            onUndo = onUndo,
                        )
                    }
                }
                if (pane == MemoryPane.Memory) item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "记忆时间线",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            timelineCount(detail),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (pane == MemoryPane.Memory && detail.entries.isEmpty() && detail.scenes.isEmpty()) {
                    item {
                        Text(
                            "尚未整理。可从右上角菜单「整理」开始。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (pane == MemoryPane.Memory) {
                    itemsIndexed(
                        items = groups,
                        key = { _, group -> "${group.from}-${group.to}" },
                    ) { index, group ->
                        TimelineGroupCard(
                            group = group,
                            openEntryId = openEntryId,
                            onOpenEntry = { openEntryId = it },
                            onDelete = onDeleteEntry,
                            onEditScene = onEditScene,
                            onPin = onPin,
                            onSource = onSource,
                            // The newest stretch is what a reader opens the page to see; folding it
                            // too left the first screen with nothing but headers.
                            defaultExpanded = index == 0,
                            modifier = rowShift(motion),
                        )
                    }
                }
            }
                }
            }
        }
    }
}
/**
 * Writes one row by hand. A pass files only what the model noticed, and a detail it passed over had
 * no way in from anywhere on this page.
 */
@Composable
internal fun AddEntryDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, List<String>) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var cues by remember { mutableStateOf("") }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = AppPanelShape,
        title = { Text("添加记忆", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(400) },
                    label = { Text("这件事") },
                    minLines = 3,
                    maxLines = 6,
                    colors = appTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(AppSpacing.sm))
                OutlinedTextField(
                    value = cues,
                    onValueChange = { cues = it.take(60) },
                    label = { Text("措辞不同仍可命中") },
                    singleLine = true,
                    colors = appTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(AppSpacing.sm))
                Text(
                    "检索线索是提问该事时可能出现的说法，3–5 个，用逗号分隔。该条固定，不参与淘汰。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            DialogConfirmButton(
                text = "添加",
                enabled = text.isNotBlank(),
                onClick = {
                    onConfirm(
                        text.trim(),
                        cues.split('，', ',', '、').map { it.trim() }.filter { it.isNotEmpty() }.take(6),
                    )
                },
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
/**
 * Asks for the one word to forget. A topic is a name, a thing or a place: everything that mentions
 * it goes, including the sentences inside the summary and the scene that name it.
 */
@Composable
internal fun ForgetDialog(
    forgotten: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = AppPanelShape,
        title = { Text("忘掉一个话题", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.take(24) },
                    label = { Text("话题、人名或物品") },
                    singleLine = true,
                    colors = appTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(AppSpacing.sm))
                Text(
                    "删除与该话题相关的记忆、属性、事件，以及摘要、场景和状态中的对应内容。" +
                        "后续整理不会写入；聊天原文保留，按字面检索仍可能命中。" +
                        "可在「最近的改动」中撤销。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (forgotten.isNotEmpty()) {
                    Spacer(Modifier.height(AppSpacing.xs))
                    Text(
                        "已经忘掉：" + forgotten.joinToString("、"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            DialogConfirmButton(
                text = "忘掉",
                enabled = input.isNotBlank(),
                onClick = { onConfirm(input.trim()) },
            )
        },
        dismissButton = {
            DialogDismissButton(text = "取消", onClick = onDismiss)
        },
    )
}
/**
 * Movement for a row that sits below content changing height.
 *
 * A lazy list re-lays out in one frame, so opening one card made every card under it jump down by
 * the height of the block that appeared. The open was animated and the jump was not, and the jump
 * is the part the eye registers.
 */
internal fun LazyItemScope.rowShift(motion: FluentMotionSpec): Modifier =
    Modifier.animateItem(
        fadeInSpec = null,
        // The same tier the block itself opens on. A tween and a spring started together separate
        // in the middle, and the row would arrive at its new place after the block had finished
        // growing.
        placementSpec = motion.offsetSpring(motion.expand),
        fadeOutSpec = null,
    )
/**
 * One stretch of the timeline: the scene header when one was recorded, then its rows. Grouping is
 * what puts a date, a place and a cast above the facts that came from that stretch; a flat list
 * could only show a floor number.
 */
@Composable
private fun TimelineGroupCard(
    group: MemoryTimelineGroup,
    openEntryId: String?,
    onOpenEntry: (String?) -> Unit,
    onDelete: (AgentClient.MemoryEntry) -> Unit,
    onEditScene: (AgentClient.MemoryScene) -> Unit,
    onPin: (AgentClient.MemoryEntry, Boolean) -> Unit,
    onSource: (Int, Int) -> Unit,
    defaultExpanded: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val motion = LocalFluentMotion.current
    // A stretch can carry twenty rows and every row is a sentence. Folded, the card answers what
    // a reader scanning the timeline is asking — which stretch, how much is in it, how much of it
    // is pinned — and leaves the sentences for the one they open.
    var expanded by remember(group.from, group.to, defaultExpanded) {
        mutableStateOf(defaultExpanded)
    }
    // Routine rows — a price, a colour, a brand — answer a lookup, not "what happened here".
    // Listed beside the rows that changed the story they bury them, so they sit behind their own
    // fold. Open threads, pinned rows and anything the slice raised to salience 2 stay in view.
    var detailOpen by remember(group.from, group.to) { mutableStateOf(false) }
    val minor = group.entries.filter { !it.pinned && it.kind != "open" && it.salience <= 1 }
    val minorIds = minor.map { it.id }.toSet()
    val major = group.entries.filterNot { it.id in minorIds }
    val pinned = group.entries.count { it.pinned }
    // A stretch with no scene row still has to say something while folded, and the first row is
    // the closest thing to a headline it owns.
    val summary = group.scene?.summary.orEmpty().trim()
        .ifEmpty { group.entries.firstOrNull()?.text.orEmpty().trim() }
    // The whole card opens it, not the heading alone: a header strip that answers to a tap inside
    // a card that does not reads as a dead area.
    //
    // The feedback is the card going down under the finger, not a tint: this surface grows from
    // three lines to a screenful while the press is still held, so anything drawn for the old
    // shape — a ripple disc, a fill — either stays behind or darkens a screenful of text. Scale
    // survives the resize because it is applied to whatever the card turns into.
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = motion.cardPressSpring(),
        label = "memoryCardPress",
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(AppCardShape)
            .clickable(
                interactionSource = press,
                indication = null,
            ) { expanded = !expanded },
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = AppDimens.controlHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    groupHeadline(group),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(AppSpacing.sm))
                ExpandChevron(
                    expanded = expanded,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(AppDimens.iconInline),
                )
            }
            // The counts stay visible while folded, and they sit under the heading rather than
            // beside it: a place name is what makes this line long, and a number pushed against
            // it ends up centred between two wrapped lines.
            val accent = LocalAppColors.current.accent
            val plain = MaterialTheme.colorScheme.onSurfaceVariant
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = plain)) { append("${group.entries.size} 条") }
                    if (pinned > 0) {
                        withStyle(SpanStyle(color = plain)) { append("，") }
                        withStyle(SpanStyle(color = accent)) { append("$pinned 条固定") }
                    }
                    if (minor.isNotEmpty()) {
                        withStyle(SpanStyle(color = plain)) { append("，") }
                        withStyle(SpanStyle(color = plain)) { append("${minor.size} 条细节") }
                    }
                },
                style = MaterialTheme.typography.labelSmall,
            )
            // The folded preview and the opened block cross-fade on the same pair. Letting one
            // Text change its maxLines instead drops the row by the preview's height before the
            // block has grown, so opening reads as a jump followed by a grow.
            AnimatedVisibility(
                visible = !expanded,
                enter = motion.enterExpand(),
                exit = motion.exitShrink(),
            ) {
                Column {
                    if (summary.isNotEmpty()) {
                        Spacer(Modifier.height(AppSpacing.xs))
                        Text(
                            summary,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = expanded,
                enter = motion.enterExpand(),
                exit = motion.exitShrink(),
            ) {
                Column {
                    if (summary.isNotEmpty()) {
                        Spacer(Modifier.height(AppSpacing.xs))
                        Text(summary, style = MaterialTheme.typography.bodyMedium)
                    }
                    group.scene?.let { scene ->
                        // The summary is what the model will read in place of these floors, so it
                        // is editable here rather than only in the file.
                        TextButton(
                            onClick = { onEditScene(scene) },
                            contentPadding = PaddingValues(horizontal = 0.dp),
                        ) {
                            Text("改写这段摘要", style = MaterialTheme.typography.labelMedium)
                        }
                        if (scene.present.isNotEmpty()) {
                            Spacer(Modifier.height(AppSpacing.xs))
                            Text(
                                "在场：" + scene.present.joinToString("、"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (scene.event.isNotEmpty()) {
                            Text(
                                "变化：" + scene.event,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (major.isNotEmpty()) {
                        Spacer(Modifier.height(AppSpacing.sm))
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                            major.forEach { entry ->
                                TimelineEntryRow(
                                    entry = entry,
                                    onDelete = { onDelete(entry) },
                                    onPin = { onPin(entry, !entry.pinned) },
                                    onSource = onSource,
                                    expanded = openEntryId == entry.id,
                                    onExpandedChange = { open -> onOpenEntry(if (open) entry.id else null) },
                                )
                            }
                        }
                    }
                    if (minor.isNotEmpty()) {
                        Spacer(Modifier.height(AppSpacing.sm))
                        Text(
                            if (detailOpen) "收起细节" else "${minor.size} 条细节",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(AppRadius.sm))
                                .clickable { detailOpen = !detailOpen }
                                .padding(horizontal = AppSpacing.sm, vertical = AppSpacing.sm),
                        )
                        AnimatedVisibility(
                            visible = detailOpen,
                            enter = motion.enterExpand(),
                            exit = motion.exitShrink(),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                                minor.forEach { entry ->
                                    TimelineEntryRow(
                                        entry = entry,
                                        onDelete = { onDelete(entry) },
                                        onPin = { onPin(entry, !entry.pinned) },
                                        onSource = onSource,
                                        expanded = openEntryId == entry.id,
                                        onExpandedChange = { open -> onOpenEntry(if (open) entry.id else null) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
/** One fact inside a group: tags, the sentence, and the floors it came from. */
@Composable
private fun TimelineEntryRow(
    entry: AgentClient.MemoryEntry,
    onDelete: () -> Unit,
    onPin: () -> Unit,
    onSource: (Int, Int) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    // One fact, one plate. A dozen rows stacked as bare paragraphs read as a wall; the update page
    // already separates a version's notes from the row that opened them, and the same break is
    // what lets a reader stop at the fact they came for.
    //
    // Pin and delete moved behind a drag. Two labels on every row were the widest thing in a plate
    // this narrow, and they sat at the same weight as the fact itself, so a screen of entries read
    // as a screen of buttons. A pinned entry still shows the mark, so the state stays visible even
    // though the action does not.
    SwipeActionRow(
        endAction = SwipeAction(
            label = "删除",
            icon = Icons.Outlined.Delete,
            container = LocalAppColors.current.error,
            content = MaterialTheme.colorScheme.surface,
            onClick = onDelete,
        ),
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(AppRadius.sm),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(modifier = Modifier.padding(AppSpacing.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (entry.tags.isNotEmpty()) {
                        Text(
                            entry.tags.take(3).joinToString("，"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (entry.from >= 0) Spacer(Modifier.width(AppSpacing.xs))
                    Text(
                        if (entry.from >= 0) {
                            if (entry.to > entry.from) {
                                "第 ${entry.from + 1}–${entry.to + 1} 层"
                            } else {
                                "第 ${entry.from + 1} 层"
                            }
                        } else {
                            ""
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // Both labels are the entry's only controls and they sit side by side, so
                        // each has to own a full 48dp of height: a 22dp text was small enough that
                        // aiming for the pin landed on the floor link beside it and left the page.
                        modifier = if (entry.from >= 0) {
                            Modifier
                                .heightIn(min = AppDimens.controlHeight)
                                .clip(RoundedCornerShape(AppRadius.sm))
                                .clickable { onSource(entry.from, entry.to) }
                                .padding(horizontal = AppSpacing.sm)
                        } else {
                            Modifier
                        },
                    )
                    // Plain labels rather than TextButtons: a button carries a 58dp minimum width,
                    // and two of them beside the floor range pushed the last one onto a second line
                    // inside a plate this narrow.
                    Text(
                        if (entry.pinned) "取消固定" else "固定",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (entry.pinned) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .heightIn(min = AppDimens.controlHeight)
                            .clip(RoundedCornerShape(AppRadius.sm))
                            .clickable(onClick = onPin)
                            .padding(horizontal = AppSpacing.sm),
                    )
                }
                Text(entry.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * In-story date and time, place, then the floors; a scene's first line.
 *
 * The floor range is the bookkeeping behind the row, not what the row is about: leading with it
 * made every line start with "floors 461-474" and pushed the time and place — the part a reader
 * recognises — into the middle.
 */
private fun sceneHeadline(scene: AgentClient.MemoryScene): String {
    val parts = mutableListOf<String>()
    val whenText = listOf(scene.date, scene.time).filter { it.isNotEmpty() }.joinToString(" ")
    if (whenText.isNotEmpty()) parts += whenText
    if (scene.location.isNotEmpty()) parts += scene.location
    if (scene.from >= 0) {
        parts += if (scene.to >= 0) "第 ${scene.from + 1}–${scene.to + 1} 层" else "第 ${scene.from + 1} 层"
    }
    return parts.joinToString("｜")
}
/** A window with no scene row still gets its floor range as its heading. */
private fun groupHeadline(group: MemoryTimelineGroup): String {
    val scene = group.scene
    if (scene != null) return sceneHeadline(scene)
    if (group.from < 0) return "未标楼层"
    return "第 ${group.from + 1}–${group.to + 1} 层"
}
/**
 * People and places the chat keeps coming back to, with how often. Derived from the rows above, so
 * the counts are a read and never a second extraction.
 */
@Composable
private fun CastCard(entities: List<AgentClient.MemoryEntity>) {
    val people = entities.filter { it.kind == "person" && it.name.isNotEmpty() }.take(8)
    val places = entities.filter { it.kind == "place" && it.name.isNotEmpty() }.take(6)
    if (people.isEmpty() && places.isEmpty()) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            if (people.isNotEmpty()) {
                Text("人物", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(AppSpacing.xs))
                people.forEach { person ->
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        Text(
                            person.name + if (person.role.isNotEmpty()) "（" + person.role + "）" else "",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        val meta = buildList {
                            if (person.status.isNotEmpty()) add(person.status)
                            if (person.scenes > 0) add("出场 ${person.scenes} 段")
                            if (person.facts > 0) add("属性 ${person.facts} 条")
                            if (person.lastFrom >= 0) add("最近第 ${person.lastFrom + 1} 层")
                            if (person.aliases.isNotEmpty()) add("又称 " + person.aliases.joinToString("、"))
                        }.joinToString("，")
                        if (meta.isNotEmpty()) {
                            Text(
                                meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (places.isNotEmpty()) {
                Spacer(Modifier.height(AppSpacing.xs))
                Text("地点", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(AppSpacing.xs))
                places.forEach { place ->
                    Text(
                        place.name + if (place.scenes > 0) "，出场 ${place.scenes} 段" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
/**
 * One current value per subject and predicate. The floor is the one the value started at, and a
 * later confirmation floor is shown when the value has been restated since.
 */
@Composable
private fun AttributeCard(attributes: List<AgentClient.MemoryAttribute>) {
    val grouped = attributes.filter { it.subject.isNotEmpty() && it.value.isNotEmpty() }
        .groupBy { it.subject }
        .entries
        .take(10)
    if (grouped.isEmpty()) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            Text("属性", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(AppSpacing.xs))
            grouped.forEach { (subject, rows) ->
                Text(subject, style = MaterialTheme.typography.bodyMedium)
                rows.take(6).forEach { row ->
                    val floor = buildList {
                        if (row.from >= 0) {
                            add(
                                if (row.to >= 0) {
                                    "第 ${row.from + 1}–${row.to + 1} 层"
                                } else {
                                    "第 ${row.from + 1} 层起"
                                },
                            )
                        }
                        if (row.seen > row.from) add("第 ${row.seen + 1} 层确认")
                    }.joinToString("，")
                    Text(
                        row.predicate + "：" + row.value + if (floor.isNotEmpty()) "（$floor）" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
/**
 * The turning points, newest first. The digest says how the story got here; this is the short list
 * of changes with the reason the digest drops, which is what a "why" turn is asking about.
 */
@Composable
private fun EventsCard(events: List<AgentClient.MemoryEvent>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            Text("转折", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(AppSpacing.xs))
            events.takeLast(4).reversed().forEach { event ->
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Text(event.text, style = MaterialTheme.typography.bodyMedium)
                    val detail = buildList {
                        if (event.whenText.isNotEmpty()) add(event.whenText)
                        if (event.cause.isNotEmpty()) add("起因：" + event.cause)
                        if (event.effect.isNotEmpty()) add("结果：" + event.effect)
                    }.joinToString("，")
                    if (detail.isNotEmpty()) {
                        Text(
                            detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
/** The chat turns a stored row was read from, so a value that looks wrong can be checked. */
@Composable
internal fun SourceDialog(turns: List<AgentClient.SourceTurn>, onDismiss: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceSecondary),
        shape = AppPanelShape,
        title = { Text("这段记忆的来源", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                turns.forEach { turn ->
                    Text(
                        "第 ${turn.index} 条，${turn.speaker}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(turn.text, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(AppSpacing.sm))
                }
            }
        },
        confirmButton = { DialogConfirmButton(text = "知道了", onClick = onDismiss) },
    )
}
/** The depth chip's label in Chinese numerals; past ten it falls back to the digit. */
private fun layerLabel(layer: Int): String =
    listOf("一", "二", "三", "四", "五", "六", "七", "八", "九", "十")
        .getOrNull(layer - 1)?.plus("层") ?: "${layer}层"
@Composable
internal fun LayerSelector(
    layers: List<Int>,
    counts: Map<Int, Int>,
    total: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
        // A chip selects everything up to its depth, so the number printed on it is
        // cumulative. The plain label read as "this ring holds that many", which made the
        // widest chip look identical to the total chip when no deeper ring exists.
        val choices = buildList {
            add(Int.MAX_VALUE to "全部")
            layers.forEach { layer -> add(layer to layerLabel(layer) + "内") }
        }
        choices.forEach { (limit, label) ->
            val count = if (limit == Int.MAX_VALUE) total else counts[limit] ?: 0
            val active = selected == limit
            // Clip before the click modifier: the press ripple then follows the rounded shape
            // instead of spilling into a rectangle wider than the chip.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(AppRadius.sm))
                    .background(
                        if (active) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                    )
                    .clickable { onSelect(limit) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (count > 0) "$label $count" else label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
                )
            }
        }
    }
}
