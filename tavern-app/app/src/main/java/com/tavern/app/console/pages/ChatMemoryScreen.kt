package com.tavern.app.console.pages

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tavern.app.console.AgentClient
import com.tavern.app.console.MemoryRuntimeState
import com.tavern.app.console.MemoryEmbeddingPreferences
import com.tavern.app.console.MemoryTaskState
import com.tavern.app.console.components.AppAlertDialog
import com.tavern.app.console.memoryChatKey
import com.tavern.app.console.SettingsState
import com.tavern.app.console.components.InlineTextAction
import com.tavern.app.console.components.ConfirmDialog
import com.tavern.app.console.memory.MemoryEmbedding
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.runMemoryDispatch
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.rowPressable
import com.tavern.app.node.NodeState
import com.tavern.app.util.AppToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Per-chat memory. One chat, one memory: an offline pass reads the messages added since the last
 * pass and folds them into a rolling digest plus a list of facts and open threads.
 *
 * The list answers "which chats are behind"; the detail page answers "what does this chat
 * remember", which is the part the reader could not see before.
 */
@Composable
fun ChatMemoryScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<AgentClient.ChatMemoryState?>(null) }
    var loading by remember { mutableStateOf(true) }
    /** Why [state] is empty, so the list can name a timeout and a stopped service apart. */
    var stateFailure by remember { mutableStateOf(MemoryReadFailure.NONE) }
    /** The same for the open chat's detail payload. */
    var detailFailure by remember { mutableStateOf(MemoryReadFailure.NONE) }
    // The pass lives on the shared object, so leaving this page does not cancel it. The island
    // reads the same flow.
    val task by MemoryTaskState.running.collectAsState()
    val finished by MemoryTaskState.finished.collectAsState()
    val busy = task != null
    var enabled by remember { mutableStateOf(SettingsState.chatMemoryEnabled()) }
    var takeover by remember { mutableStateOf(SettingsState.memoryAgentTakeover()) }
    var ghostEnabled by remember { mutableStateOf(SettingsState.chatMemoryGhostEnabled()) }
    var autoThreshold by remember { mutableStateOf(SettingsState.chatMemoryPendingThreshold()) }
    var memoryBudget by remember { mutableStateOf(SettingsState.chatMemoryBudget()) }
    var viewing by remember { mutableStateOf<AgentClient.ChatMemory?>(null) }
    // The pass the runtime is running for this chat, read off the runtime's own list: a pass can
    // outlive this page or start from somewhere else.
    val runningPasses by MemoryRuntimeState.passes.collectAsState()
    val passTask = viewing?.let { open ->
        runningPasses[memoryChatKey(open.characterId, open.chatId)]
    }
    var detail by remember { mutableStateOf<AgentClient.MemoryDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<AgentClient.MemoryEntry?>(null) }
    var pendingSceneEdit by remember { mutableStateOf<AgentClient.MemoryScene?>(null) }
    // A stop the service has not acted on yet. The batch line it publishes keeps naming the call
    // it is in, so the page says "stopping" instead of repeating a batch the reader just cancelled.
    var stopping by remember { mutableStateOf(false) }

    LaunchedEffect(task, passTask) {
        if (task == null && passTask == null) stopping = false
    }

    // One stop, used by the menu item and by clearing. The pass runs on the service, so the island
    // has to be told separately that its claim is over: waiting for the request to return left
    // the running label on screen for as long as the model took, which reads as the stop being
    // ignored.
    fun stopRunning() {
        stopping = true
        val current = MemoryTaskState.running.value ?: return
        val characterId = current.scopeKey.substringBefore('/')
        val chatId = current.scopeKey.substringAfter('/', "")
        if (chatId.isNotEmpty()) {
            scope.launch {
                AgentClient.findPort()?.let { port ->
                    AgentClient.memoryStop(port, chatId, characterId)
                }
            }
        }
        MemoryTaskState.cancel()
    }
    var sceneSummaryDraft by remember { mutableStateOf("") }
    var sceneEventDraft by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    // Deletion is the only ending, and it cannot be undone.
    var confirmOrphans by remember { mutableStateOf(false) }
    // The run a reader pressed while the one-time note about progress was on screen. Null when
    // no note is pending.
    var progressNoteRun by remember { mutableStateOf<(() -> Unit)?>(null) }
    var confirmTakeover by remember { mutableStateOf(false) }
    var sourceTurns by remember { mutableStateOf<List<AgentClient.SourceTurn>?>(null) }
    var sourceLoading by remember { mutableStateOf(false) }
    // Two counters, not one: a detail refresh must not cancel a source read that is still on its
    // way, and the reverse. Each load remembers the number it started under and drops its answer
    // when the number has moved.
    var detailToken by remember { mutableStateOf(0) }
    var sourceToken by remember { mutableStateOf(0) }
    var graphOpen by remember { mutableStateOf(false) }
    var forgetOpen by remember { mutableStateOf(false) }
    var addOpen by remember { mutableStateOf(false) }
    var rebuildOpen by remember { mutableStateOf(false) }
    // How recall finds old turns: the local index or the paid semantic service. It is the one setting
    // with a download and a memory cost behind it, so it sits beside the budget rather than in a card.
    var embedding by remember { mutableStateOf(MemoryEmbeddingPreferences.load(ctx)) }
    var recall by remember { mutableStateOf<AgentClient.RecallStatus?>(null) }
    var retrievalOpen by remember { mutableStateOf(false) }

    // System back walks out one layer at a time: dialog, source turns, the graph, then the chat
    // list, and only then the extensions tab. Without this the key jumped from the middle of the
    // sea straight back to the tab, which read as the page losing its place.
    BackHandler {
        when {
            confirmClear -> confirmClear = false
            confirmTakeover -> confirmTakeover = false
            rebuildOpen -> rebuildOpen = false
            pendingDelete != null -> pendingDelete = null
            sourceTurns != null -> sourceTurns = null
            addOpen -> addOpen = false
            forgetOpen -> forgetOpen = false
            graphOpen -> graphOpen = false
            viewing != null -> viewing = null
            else -> onBack()
        }
    }

    fun refresh(silent: Boolean = false) {
        scope.launch {
            if (!silent) loading = true
            val port = AgentClient.findPort()
            if (port == null) {
                state = null
                stateFailure = MemoryReadFailure.NO_SERVICE
            } else {
                val read = withContext(Dispatchers.Default) { AgentClient.memoryState(port) }
                state = read
                // A port that answers and a read that still came back empty is an archive that did
                // not fit the window: worth another press, and not the same news as a stopped
                // service.
                stateFailure = if (read == null) MemoryReadFailure.TIMEOUT else MemoryReadFailure.NONE
            }
            // The open chat's row is re-bound to the snapshot the list draws. The detail page reads
            // several numbers straight off it — how many rows, which prompt version wrote them —
            // and a copy taken when the page opened keeps answering with what was true then: a
            // rebuild that has already finished would still read as one that has not started.
            val snapshot = state
            val open = viewing
            if (snapshot != null && open != null) {
                snapshot.chats
                    .firstOrNull { it.chatId == open.chatId && it.characterId == open.characterId }
                    ?.let { viewing = it }
            }
            // Beside the archive, so the two lines on the page agree about the same moment.
            recall = if (port == null) null else AgentClient.recallStatus(port)
            loading = false
        }
    }

    var warm by remember { mutableStateOf<AgentClient.WarmStatus?>(null) }
    var warmPending by remember { mutableStateOf(0) }
    var warmRunning by remember { mutableStateOf(false) }
    // The chat the queue is on and how far into it. A queue of five chats takes twenty minutes and
    // the running label alone is indistinguishable from a frozen screen.
    var warmTitle by remember { mutableStateOf("") }
    var warmFilled by remember { mutableStateOf(0) }
    var warmTotal by remember { mutableStateOf(0) }
    /**
     * True from the tap until the queue is seen running and then done. Without it the card
     * disappears the instant the last chat is queued — pending drops to zero, running has not been
     * observed yet — and the reader reads that as the tap having done nothing.
     */
    var warmStarting by remember { mutableStateOf(false) }

    /** The last recall check of this chat: how many quoted turns the search found again. */
    var probe by remember { mutableStateOf<AgentClient.ProbeResult?>(null) }
    var probing by remember { mutableStateOf(false) }
    /** The last question typed into the memory test, and what the excerpt search made of it. */
    var search by remember { mutableStateOf<AgentClient.MemorySearch?>(null) }
    var preview by remember { mutableStateOf<AgentClient.MemoryPreview?>(null) }
    var searching by remember { mutableStateOf(false) }

    /**
     * How much of this chat is vectorised.
     *
     * Kept out of the detail payload: the total is the number of sentences the chat would put in
     * the index, which is a scan of its own, and every open of the page would pay for it.
     */
    fun loadWarm(chat: AgentClient.ChatMemory) {
        scope.launch {
            val port = AgentClient.findPort() ?: return@launch
            warm = AgentClient.memoryWarmStatus(port, chat.chatId, chat.characterId)
        }
    }

    /**
     * How many chats have no vectors at all, and where the queue is.
     *
     * Answered by the core with one stat per chat, so it stays cheap enough to ask on every visit
     * and while a queue runs.
     */
    // Memory whose chat no longer exists cannot be read by anything, and a new chat saved under
    // the same name would inherit it. It is moved aside as soon as the page sees it, rather than
    // offered as a button the reader has to find and press; the move goes to the trash, because
    // a chat hidden from the list is not proof that its memory is unwanted.
    var orphanSweepAt by remember { mutableStateOf(0L) }
    LaunchedEffect(state?.orphanCount) {
        val count = state?.orphanCount ?: 0
        if (count <= 0) return@LaunchedEffect
        // One attempt a minute: a sweep that fails leaves the count in place, and retrying on
        // every state change would keep asking the service.
        if (System.currentTimeMillis() - orphanSweepAt < 60_000L) return@LaunchedEffect
        orphanSweepAt = System.currentTimeMillis()
        val port = AgentClient.findPort() ?: return@LaunchedEffect
        if (AgentClient.memoryCleanOrphans(port) != null) refresh(silent = true)
    }

    suspend fun refreshWarmOverview() {
        val port = AgentClient.findPort() ?: return
        val overview = AgentClient.memoryWarmOverview(port) ?: return
        warmPending = overview.pending
        warmRunning = overview.running
        warmTitle = overview.currentTitle
        warmFilled = overview.currentFilled
        warmTotal = overview.currentTotal
    }

    fun loadWarmOverview() {
        scope.launch { refreshWarmOverview() }
    }

    fun startSearch(chat: AgentClient.ChatMemory, query: String) {
        if (searching || query.isBlank()) return
        scope.launch {
            val port = AgentClient.findPort() ?: return@launch
            searching = true
            search = AgentClient.memorySearch(port, chat.chatId, chat.characterId, query)
            // The excerpt search answers "which passages"; the block answers "what the model will
            // actually read", entries and labels included. One press should show the second.
            preview = AgentClient.memoryPreview(port, chat.chatId, chat.characterId, query)
            searching = false
        }
    }

    fun startProbe(chat: AgentClient.ChatMemory) {
        if (probing) return
        scope.launch {
            val port = AgentClient.findPort() ?: return@launch
            probing = true
            probe = AgentClient.memoryProbe(port, chat.chatId, chat.characterId)
            probing = false
        }
    }

    fun startAllWarm() {
        scope.launch {
            // Every way this can end says something. Returning without a word — no port, a request
            // that never arrived — is what made the button read as doing nothing at all.
            val port = AgentClient.findPort()
            if (port == null) {
                AppToast.show(ctx, "记忆服务未就绪，稍后再试", Toast.LENGTH_SHORT)
                return@launch
            }
            warmStarting = true
            val queued = AgentClient.startMemoryWarmAll(port)
            AppToast.show(
                ctx,
                when {
                    queued == null -> "记忆服务没有响应"
                    queued > 0 -> "已排入 " + queued + " 个聊天，逐个建立"
                    else -> "没有需要建立的聊天"
                },
                Toast.LENGTH_SHORT,
            )
            refreshWarmOverview()
            // Follow the queue to its end. Nothing else tells this page the run finished: the
    // index is built in the background and the page would otherwise sit on the running label forever.
            var idle = 0
            while (isActive) {
                delay(2_000L)
                refreshWarmOverview()
                idle = if (warmRunning) 0 else idle + 1
                if (idle >= 2) break
            }
            warmStarting = false
            refreshWarmOverview()
        }
    }

    // The index queue is polled by MemoryRuntimeState; a finished batch would otherwise keep
    // reading as "one chat left" until something else refreshed the page. The counters below are
    // what the rows on this page already read, so the answer is mirrored into them as it arrives.
    val overview by MemoryRuntimeState.overview.collectAsState()
    LaunchedEffect(overview) {
        val current = overview ?: return@LaunchedEffect
        warmPending = current.pending
        warmRunning = current.running
        warmTitle = current.currentTitle
        warmFilled = current.currentFilled
        warmTotal = current.currentTotal
    }
    fun startWarm() {
        val chat = viewing ?: return
        scope.launch {
            val port = AgentClient.findPort() ?: return@launch
            // Rebuild recomputes the whole index; continue keeps the vectors that exist and
            // resumes from where the last run stopped.
            val settled = indexSettled(warm)
            val hadIndex = (warm?.filled ?: 0) > 0
            if (AgentClient.startMemoryWarm(port, chat.chatId, chat.characterId, force = settled)) {
                AppToast.show(
                    ctx,
                    when {
                        settled && hadIndex -> "已清空，正在重新建立"
                        hadIndex -> "继续建立，任务在后台进行"
                        else -> "开始建立索引，任务在后台进行"
                    },
                    Toast.LENGTH_SHORT,
                )
                loadWarm(chat)
                // No progress is pushed to this page. Without these reads the numbers stay at their pre-tap value
                // and the tap looks inert.
                repeat(8) {
                    delay(1_500L)
                    loadWarm(chat)
                }
            } else {
                AppToast.show(ctx, "无法开始：另一个聊天正在建立索引", Toast.LENGTH_LONG)
            }
        }
    }
    fun loadDetail(chat: AgentClient.ChatMemory, keepGraph: Boolean = false) {
        viewing = chat
        // The graph is a screen on top of this one; a reload that clears its rows closes it.
        if (!keepGraph) {
            detail = null
            detailFailure = MemoryReadFailure.NONE
            graphOpen = false
        }
        detailLoading = true
        // A late answer for another chat is dropped: `viewing` and `detail` must name the same chat.
        detailToken += 1
        loadWarm(chat)
        val token = detailToken
        scope.launch {
            val port = AgentClient.findPort()
            val loaded = if (port == null) {
                null
            } else {
                AgentClient.memoryDetail(port, chat.chatId, chat.characterId)
            }
            if (token != detailToken || viewing?.chatId != chat.chatId) return@launch
            detail = loaded
            detailFailure = when {
                loaded != null -> MemoryReadFailure.NONE
                port == null -> MemoryReadFailure.NO_SERVICE
                else -> MemoryReadFailure.TIMEOUT
            }
            detailLoading = false
        }
    }

    fun reloadDetail() {
        viewing?.let { loadDetail(it) }
    }

    /**
     * Starts a pass, or explains the counters first.
     *
     * A pass reads as much as fits in one dispatch and leaves the newest exchange for the next
     * message, so a run ending at 20 / 23 is the normal shape. The note is shown once per
     * install: it explains the numbers on every chat, not this chat's state.
     */
    fun startWithProgressNote(action: () -> Unit) {
        if (SettingsState.memoryProgressNotePending(ctx)) progressNoteRun = action else action()
    }

    fun startRebuild() {
        val chat = viewing ?: return
        scope.launch {
            val port = AgentClient.findPort() ?: return@launch
            val outcome = AgentClient.memoryRebuild(port, chat.chatId, chat.characterId)
            when {
                outcome == null ->
                    AppToast.show(ctx, "未收到回应，请稍后重试", Toast.LENGTH_LONG)
                outcome.started -> {
                    AppToast.show(ctx, "开始重新整理，任务在后台进行", Toast.LENGTH_SHORT)
                    loadDetail(chat)
                    refresh(silent = true)
                }
                // The runtime names the reason — an address it could not reach, a pass still
                // running. Replacing that with a guess about "no model" sent the reader looking
                // in the wrong place.
                outcome.detail.isNotBlank() ->
                    AppToast.show(ctx, outcome.detail, Toast.LENGTH_LONG)
                else ->
                    AppToast.show(ctx, "无法开始，请稍后重试", Toast.LENGTH_LONG)
            }
        }
    }

    /**
     * Turns one chat's memory off or on.
     *
     * Off means nothing about this chat is read or carried into a prompt; the archive stays on
     * disk and switching back on continues from the same watermark. The row is flipped before the
     * call returns so the switch does not sit in the old position while the request is in flight,
     * and the refresh afterwards is what makes the page agree with the file.
     */
    fun setDisabled(disabled: Boolean) {
        val chat = viewing ?: return
        viewing = chat.copy(disabled = disabled)
        scope.launch {
            val port = AgentClient.findPort()
            if (port == null) {
                viewing = chat
                AppToast.show(ctx, "记忆服务未运行", Toast.LENGTH_SHORT)
                return@launch
            }
            val applied = AgentClient.memorySetDisabled(port, chat.chatId, chat.characterId, disabled)
            if (applied == null) {
                viewing = chat
                AppToast.show(ctx, "记忆服务未返回结果", Toast.LENGTH_SHORT)
            } else {
                viewing = chat.copy(disabled = applied)
                AppToast.show(
                    ctx,
                    if (applied) "此聊天已停止使用记忆" else "此聊天已恢复使用记忆",
                    Toast.LENGTH_SHORT,
                )
                refresh(silent = true)
                reloadDetail()
            }
        }
    }

    /**
     * The turns behind a stored row. The floor numbers are already on screen; this is what makes
     * them checkable without leaving the page and scrolling the chat.
     */
    fun showSource(from: Int, to: Int) {
        val chat = viewing ?: return
        if (from < 0 || sourceLoading) return
        sourceToken += 1
        val token = sourceToken
        scope.launch {
            sourceLoading = true
            val port = AgentClient.findPort()
            val turns = if (port == null) {
                null
            } else {
                AgentClient.memorySources(port, chat.chatId, chat.characterId, from, to)
            }
            // A newer tap owns the flag and the answer.
            if (token != sourceToken) return@launch
            // The reader left this chat with the request still in flight: the turns are floors of
            // a chat that is no longer on screen, and the toast would name a failure that did not
            // happen. The flag still has to be cleared, or the next source tap is refused forever.
            if (viewing?.chatId != chat.chatId) {
                sourceLoading = false
                return@launch
            }
            sourceLoading = false
            if (turns.isNullOrEmpty()) {
                AppToast.show(ctx, "记忆服务未返回原文", Toast.LENGTH_SHORT)
            } else {
                sourceTurns = turns
            }
        }
    }

    /**
     * Starts one dispatch. The request itself blocks for as long as the model takes and carries no
     * progress, so the batch is read back from the state the engine writes while it waits.
     */
    fun run(chatId: String?, characterId: String, label: String) {
        // Said out loud: the button on this page is enabled, since the chat it belongs to is not
        // the one being read. Returning silently made it look broken.
        if (MemoryTaskState.busy) {
            AppToast.show(ctx, "另一个聊天正在整理，请待其结束后重试", Toast.LENGTH_LONG)
            return
        }
        // Every button that reaches this is already disabled in that case; the guard is here so a
        // future caller cannot spend a model call building an archive nothing will ever read.
        if (!enabled) {
            AppToast.show(ctx, "记忆已关闭，整理内容不再带入生成", Toast.LENGTH_LONG)
            return
        }
        // The service reads the switch per call now, so a mismatch here is a race of a second or
        // two, not a restart. Asking anyway gets a 409 the reader cannot act on.
        val live = state?.modelTakeover == true
        if (!live) {
            AppToast.show(
                ctx,
                if (takeover) {
                    "记忆服务尚未读取这次切换，请稍后重试"
                } else {
                    "整理需要调用模型：先开启「用模型整理」开关"
                },
                Toast.LENGTH_LONG,
            )
            return
        }
        MemoryTaskState.start(
            scopeKey = chatId
                ?.let { memoryChatKey(characterId, it) }
                ?: MemoryTaskState.ALL_CHATS,
            chatTitle = label,
        ) { onProgress ->
            val port = AgentClient.findPort()
            if (port == null) {
                MemoryTaskState.Finished(
                    chatId?.let { memoryChatKey(characterId, it) } ?: MemoryTaskState.ALL_CHATS,
                    label,
                    false,
                    "记忆服务没有在运行",
                )
            } else {
                val report = runMemoryDispatch(
                    port,
                    chatId,
                    characterId = characterId,
                    // Pressing the button is the reader deciding to spend a call now, wait or no
                    // wait; the scheduled dispatch is the one that must respect the cooldown.
                    force = true,
                    onProgress = onProgress,
                )
                val message = when {
                    report == null -> "整理没有开始"
                    report.refused.isNotEmpty() ->
                        refusalText(report.refused, report.refusedDetail)
                    report.failed > 0 -> "整理未完成：完成 ${report.processed} 个，${report.failed} 个没有成功"
                    // Said before the finished line: the batch was stepped over, so the run finished but
                    // part of the chat is not in the archive.
                    report.declinedFloors > 0 -> "$label 已整理完可整理的部分，有 ${report.declinedFloors} 条被跳过"
                    report.cuesFilled > 0 -> "$label 已整理完可整理的部分，补了 ${report.cuesFilled} 条检索线索"
                    report.processed == 0 && report.remaining == 0 -> "$label 没有可整理的新消息"
                    report.remaining > 0 -> "整理暂停，还剩 ${report.remaining} 条未整理；再次整理可继续"
                    else -> "$label 已整理完可整理的部分"
                }
                MemoryTaskState.Finished(
                    chatId?.let { memoryChatKey(characterId, it) } ?: MemoryTaskState.ALL_CHATS,
                    label,
                    report != null && report.failed == 0,
                    message,
                )
            }
        }
    }

    /**
     * Holds a row still, or lets it go. The detail is reloaded from the server rather than patched
     * in place: the same row may have been retired by a pass in the meantime, and showing the
     * local guess would be a promise the file does not keep.
     */
    fun pin(entry: AgentClient.MemoryEntry, pinned: Boolean) {
        val chat = viewing ?: return
        scope.launch {
            val port = AgentClient.findPort() ?: return@launch
            val ok = AgentClient.memoryPin(port, chat.chatId, chat.characterId, entry.id, pinned)
            AppToast.show(
                ctx,
                when {
                    !ok -> "改动没有成功"
                    pinned -> "已固定，不参与后续淘汰"
                    else -> "已取消固定"
                },
                Toast.LENGTH_SHORT,
            )
            if (ok) {
                loadDetail(chat)
                refresh(silent = true)
            }
        }
    }

    /**
     * Stores a sentence the reader wrote. The server refuses an empty one and answers with the
     * existing id for a sentence already in the archive, so the page has two things to say beyond
     * "stored" — and saying nothing at all would read as the archive ignoring the row.
     */
    fun addEntry(text: String, cues: List<String>) {
        val chat = viewing ?: return
        if (text.isBlank()) return
        scope.launch {
            val port = AgentClient.findPort() ?: return@launch
            val id = AgentClient.memoryAddEntry(port, chat.chatId, chat.characterId, text.trim(), cues)
            addOpen = false
            AppToast.show(
                ctx,
                if (id == null) "没有存进去" else "已添加，之后的生成会带上它",
                Toast.LENGTH_SHORT,
            )
            if (id != null) {
                loadDetail(chat)
                refresh(silent = true)
            }
        }
    }

    /** Takes the last change back, whatever it was. */
    fun undo() {
        val chat = viewing ?: return
        scope.launch {
            val port = AgentClient.findPort() ?: return@launch
            val undone = AgentClient.memoryUndo(port, chat.chatId, chat.characterId)
            AppToast.show(ctx, undoText(undone), Toast.LENGTH_LONG)
            loadDetail(chat)
            refresh(silent = true)
        }
    }

    fun forget(topic: String) {
        val chat = viewing ?: return
        forgetOpen = false
        scope.launch {
            val port = AgentClient.findPort() ?: return@launch
            val removed = AgentClient.memoryForget(port, chat.chatId, chat.characterId, topic)
            AppToast.show(
                ctx,
                if (removed == null) {
                    "没有记忆提到「$topic」，没有删除任何内容"
                } else {
                    "已忘掉「$topic」：删除 $removed 处，后续整理不会写入"
                },
                Toast.LENGTH_LONG,
            )
            loadDetail(chat)
            refresh(silent = true)
        }
    }

    LaunchedEffect(Unit) { refresh() }
    LaunchedEffect(Unit) { loadWarmOverview() }
    // A service that comes up while this page is open is the one case the first read cannot cover:
    // the reader arrived on a hint that said the service was down, and nothing short of leaving the
    // page would read the state again. Silent when the page already has rows to keep on screen.
    LaunchedEffect(Unit) {
        var wasRunning = NodeState.state.value == NodeState.State.RUNNING
        NodeState.state.collect { current ->
            val running = current == NodeState.State.RUNNING
            if (running && !wasRunning) refresh(silent = state != null)
            wasRunning = running
        }
    }
    // The retrieval question is about searching what is already stored, so it waits for a library
    // that has something in it: asked over an empty list it covered a page saying there is nothing
    // to search, and the answer had to be given before anything could be looked at.
    var retrievalAsked by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        val snapshot = state ?: return@LaunchedEffect
        if (retrievalAsked) return@LaunchedEffect
        retrievalAsked = true
        val hasMemory = snapshot.chats.any { it.pending > 0 || it.liveEntries > 0 }
        if (hasMemory && !MemoryEmbeddingPreferences.load(ctx).onboarded) retrievalOpen = true
    }

    // While the queue works, the count on this page is what tells the reader it is moving.
    LaunchedEffect(warmRunning) {
        while (warmRunning) {
            delay(3000)
            loadWarmOverview()
        }
    }
    // The index runs for minutes. The page follows it while it runs and stops asking the moment it
    // ends; a progress line that only moves when the page is reopened is the same as none.
    LaunchedEffect(warm?.running) {
        while (warm?.running == true) {
            delay(2000)
            val open = viewing ?: break
            val port = AgentClient.findPort() ?: break
            warm = AgentClient.memoryWarmStatus(port, open.chatId, open.characterId)
        }
    }

    // While a pass runs, the list and the open detail refresh on their own: the counts and the
    // batch line move with the pass, and a page that only updates after the run ends is the
    // reason it looked frozen.
    LaunchedEffect(busy) {
        while (busy) {
            delay(1500)
            refresh(silent = true)
            val open = viewing
            val port = AgentClient.findPort()
            if (open != null && port != null) {
                detail = AgentClient.memoryDetail(port, open.chatId, open.characterId)
            }
        }
    }

    LaunchedEffect(finished) {
        val done = finished ?: return@LaunchedEffect
        // A pass that ended while this page was closed has already been reported by the island;
        // replaying it here would read as a result that just arrived.
        if (System.currentTimeMillis() - done.at > 60_000L) {
            MemoryTaskState.clearFinished()
            return@LaunchedEffect
        }
        AppToast.show(ctx, done.text, Toast.LENGTH_LONG)
        MemoryTaskState.clearFinished()
        refresh()
        if (viewing != null) reloadDetail()
    }

    val viewer = viewing
    // A number measured on one chat says nothing about another: the card would keep the previous
    // result on screen until the reader pressed it again.
    LaunchedEffect(viewer?.chatId, viewer?.characterId) {
        probe = null
        search = null
    }
    val openDetail = detail
    if (viewer != null && graphOpen && openDetail != null) {
        val chatForMap = viewer
        MemoryGraphScreen(
            chat = chatForMap,
            detail = openDetail,
            onBack = { graphOpen = false },
            onSource = { from, to -> showSource(from, to) },
            loadFloor = { floor ->
                val port = AgentClient.findPort()
                port?.let { AgentClient.memorySources(it, chatForMap.chatId, chatForMap.characterId, floor, floor) }
            },
            onRebuilt = { viewing?.let { loadDetail(it, keepGraph = true) } },
        )
    } else if (viewer != null) {
        DetailPage(
            chat = viewer,
            detail = detail,
            loading = detailLoading,
            detailFailure = detailFailure,
            // The page only ever reads this chat again, so a retry is the same call its own
            // refresh makes.
            onRetryDetail = { reloadDetail() },
            // Only this chat's pass. A task running for another chat made this page's organise
            // menu claim the chat was being read, then answer nothing when pressed.
            running = task?.scopeKey == memoryChatKey(viewer.characterId, viewer.chatId) ||
                passTask != null,
            progressText = task
                ?.takeIf { it.scopeKey == memoryChatKey(viewer.characterId, viewer.chatId) }
                ?.detail,
            enabled = enabled && takeover,
            takeoverReady = state?.modelTakeover == true,
            takeover = takeover,
            onBack = { viewing = null },
            // The island names the chat it is consolidating; a generic label told the reader
            // nothing once they had left the page.
            onRun = { run(viewer.chatId, viewer.characterId, memoryChatTitle(viewer.chatId)) },
            onRewindSkipped = {
                scope.launch {
                    val port = AgentClient.findPort()
                    val from = port?.let {
                        AgentClient.memoryRewind(it, viewer.chatId, viewer.characterId)
                    }
                    if (from == null) {
                        AppToast.show(ctx, "没有可重读的楼层", Toast.LENGTH_SHORT)
                    } else {
                        run(viewer.chatId, viewer.characterId, memoryChatTitle(viewer.chatId))
                    }
                }
            },
            requestRun = { action -> startWithProgressNote(action) },
            onExplain = { AppToast.show(ctx, it, Toast.LENGTH_LONG) },
            // A pass started from anywhere — the task page, another screen, a previous launch of
            // the app — is still this chat's pass. A label driven only by this page's own button
            // would report nothing while another screen's pass is running.
            onDeleteEntry = { pendingDelete = it },
            onEditScene = { scene ->
                sceneSummaryDraft = scene.summary
                sceneEventDraft = scene.event
                pendingSceneEdit = scene
            },
            onPin = { entry, pinned -> pin(entry, pinned) },
            onAddEntry = { addOpen = true },
            onUndo = { undo() },
            onForget = { forgetOpen = true },
            onClear = { confirmClear = true },
            onStop = { stopRunning() },
            stopping = stopping,
            onSource = { from, to -> showSource(from, to) },
            onOpenGraph = { graphOpen = true },
            onToggleDisabled = { setDisabled(it) },
            embedding = embedding,
            warm = warm,
            onWarm = { startWarm() },
            probe = probe,
            probing = probing,
            onProbe = { startProbe(viewer) },
            search = search,
            preview = preview,
            searching = searching,
            onSearch = { startSearch(viewer, it) },
            currentPromptVersion = state?.promptVersion ?: 0,
            onRebuild = { rebuildOpen = true },
            request = state,
        )
    } else {
        ChatListPage(
            // Zero when vectors are off: a reader who chose words-only has nothing to build, and a
            // line counting what they are not using reads as a fault.
            warmPending = if (embedding.retrieval) warmPending else 0,
            warmRunning = warmRunning,
            warmTitle = warmTitle,
            warmFilled = warmFilled,
            warmTotal = warmTotal,
            warmStarting = warmStarting,
            onWarmAll = { startAllWarm() },
            // Counted from the rows the page already has: no extra request, and it is the same
            // number the detail page compares when it decides to offer the button.
            staleChats = state?.let { snapshot ->
                snapshot.chats.filter { it.staleAgainst(snapshot.promptVersion) }
            }.orEmpty(),
            state = state,
            loading = loading,
            stateFailure = stateFailure,
            onRetry = { refresh() },
            task = task,
            enabled = enabled,
            takeover = takeover,
            takeoverReady = state?.modelTakeover == true,
            onToggle = { on ->
                enabled = on
                SettingsState.setChatMemory(ctx, on)
            },
            onToggleTakeover = { on ->
                if (on && !takeover) {
                    confirmTakeover = true
                } else {
                    takeover = on
                    SettingsState.setMemoryAgentTakeover(ctx, on)
                    // The service reads the switch per call now, so what it reports is the truth
                    // about whether a pass can run; re-read it instead of trusting the tap.
                    refresh(silent = true)
                }
            },
            ghostEnabled = ghostEnabled,
            onToggleGhost = { on ->
                ghostEnabled = on
                SettingsState.setChatMemoryGhost(ctx, on)
            },
            autoThreshold = autoThreshold,
            onPickAutoThreshold = { floors ->
                autoThreshold = floors
                SettingsState.setChatMemoryPendingThreshold(ctx, floors)
            },
            memoryBudget = memoryBudget,
            onPickMemoryBudget = { chars ->
                memoryBudget = chars
                SettingsState.setChatMemoryBudget(ctx, chars)
            },
            onRunAll = { run(null, "", "全部") },
            requestRun = { action -> startWithProgressNote(action) },
            onOpen = { loadDetail(it) },
            onBack = onBack,
            embedding = embedding,
            recall = recall,
            onOpenRetrieval = { retrievalOpen = true },
            onCleanOrphans = { confirmOrphans = true },
        )
    }

    if (retrievalOpen) {
        RetrievalDialog(
            initial = embedding,
            firstRun = !embedding.onboarded,
            onDismiss = {
                retrievalOpen = false
                // Dismissing is an answer too: the reader has seen the three ways and chose to
                // keep the default, and the screen should not open again next time.
                if (!embedding.onboarded) {
                    val marked = embedding.copy(onboarded = true)
                    embedding = marked
                    MemoryEmbeddingPreferences.save(ctx, marked)
                }
            },
            // The model went from absent to present, so the card's line and the engine's probe
            // are both stale. Re-read rather than assume: the engine answers for the files it
            // can see, and it also has to clear its failed-probe window before the next
            // generation is allowed to send a batch.
            onModelInstalled = {
                scope.launch {
                    val port = AgentClient.findPort()
                    recall = if (port == null) null else AgentClient.recallStatus(port)
                }
            },
            onSave = { config ->
                val switchedOn = config.retrieval && !embedding.retrieval
                val saved = config.copy(onboarded = true)
                embedding = saved
                retrievalOpen = false
                MemoryEmbeddingPreferences.save(ctx, saved)
                // The bundled model is warmed once at launch, and only when the switch was already
                // on. Turning vectors on later in the session misses that pass, and the model then
                // sits at "not-loaded" until the next start — which reads as a fault on the very
                // screen that just asked for it. Load it here, then read the status back rather
                // than assume: the engine answers for the file it just got, and a mapping that
                // failed to reach it must not be shown as applied.
                val needsLocalModel = config.retrieval && config.endpoint.isBlank()
                scope.launch {
                    if (needsLocalModel) {
                        withContext(Dispatchers.IO) { MemoryEmbedding.prepare(ctx) }
                    }
                    val port = AgentClient.findPort()
                    recall = if (port == null) null else AgentClient.recallStatus(port)
                    // Turning the switch on only loads the model. The index it needs is built by a
                    // separate pass, and until now that pass only ran from a button on the list
                    // page — so a reader who flipped this switch saw "on" and a search that kept
                    // using words. Queue it here, where the decision was made.
                    if (switchedOn && port != null) {
                        val queued = AgentClient.startMemoryWarmAll(port) ?: 0
                        if (queued > 0) {
                            AppToast.show(
                                ctx,
                                "已在后台为 $queued 个聊天建立索引，先能查最近的部分",
                                Toast.LENGTH_SHORT,
                            )
                        }
                    }
                }
            },
        )
    }

    if (confirmTakeover) {
        ConfirmDialog(
            title = "开启模型整理？",
            message = "整理会调用核心已配置的模型生成摘要、条目与场景；" +
                "每次整理至少一次调用，产生费用。关闭时只按原文归类。",
            confirmText = "开启",
            onConfirm = {
                confirmTakeover = false
                takeover = true
                SettingsState.setMemoryAgentTakeover(ctx, true)
                // The service reads the switch per call, so the very next state it reports is the
                // truth about whether a pass can run. Without this the page kept the state it had
                // loaded before the switch, and the run button stayed grey next to a green switch.
                refresh(silent = true)
                AppToast.show(ctx, "已开启：整理会调用模型，产生费用", Toast.LENGTH_LONG)
            },
            onDismiss = { confirmTakeover = false },
        )
    }

    pendingSceneEdit?.let { scene ->
        AppAlertDialog(
            shape = AppPanelShape,
            onDismissRequest = { pendingSceneEdit = null },
            title = { Text("第 ${scene.from + 1}–${scene.to + 1} 层") },
            text = {
                Column {
                    Text(
                        "这一段不再原样发送，模型读到的是下面这段。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    OutlinedTextField(
                        value = sceneSummaryDraft,
                        onValueChange = { sceneSummaryDraft = it },
                        label = { Text("摘要") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    OutlinedTextField(
                        value = sceneEventDraft,
                        onValueChange = { sceneEventDraft = it },
                        label = { Text("变化") },
                        minLines = 1,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = scene
                        val chat = viewing
                        pendingSceneEdit = null
                        if (chat == null || target.id.isBlank()) return@TextButton
                        scope.launch {
                            val port = AgentClient.findPort()
                            val ok = port != null && withContext(Dispatchers.IO) {
                                AgentClient.editMemoryScene(
                                    port = port,
                                    chatId = chat.chatId,
                                    characterId = chat.characterId,
                                    id = target.id,
                                    summary = sceneSummaryDraft,
                                    event = sceneEventDraft,
                                    quote = target.quote,
                                )
                            }
                            AppToast.show(ctx, if (ok) "已保存" else "保存失败", Toast.LENGTH_SHORT)
                            if (ok) loadDetail(chat, keepGraph = true)
                        }
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { pendingSceneEdit = null }) { Text("取消") }
            },
        )
    }

    pendingDelete?.let { entry ->
        ConfirmDialog(
            title = "删除这条记忆",
            message = "只删除这一条，其余条目保留。这一步记在详情页的「最近的改动」里，可以撤销。",
            confirmText = "删除",
            onConfirm = {
                pendingDelete = null
                val chat = viewing ?: return@ConfirmDialog
                scope.launch {
                    val port = AgentClient.findPort()
                    val ok = port != null && AgentClient.memoryDeleteEntry(port, chat.chatId, chat.characterId, entry.id)
                    AppToast.show(ctx, if (ok) "已删除" else "删除失败", Toast.LENGTH_SHORT)
                    if (ok) {
                        reloadDetail()
                        refresh()
                    }
                }
            },
            onDismiss = { pendingDelete = null },
        )
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "清空这个聊天的记忆",
            message = "删除全部摘要与条目，聊天记录保留。\n\n" +
                "之后整理会重新读取聊天记录并重建记忆。若只需要排除某个话题，" +
                "使用「忘掉一个话题」。",
            confirmText = "清空",
            destructive = true,
            onConfirm = {
                confirmClear = false
                val chat = viewing ?: return@ConfirmDialog
                scope.launch {
                    val port = AgentClient.findPort()
                    val runningHere = task?.scopeKey == memoryChatKey(chat.characterId, chat.chatId)
                    // Stop before clearing: the pass is filling the archive this call empties, and
                    // its result would be discarded anyway. The island is cleared here rather than
                    // when the request returns, so the running label cannot outlive the archive it
                    // described.
                    if (runningHere) stopRunning()
                    val ok = port != null && AgentClient.memoryClearChat(port, chat.chatId, chat.characterId)
                    AppToast.show(
                        ctx,
                        when {
                            !ok -> "清空失败"
                            runningHere -> "已清空；正在进行的整理会在这一步结束后停下"
                            else -> "已清空"
                        },
                        Toast.LENGTH_SHORT,
                    )
                    if (ok) {
                        reloadDetail()
                        refresh()
                    }
                }
            },
            onDismiss = { confirmClear = false },
        )
    }

    if (rebuildOpen) {
        ConfirmDialog(
            title = "重新整理这个聊天",
            // The price differs by an order of magnitude between the two modes, so the sentence
            // says which one this press will run: the rows the current rules already wrote are
            // kept, and only the head before them is read again.
            message = run {
                val from = detail?.rebuildFrom ?: 0
                val kept = detail?.currentRows ?: 0
                val layers = viewing?.messageCount ?: 0
                if (from > 0) {
                    "将删除前 $from 层中由模型生成的摘要、条目、场景和关系，并从第 1 层重读到第 $from 层。" +
                        "第 ${from + 1} 层之后的 $kept 条记忆保留。\n\n" +
                        "手写记忆、固定记忆和已忘掉的话题不受影响。\n" +
                        "费用约为整本重读的 ${(from * 100 / layers.coerceAtLeast(1))}%。"
                } else {
                    "将删除由模型生成的摘要、条目、场景和关系，再从第 1 层重读整个聊天并重新整理" +
                        "（共 $layers 层）。\n\n" +
                        "手写记忆、固定记忆和已忘掉的话题保留。重建完成前，这部分记忆为空。\n\n" +
                        "费用与首次整理相同。若只有少量新消息，使用菜单中的「整理」从上次位置继续。"
                }
            },
            confirmText = "重新整理",
            onConfirm = {
                rebuildOpen = false
                startRebuild()
            },
            onDismiss = { rebuildOpen = false },
        )
    }

    progressNoteRun?.let { run ->
        ConfirmDialog(
            title = "整理进度说明",
            // The sentence names the number the list actually shows, so a reader who wonders why a
            // chat is not finished has somewhere to look.
            message = "聊天末尾的两层留待有新消息时整理。每次运行按字数与调用次数分批，" +
                "列表里的「还差 N 层」就是还没读的部分，下次从停下的位置接着读。",
            confirmText = "知道了",
            dismissText = null,
            onConfirm = {
                SettingsState.markMemoryProgressNoteShown(ctx)
                progressNoteRun = null
                run()
            },
            onDismiss = {
                // Dismissing counts as read: the note explains a number, it is not a step the
                // reader has to accept before the pass may run.
                SettingsState.markMemoryProgressNoteShown(ctx)
                progressNoteRun = null
            },
        )
    }

    if (confirmOrphans) {
        ConfirmDialog(
            title = "删除已删除聊天的记忆",
            message = "${state?.orphanCount ?: 0} 份记忆对应的聊天已删除，内容无法再读取；" +
                "同名的聊天会继承这些记忆。\n\n删除后无法恢复。",
            confirmText = "永久删除",
            onConfirm = {
                confirmOrphans = false
                scope.launch {
                    val port = AgentClient.findPort()
                    val result = if (port != null) AgentClient.memoryCleanOrphans(port, purge = true) else null
                    val removed = result?.first
                    AppToast.show(
                        ctx,
                        when {
                            removed == null -> "清理没有完成"
                            removed == 0 -> "没有需要清理的"
                            else -> "已永久删除 $removed 个文件"
                        },
                        Toast.LENGTH_SHORT,
                    )
                    if (removed != null) refresh()
                }
            },
            onDismiss = { confirmOrphans = false },
        )
    }

    if (addOpen) {
        AddEntryDialog(
            onDismiss = { addOpen = false },
            onConfirm = { text, cues -> addEntry(text, cues) },
        )
    }

    if (forgetOpen) {
        ForgetDialog(
            forgotten = detail?.forgotten.orEmpty(),
            onDismiss = { forgetOpen = false },
            onConfirm = { topic -> forget(topic) },
        )
    }

    sourceTurns?.let { turns ->
        SourceDialog(turns = turns, onDismiss = { sourceTurns = null })
    }
}
/**
 * What this page is asking the reader to do, in one card.
 *
 * Two cards stacked here read as one broken card: their corner radii land a few dp apart while the
 * gap between them is tighter than the gap to every other card, so the eye sees a dent rather than
 * two separate things. One surface, one radius, a rule between the halves.
 */
@Composable
internal fun MemoryTodoCard(
    staleCount: Int,
    warmPending: Int,
    warmRunning: Boolean,
    warmStarting: Boolean,
    warmTitle: String,
    filled: Int,
    total: Int,
    onWarmAll: () -> Unit,
    onOpenStale: () -> Unit,
) {
    val showWarm = warmPending > 0 || warmRunning || warmStarting
    val percent = if (total > 0) filled * 100 / total else 0
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            if (staleCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppRadius.sm))
                        .rowPressable(onClick = onOpenStale)
                        .padding(vertical = AppSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            staleCount.toString() + " 个聊天的记忆是早前整理的",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            // No version numbers here: the reader never saw a prompt, so the only
                            // thing worth saying is what changes if they act, and what it costs.
                            "只整理新增消息。" +
                                if (staleCount == 1) "进入该聊天可重新整理。"
                                else "选择一条查看。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(AppDimens.iconSm),
                    )
                }
            }
            if (staleCount > 0 && showWarm) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AppSpacing.sm),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            }
            if (showWarm) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            when {
                                warmRunning && total > 0 ->
                                    "正在建立 " + warmTitle + "：" + filled + " / " + total + " 句"
                                warmRunning && warmTitle.isNotBlank() -> "正在建立 " + warmTitle + "…"
                                warmRunning || warmStarting -> "正在建立…"
                                else -> warmPending.toString() + " 个聊天尚未建立检索索引"
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            if (warmRunning || warmStarting) "建立任务在后台继续。"
                            else "建立后可按意思匹配；未建立时按字面匹配。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(AppSpacing.sm))
                    InlineTextAction(
                        // The bar is the thing being watched, so the running state carries the
                        // number itself rather than the word "working".
                        text = when {
                            warmRunning && total > 0 -> percent.toString() + "%"
                            warmRunning || warmStarting -> "建立中…"
                            else -> "全部建立"
                        },
                        enabled = !warmRunning && !warmStarting,
                        onClick = onWarmAll,
                    )
                }
            }
        }
    }
}
/** The three questions this screen answers: what it remembers, what it holds true, is it working. */
internal enum class MemoryPane(val label: String) {
    Memory("记忆"),
    Context("上下文"),
    Diagnosis("诊断"),
}
/**
 * The numbers in one line, and the three panes under them.
 *
 * Three numbers and three words, in place of the four cards that each explained one of them.
 */
