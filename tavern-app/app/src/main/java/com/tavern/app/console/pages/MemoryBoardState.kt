package com.tavern.app.console.pages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tavern.app.console.AgentClient
import com.tavern.app.console.memoryChatKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/**
 * The task records the memory task page shows, gathered by asking the runtime.
 *
 * A poll kept inside the page dies with the screen, so a reader who came back started from an
 * empty board. The loop lives here: a collector starts it, leaving stops it, and what the page
 * reads is state either way.
 */
object MemoryBoardState {

    private const val POLL_MS = 1_200L

    // Returning to the page inside this window keeps the running poll instead of starting a second
    // one from scratch; past it the poll is gone, which is what leaving is supposed to mean.
    private const val IDLE_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _tasks = MutableStateFlow<List<AgentClient.MemoryTask>?>(null)

    /**
     * One record per job the page has watched, keyed by job id.
     *
     * Kept per job rather than per chat: a rebuild whose pass is running while an index build
     * follows it is two jobs, and one shared buffer would interleave them.
     */
    internal val logs = mutableStateMapOf<String, TaskLog>()

    /**
     * Every memory job in flight, or null until the first answer arrives.
     *
     * Collecting this flow is what runs the poll; the records in [logs] are written on the way,
     * including the closing line of a job that has just ended.
     */
    val tasks: StateFlow<List<AgentClient.MemoryTask>?> = flow {
        var tick = 0
        while (true) {
            poll(tick)
            tick += 1
            emit(_tasks.value)
            delay(POLL_MS)
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(IDLE_MS), null)

    private suspend fun poll(tick: Int) {
        val port = AgentClient.findPort()
        val fresh = port?.let { AgentClient.memoryTasks(it) }
        if (fresh == null) {
            // Only a service that is gone means nothing is running. One that is up but did
            // not answer — a pass and a generation share its process — is silence, and
            // clearing the page on it took a running task off the screen mid-pass.
            if (port == null) withContext(Dispatchers.Main.immediate) { _tasks.value = emptyList() }
            return
        }
        // Snapshot state and the plain lists inside each TaskLog are read by composition on the
        // main thread, so every write to them stays here; only the network calls run on IO.
        val ended = withContext(Dispatchers.Main.immediate) {
            _tasks.value = fresh
            val live = fresh.map { it.id() }.toSet()
            // The card keeps following the pass after a stop is asked for: the runtime writes
            // one closing batch while it winds down, and a card frozen at the press showed a
            // count that never moved again — which reads as a press that was ignored.
            fresh.forEach { observe(logs, it) }
            // Collected rather than corrected inside the loop: the map's forEach cannot suspend,
            // and a pass that has just ended is exactly the moment its closing line has to be
            // checked.
            val finished = mutableListOf<TaskLog>()
            logs.forEach { (id, log) ->
                if (id !in live && log.running) {
                    log.finish()
                    finished.add(log)
                }
            }
            finished
        }
        // An index build counts sentences; a pass counts floors. Asking both for the
        // sentence total made a finished pass end on the reader's last sighting of it —
        // 90 of 99 while the archive had already reached 96 — because the closing poll
        // only ever saw the number before the final batch was written.
        val conclusions = ended.map { log ->
            val counts = if (log.kind == "index") {
                AgentClient.memoryWarmStatus(port, log.chatId, log.characterId)
                    ?.takeIf { it.total > 0 }?.let { it.filled to it.total }
            } else {
                AgentClient.memoryDetail(port, log.chatId, log.characterId)
                    ?.takeIf { it.messageCount > 0 }?.let { it.lastIndex + 1 to it.messageCount }
            }
            log to counts
        }
        if (conclusions.isNotEmpty()) {
            withContext(Dispatchers.Main.immediate) {
                conclusions.forEach { (log, counts) ->
                    if (counts != null) log.conclude(counts.first, counts.second)
                    else log.concludeLocal()
                }
            }
        }
        // Every sixth tick, ask the archive what it actually holds for the index records
        // this page has finished watching. One of them read 6240 / 6629 while the file on
        // disk had all 6629: the pass behind that log had done all it could, and the rest
        // was filled in later by a pass this page never saw. Left alone the card keeps
        // claiming work is missing, and the button in front of it does nothing when pressed.
        if (tick % 6 == 0) {
            val watched = withContext(Dispatchers.Main.immediate) {
                logs.values.filter { it.kind == "index" && !it.running && it.chatId.isNotBlank() }
            }
            val updates = watched.map { log ->
                log to AgentClient.memoryWarmStatus(port, log.chatId, log.characterId)
            }
            withContext(Dispatchers.Main.immediate) {
                updates.forEach { (log, now) ->
                    if (now != null && now.total > 0) log.applyRemote(now.filled, now.total)
                }
            }
        }
    }
}

/**
 * What this page has watched one job do.
 *
 * Kept per job rather than per chat: two jobs on the same chat — a rebuild whose pass is running
 * while an index build follows it — are two different things to watch, and one shared buffer would
 * interleave them.
 */
internal class TaskLog(
    val command: String,
    val headline: String,
    // Kept so the row can offer the same button the chat's own page does. The closing line points
    // at a button that lives one screen away, behind two taps this page never mentions.
    val chatId: String = "",
    val characterId: String = "",
    val kind: String = "",
) {
    val lines = mutableListOf<String>()
    var status by mutableStateOf("")
    var running by mutableStateOf(true)
    var fraction by mutableStateOf<Float?>(null)
    private var batch = -1
    private var decile = -1
    private var lastBatchDone = -1
    private var finished = false
    private var lastDone = 0
    private var lastTotal = 0

    /**
     * Whether this job can be picked up again from where it stopped.
     *
     * Only an index build has a resumable shape: it counts sentences and keeps what it wrote.
     * A finished pass with sentences left is exactly the state the closing line describes, and
     * offering the button here is what makes that line true.
     */
    val canContinue: Boolean
        get() = kind == "index" && !running && lastTotal > 0 && lastDone < lastTotal

    /**
     * Whether a pass can be asked to read the chat again.
     *
     * A pass writes rows or it does not; there is no half-written batch to pick up, so the way
     * on is to start over from the first floor. The runtime checks that the model answers before
     * it rewinds anything, so this button cannot leave the reader with an emptied archive.
     */
    val canRebuild: Boolean
        get() = kind == "rebuild" && !running && lastTotal > 0 && lastDone < lastTotal

    fun update(task: AgentClient.MemoryTask) {
        // A job in this list is a job that is running. The same chat can be started again after a
        // pass ends — that is what the continue action does — and the new pass reuses this buffer by id. Left
        // marked as finished it kept its old lines, wrote no new progress, and the button looked
        // like it did nothing at all.
        if (finished) {
            finished = false
            lines.clear()
            batch = -1
            decile = -1
            lastBatchDone = -1
        }
        running = true
        status = task.statusText()
        lastDone = task.done
        lastTotal = task.total
        fraction = if (task.total > 0) task.done.toFloat() / task.total.toFloat() else null
        if (task.batch != batch) {
            batch = task.batch
            lines.add(task.batchLine())
        }
        // An index build reports no batches: its only moving number is how many sentences are
        // done, and a log that never grows reads as a log that has stopped. One line per tenth is
        // enough to show it is alive without turning the pane into a counter.
        if (task.kind == "index" && task.total > 0) {
            val step = task.done * 10 / task.total
            if (step > decile) {
                decile = step
                lines.add("已算 " + task.done + " 句（" + step * 10 + "%）")
            }
        }
        // The same treatment for a pass that has not reached its first window yet: it reports how
        // many floors it has read but no range, so the pane sat on the start label for minutes while the bar
        // underneath moved. A range, once it exists, is the better line and takes over.
        if (task.kind != "index" && task.kind != "index-batch" && task.total > 0 && task.to < 0) {
            val step = task.done * 10 / task.total
            if (step > decile) {
                decile = step
                lines.add("已整理 " + task.done + " / " + task.total + " 层（" + step * 10 + "%）")
            }
        }
        // The batch row is the one that survives when a chat finishes, so its own progress has to
        // be written here rather than left to the per-chat rows that disappear with each handover.
        if (task.kind == "index-batch" && task.done != lastBatchDone) {
            lastBatchDone = task.done
            lines.add("已完成 " + task.done + " / " + task.total + " 个聊天")
        }
    }

    /**
     * Writes the ending, once, from whatever number is true at that moment.
     *
     * Every path ends here — the local count when a probe fails, the archive's count when it
     * answers — so the card is told one verdict instead of being told one and then corrected.
     */
    fun conclude(filled: Int, total: Int) {
        if (finished) return
        finished = true
        running = false
        lastDone = filled
        lastTotal = total
        fraction = if (total > 0) filled.toFloat() / total.toFloat() else null
        // The placeholder this record carried while it was being checked is withdrawn.
        if (lines.isNotEmpty() && lines.last().startsWith("—— 本批结束")) lines.removeAt(lines.lastIndex)
        val left = maxOf(0, total - filled)
        // Two jobs, two vocabularies. An index build counts sentences and keeps what it wrote; a
        // pass reads floors and writes rows. The page called both of them sentences and told the
        // reader to press the continue action after a pass, where that button does not exist and could not
        // work: a pass that wrote nothing has nothing to continue from.
        val indexing = kind == "index"
        val unit = if (indexing) "句" else "层"
        // Counted in lines, not in percent: a short chat missing three is normal, a long one
        // missing a hundred is not, even though that is the smaller share.
        val tolerance = maxOf(5, minOf(20, total / 50))
        when {
            left <= 0 -> {
                status = "已结束"
                lines.add(
                    if (indexing) "—— 全部建立完成：$filled / $total $unit ——"
                    else "—— 全部整理完成：$filled / $total $unit ——"
                )
            }
            left <= tolerance && indexing -> {
                status = "结束，$filled / $total $unit"
                lines.add("—— 结束：$filled / $total $unit ——")
                lines.add("  未建立的 $left 句无法计算向量：片段过短，或与上下文没有可比语义，重试结果相同。")
            }
            else -> {
                // One pass is bounded by time and rounds, so ending short is the normal shape of a
        // long chat, not a fault. Calling it abnormal in every row made a page of ordinary
                // batches read as a page of failures.
                status = "结束，$filled / $total $unit"
                lines.add("—— 结束：$filled / $total $unit ——")
                lines.add(
                    if (indexing) "  本批结束时还剩 $left 句未建立。点「继续建立」会接着建立剩下的部分。"
                    // Why it stopped, and what the next tap does. The old line described the run
                    // instead of the reason and pointed at a rewind that costs a second full pass.
                    // A tail of one or two floors is the newest exchange, which no pass reads until
                    // the chat moves on: promising to continue from there would be a false start.
                    else if (left <= 4) "  这次整理到第 $filled 层停下了。剩下的 $left 层是最近一轮对话，" +
                        "等新消息一起整理。"
                    else "  这次整理到第 $filled 层停下了，还有 $left 层没有整理。"
                )
            }
        }
    }

    /** The ending from what this record already knows, for when the archive cannot be asked. */
    fun concludeLocal() = conclude(lastDone, lastTotal)

    /**
     * Takes the archive's own count when it disagrees with this record.
     *
     * Only a finished record is corrected: a running pass reports its own numbers every tick, and
     * overwriting those with a probe taken between polls would make the bar jump backwards.
     */
    fun applyRemote(filled: Int, total: Int) {
        if (running) return
        if (finished && filled == lastDone && total == lastTotal) return
        if (!finished || filled > lastDone) {
            finished = false
            conclude(filled, total)
        }
    }

    fun finish() {
        if (finished) return
        running = false
        // An index build's last reported number can be behind the archive — the pass reports what
        // it managed, the file holds what was actually written, and a later pass can fill the rest.
        // Printing a leftover count here and retracting it a moment later showed the reader a verdict
        // followed by a correction; this record waits for the answer instead.
        if (kind == "index" && chatId.isNotBlank()) {
            status = "正在核对结果…"
            lines.add("—— 本批结束，正在核对 ——")
            return
        }
        conclude(lastDone, lastTotal)
    }

}

// The character belongs in the key: two characters can hold chats with the same name, and one
// character's pass must not overwrite or end the other's record.
internal fun AgentClient.MemoryTask.id(): String = kind + "/" + memoryChatKey(characterId, chatId)

private fun AgentClient.MemoryTask.commandText(): String = when (kind) {
    "rebuild" -> "memory --rebuild"
    "index" -> "memory --index"
    "index-batch" -> "memory --index --all"
    else -> "memory --organize"
}

/** The chat is the only thing that says which job this is; the verb says what it is doing. */
private fun AgentClient.MemoryTask.headlineText(): String {
    val verb = when (kind) {
        "rebuild" -> "重新整理"
        "index" -> "建立索引"
        "index-batch" -> "全部建立索引"
        else -> "整理"
    }
    return verb + "，" + memoryChatTitle(chatId)
}

private fun AgentClient.MemoryTask.statusText(): String = when {
    kind == "index" -> "已算 $done / $total 句"
    kind == "index-batch" -> "已完成 $done / $total 个聊天"
    from >= 0 && to >= 0 -> "第 $batch 批，第 ${from + 1}–${to + 1} 层"
    // A rebuild reaches the first range only after its first batch: until then it reports a
        // growing count and no window at all, and the line that stays on the starting label while the bar under
    // it fills reads as a page that has stopped updating.
    total > 0 -> "已整理 $done / $total 层"
    else -> "准备中"
}

private fun AgentClient.MemoryTask.batchLine(): String = when {
    kind == "index" -> "索引：$total 句待算"
    kind == "index-batch" -> "全部：$total 个聊天"
    from >= 0 && to >= 0 -> "第 $batch 批  第 ${from + 1}–${to + 1} 层（$count 条）"
    else -> "开始"
}

private fun observe(logs: MutableMap<String, TaskLog>, task: AgentClient.MemoryTask) {
    val id = task.id()
    val log = logs.getOrPut(id) {
        TaskLog(
            command = task.commandText() + " " + memoryChatTitle(task.chatId),
            headline = task.headlineText(),
            chatId = task.chatId,
            characterId = task.characterId,
            kind = task.kind,
        )
    }
    log.update(task)
}

