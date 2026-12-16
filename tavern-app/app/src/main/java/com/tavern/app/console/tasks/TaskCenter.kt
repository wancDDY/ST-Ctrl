package com.tavern.app.console.tasks

import com.tavern.app.backup.BackupState
import com.tavern.app.console.AgentClient
import com.tavern.app.console.AgentClient.MemoryTask
import com.tavern.app.console.ConsoleTask
import com.tavern.app.console.ConsoleViewModel
import com.tavern.app.console.MemoryScanState
import com.tavern.app.console.MemoryTaskState
import com.tavern.app.console.components.CompletionNotice
import com.tavern.app.console.pages.ExtensionInstall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Everything the task island shows, held outside any screen.
 *
 * Two kinds of work reach the island from here, and no screen builds the list itself any more:
 * operations this app runs (a backup, a restore, an extension install, a memory scan, the pass
 * the scheduler sent) register through the state objects they already publish, and work the
 * runtime reports — a rebuild, an index build, a pass started elsewhere — arrives through the
 * poll below. [active] is that one list, in priority order; [notice] is the line that follows an
 * operation out of it.
 *
 * Polling the runtime belongs here rather than to a screen: a rebuild or an index build keeps
 * running after the console is left behind, and a loop owned by that screen would stop reporting
 * it at exactly the moment the work outlives it.
 *
 * One poll covers every kind the runtime reports, which is why this is a single source rather
 * than one per feature: a pass, a rebuild and an index build all arrive through the same call.
 */
object TaskCenter {
    /** How often the runtime is asked. A pass is minutes long; three seconds is close enough. */
    private const val POLL_MS = 3_000L

    /**
     * How many answers in a row the service may miss before the port is looked up again.
     *
     * A restart moves the port, and the old one stops answering for good. One silent answer is
     * just the service being busy — a pass and a generation share the same process — so the port
     * is kept until the silence has lasted a few polls.
     */
    private const val SILENT_POLLS_BEFORE_RELOOKUP = 3

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _tasks = MutableStateFlow<List<MemoryTask>>(emptyList())
    val tasks: StateFlow<List<MemoryTask>> = _tasks

    private var loop: Job? = null