@Composable
internal fun MemoryPaneHeader(
    detail: AgentClient.MemoryDetail,
    pending: Int,
    /** Floors the model stepped over. On the detail page they come from the row, not the detail. */
    skipped: Int,
    selected: MemoryPane,
    onSelect: (MemoryPane) -> Unit,
) {
    // Opaque page colour behind the whole strip, not just behind each tab: the three boxes are
    // drawn with four points between them, and with a transparent band the rows scrolling up showed
    // through those gaps — the page looked like it was cutting into its own header.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = AppSpacing.lg)
            .padding(bottom = AppSpacing.xs),
    ) {
        // The one line that states how far the archive has got. Which parts of it are news gets a
        // colour: work waiting is the accent, work the model stepped over is the warning tone, and
        // the rest is the plain count. One grey sentence made all three read the same.
        val colours = LocalAppColors.current
        Text(
            buildAnnotatedString {
                val plain = SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)
                val waiting = SpanStyle(color = colours.accent)
                val stepped = SpanStyle(color = colours.warning)
                fun part(text: String, style: SpanStyle = plain) {
                    withStyle(style) { append(text) }
                }
                part("${detail.messageCount} 层")
                if (detail.lastIndex < 0) {
                    part("，还没开始记")
                } else {
                    // A chat the reader shortened keeps its old watermark until something rewinds
                    // it; counting from that watermark reported more floors organised than the
                    // chat has, which reads as a bug in the archive rather than a stale number.
                    part("，记到第 ${minOf(detail.lastIndex + 1, detail.messageCount)} 层")
                }
                if (pending > 0) part("，还差 $pending 层", waiting)
                // The last exchange is held back on purpose, and the count above already leaves it
                // out: naming it separately put a second number next to the first, and the pair
                // read as two different kinds of unfinished work.
                if (skipped > 0) {
                    part("，$skipped 层被跳过", stepped)
                }
            },
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(AppSpacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            MemoryPane.values().forEach { pane ->
                val active = pane == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(AppCardShape)
                        .background(
                            if (active) {
                                LocalAppColors.current.accentWash
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                        )
                        .clickable { onSelect(pane) }
                        .padding(vertical = AppSpacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        pane.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) {
                            LocalAppColors.current.accent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}