    /**
     * Starts the loop, or does nothing when it already runs.
     *
     * The port is resolved by the loop rather than passed in: the console reports RUNNING as soon
     * as the main server binds, which is before the memory listener inside the same process is
     * answering. A lookup made once at that moment found nothing and the island stayed empty for
     * the rest of the session, because the caller only re-runs when the node state changes.
     */
    fun watch() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            var silent = 0
            while (isActive) {
                val port = watchedPort.takeIf { it > 0 } ?: AgentClient.findPort()
                if (port == null) {
                    // Not answering yet. Nothing to report, and the next tick asks again.
                    delay(POLL_MS)
                    continue
                }
                watchedPort = port
                val answer = AgentClient.memoryTasks(port)
                // The request is a blocking call, so a stop that lands while it is out cancels the
                // loop but not the read. Writing the answer afterwards put a list back on the
                // island that [stop] had just cleared.
                if (!isActive) return@launch
                if (answer != null) {
                    silent = 0
                    _tasks.value = answer
                } else {
                    // Silence is not an answer. Replacing the list here is what made a running
                    // pass vanish from the island: one slow poll — the service reading a chat or
                    // writing an archive — cleared a task that was still going. The last list
                    // stands until the service says otherwise, or [stop] says the service is gone.
                    silent += 1
                    if (silent >= SILENT_POLLS_BEFORE_RELOOKUP) {
                        silent = 0
                        watchedPort = 0
                    }
                }
                delay(POLL_MS)
            }
        }
    }

    /** The service is not running: nothing it said a moment ago is still true. */
    fun stop() {
        loop?.cancel()
        loop = null
        watchedPort = 0
        _tasks.value = emptyList()
    }

    /**
     * The chip's label: one job names its chat, several count.
     */
    fun label(tasks: List<MemoryTask>): String {
        if (tasks.isEmpty()) return ""
        if (tasks.size > 1) return "${tasks.size} 个记忆任务"
        val task = tasks.first()
        val verb = when (task.kind) {
            "rebuild" -> "重新整理"
            "index", "index-batch" -> "建立索引"
            else -> "整理记忆"
        }
        // The batch row carries no chat: it stands for the queue, and naming it after an empty
        // string left a label with a dangling space.
        return if (task.chatId.isBlank()) verb else verb + " " + task.chatId.substringBefore(" - ")
    }

    private var watchedPort = 0

    private val _active = MutableStateFlow<List<ConsoleTask>>(emptyList())

    /**
     * Everything running right now, in the order the island shows it: the operations that block
     * the reader come first, the ones running beside them next, and the memory work last because a
     * pass or an index build runs for minutes behind everything else.
     */
    val active: StateFlow<List<ConsoleTask>> = _active

    private val _notice = MutableStateFlow<CompletionNotice?>(null)

    /** The one-shot "it finished" line for the operation that just left [active]. */
    val notice: StateFlow<CompletionNotice?> = _notice

    /** The reader has seen the notice, or its few seconds are up. */
    fun dismissNotice() {
        _notice.value = null
    }

    /** The first kind that was running last time the list was published. */
    private var tracked: String? = null

    // Whether the console is on screen. The notice is a line printed for a moment, not a message
    // left on the counter: the state it is derived from lived in the console composition, and an
    // operation that ended while the reader was in the tavern printed nothing when they came back.
    private val consoleVisible = MutableStateFlow(false)

    /** The console entered or left the screen; the host reports both through one effect. */
    fun setConsoleVisible(onScreen: Boolean) {
        consoleVisible.value = onScreen
    }

    private var aggregator: Job? = null

    /**
     * Registers the two operations the console view model reports.
     *
     * They are held per screen instance, so the console host — which owns that instance — hands
     * them over once. Every other source is a process-wide state object and is read directly.
     * Calling this again with the same operations changes nothing: the aggregation runs once.
     */
    fun bindOperations(
        backup: StateFlow<ConsoleViewModel.OpState>,
        restore: StateFlow<ConsoleViewModel.OpState>,
    ) {
        if (aggregator?.isActive == true) return
        aggregator = scope.launch {
            val reported = combine(
                backup,
                restore,
                BackupState.running,
                BackupState.detail,
                ExtensionInstall.tasks,
            ) { backupOp, restoreOp, backupRunning, backupDetail, installs ->
                Reported(backupOp, restoreOp, backupRunning, backupDetail, installs, null, null)
            }
                .combine(MemoryScanState.running) { held, scan -> held.copy(scan = scan) }
                .combine(MemoryTaskState.running) { held, pass -> held.copy(localPass = pass) }
                .combine(BackupState.current) { held, current -> held.copy(backupCurrent = current) }
                .combine(BackupState.total) { held, total -> held.copy(backupTotal = total) }
            combine(reported, _tasks, consoleVisible) { held, remote, visible ->
                Triple(held, remote, visible)
            }.collect { (held, remote, visible) -> publish(held, remote, visible) }
        }
    }

    /** One snapshot of the sources that are not the runtime's own list. */
    internal data class Reported(
        val backupOp: ConsoleViewModel.OpState,
        val restoreOp: ConsoleViewModel.OpState,
        val backupRunning: Boolean,
        val backupDetail: String?,
        val installs: List<ExtensionInstall.Task>,
        val scan: MemoryScanState.Running?,
        val localPass: MemoryTaskState.Running?,
        val backupCurrent: Int = 0,
        val backupTotal: Int = 0,
    )

    private val _sources = MutableStateFlow<Reported?>(null)

    /**
     * The same snapshot the island is built from, for the task centre to read counts and phases
     * off without asking the objects behind it a second time.
     */
    internal val sources: StateFlow<Reported?> = _sources

    /**
     * Rebuilds [active] and moves the completion notice on.
     *
     * The notice follows the operation that was running, not a failure of its own: the state it
     * ends in stays at Done, so the kind that entered Running is what is remembered here.
     */
    private fun publish(reported: Reported, remote: List<MemoryTask>, visible: Boolean) {
        val tasks = islandTasks(reported, remote)
        _sources.value = reported
        _active.value = tasks

        val step = noticeStep(
            visible = visible,
            runningKind = tasks.firstOrNull()?.kind,
            tracked = tracked,
            backupOp = reported.backupOp,
            restoreOp = reported.restoreOp,
        )
        tracked = step.tracked
        if (step.clear) _notice.value = null
        step.notice?.let { _notice.value = it }
    }

    /**
     * Where the notice state goes after one publish.
     *
     * Pure for the same reason [islandTasks] is: the interesting rules are about the edges — an
     * operation that ends while the console is off screen leaves nothing behind, and a notice the
     * reader never got to see (the console was left inside its few seconds) does not wait for
     * them. Both mirror the composition-scoped state this replaces.
     */
    internal fun noticeStep(
        visible: Boolean,
        runningKind: String?,
        tracked: String?,
        backupOp: ConsoleViewModel.OpState,
        restoreOp: ConsoleViewModel.OpState,
    ): NoticeStep {
        if (!visible) return NoticeStep(tracked = null, clear = true)
        if (runningKind != null) return NoticeStep(tracked = runningKind, clear = true)
        // A tracked kind with no notice of its own has ended; leaving it tracked would outlive
        // the operation it names.
        val kind = tracked ?: return NoticeStep(tracked = null)
        val notice = completionNotice(kind, backupOp, restoreOp)
            ?: return NoticeStep(tracked = null)
        return NoticeStep(tracked = null, notice = notice)
    }

    /** What [noticeStep] decides: what is being tracked next, and what happens to the notice. */
    internal data class NoticeStep(
        val tracked: String?,
        val notice: CompletionNotice? = null,
        val clear: Boolean = false,
    )

    /**
     * The island's list for one snapshot of the sources.
     *
     * Pure on purpose: the order is the whole contract of this list — the reader-blocking
     * operations first, the memory work last — and it is what the unit tests pin down.
     */
    internal fun islandTasks(reported: Reported, remote: List<MemoryTask>): List<ConsoleTask> =
        buildList {
            (reported.backupOp as? ConsoleViewModel.OpState.Running)?.let { state ->
                add(
                    ConsoleTask(
                        ConsoleTask.BACKUP,
                        if (state.current > 0) "正在备份 ${state.current}/${state.total}" else "正在备份"
                    )
                )
            }
            // An automatic backup runs outside the page that owns the manual one, so its
            // stop of the core would otherwise look like the service died on its own.
            if (reported.backupRunning && reported.backupOp !is ConsoleViewModel.OpState.Running) {
                add(ConsoleTask(ConsoleTask.AUTO_BACKUP, "自动备份中", reported.backupDetail))
            }
            (reported.restoreOp as? ConsoleViewModel.OpState.Running)?.let { state ->
                add(
                    ConsoleTask(
                        ConsoleTask.RESTORE,
                        if (state.current > 0) "正在还原 ${state.current}/${state.total}" else "正在还原"
                    )
                )
            }
            // One entry per running install or update: several extensions can be written at
            // once, and each is a task the island counts and the task centre lists on its own.
            reported.installs.forEach { install ->
                add(
                    ConsoleTask(
                        ConsoleTask.EXTENSION_INSTALL,
                        if (install.updateFrom != null) {
                            "正在更新 ${install.name}"
                        } else {
                            "正在安装 ${install.name}"
                        },
                        install.phase
                    )
                )
            }
            reported.scan?.let { scan ->
                add(
                    ConsoleTask(
                        ConsoleTask.MEMORY_SCAN,
                        "收录旧聊天",
                        // The progress line carries a chat name and two counters on separate lines;
                        // the panel shows one line per task, so the break becomes a separator.
                        scan.text.replace('\n', ' ')
                    )
                )
            }
            // The runtime knows about every pass; MemoryTaskState knows only the one this app
            // sent. Its answer wins when it has one, because a rebuild and an index build never
            // pass through there at all.
            if (remote.isNotEmpty()) {
                add(
                    ConsoleTask(
                        ConsoleTask.MEMORY,
                        label(remote),
                        remote.firstOrNull()?.let { first ->
                            when {
                                first.total > 0 -> first.done.toString() + " / " + first.total
                                first.batch > 0 -> "第 " + first.batch + " 批"
                                else -> null
                            }
                        },
                    )
                )
            } else reported.localPass?.let { task ->
                add(
                    ConsoleTask(
                        // The chat is what this label has to carry. The island exists so the reader
                        // can get back to that pass, and only the chat says which one it is; which
                        // batch it is on rides along as the detail line.
                        ConsoleTask.MEMORY,
                        "整理记忆 ${task.chatTitle}",
                        task.detail,
                    )
                )
            }
        }

    /**
     * What the notice says for an operation that has just ended, or null when the kind is one
     * that ends without a line of its own.
     */
    internal fun completionNotice(
        kind: String,
        backupOp: ConsoleViewModel.OpState,
        restoreOp: ConsoleViewModel.OpState,
    ): CompletionNotice? = when (kind) {
        ConsoleTask.BACKUP -> (backupOp as? ConsoleViewModel.OpState.Done)?.let {
            CompletionNotice(
                success = it.success,
                text = if (it.success) "备份完成" else failureNotice("备份失败", it.message)
            )
        }
        ConsoleTask.RESTORE -> (restoreOp as? ConsoleViewModel.OpState.Done)?.let {
            CompletionNotice(
                success = it.success,
                text = if (it.success) "还原完成" else failureNotice("还原失败", it.message)
            )
        }
        else -> null
    }

    /**
     * A failed operation with the reason it reported.
     *
     * The notice is gone in a few seconds, so the bare sentence leaves the reader to guess whether
     * the archive ran out of room, the folder grant lapsed or something else stopped it. The label
     * doubles as the fallback: an operation that failed without a reason of its own already carries
     * the sentence.
     */
    private fun failureNotice(label: String, reason: String): String =
        if (reason.isBlank() || reason == label) label else "$label：$reason"
}
