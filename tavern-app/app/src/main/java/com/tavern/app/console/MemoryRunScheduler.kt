package com.tavern.app.console

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Whether an unattended pass may start right now.
 *
 * A pass calls the same provider the reader is waiting on, so the tavern page holds it back while
 * a reply is being written and for the settle window after it ends. Other screens and a
 * backgrounded app let it run even when a reply is still being written there: nothing pauses the
 * WebView while the app is put away, and a pass may queue in front of that reply.
 */
internal fun shouldDispatchMemoryNow(
    screen: String,
    appInForeground: Boolean,
    generationBusy: Boolean = false,
    generationSettled: Boolean = true,
): Boolean {
    // Outside the tavern page the pass runs; the note above covers what that costs in the
    // background.
    if (screen != "webview" || !appInForeground) return true
    // In the tavern the pass is what keeps the chat from forgetting, so holding it back until the
    // reader leaves meant it never ran for anyone who lives in the chat. It waits only for the
    // reply being written: a consolidation call goes to the same provider and would queue in
    // front of it.
    return !generationBusy && generationSettled
}

/**
 * Which chat an unattended pass should read, or null when none is due.
 *
 * Two rules, in order: the chat a generation last went to comes first when it is behind, because
 * that is the one being read; any other chat with the backlog the reader asked for comes next,
 * largest backlog first. Catching up on a chat left alone for an evening is the point of setting
 * a threshold, so how long ago it was opened decides the order and not whether a pass may run.
 */
internal fun scheduledChat(
    state: AgentClient.ChatMemoryState,
    threshold: Int,
): AgentClient.ChatMemory? {
    if (threshold <= 0) return null
    val behind = state.chats.filter { !it.disabled && it.pending >= threshold }
    if (behind.isEmpty()) return null
    val open = state.lastInjectedChat.removeSuffix(".jsonl").ifBlank { null }
    val openCharacter = state.lastInjectedCharacter
    // A chat is named by its character as well, and the tavern reuses date-based names. Matching
    // on the name alone would spend the pass on the other character's chat of the same name.
    if (open != null) {
        behind.firstOrNull { chat ->
            chat.chatId == open && (openCharacter.isBlank() || chat.characterId == openCharacter)
        }?.let { return it }
    }
    return behind.maxByOrNull { it.pending }
}

/**
 * What the unattended pass has to say when it ends.
 *
 * A pass that never started and a pass that ran out of rounds both leave the same number behind,
 * and reporting both as "finished this round" is what made a growing backlog look like the app
 * working on it. The runtime names why it stepped over a chat; the sentence uses that name.
 */
internal fun autoRunOutcomeText(title: String, report: AgentClient.MemoryRunReport?): String {
    if (report == null) return "自动整理未能启动"
    if (report.skipReason == "cooldown") {
        return "自动整理未开始：《$title》在等上一次失败的冷却，仍有 ${report.remaining} 层待整理"
    }
    if (report.skipReason == "schema-too-new") {
        return "自动整理未开始：《$title》的记忆来自更新的应用版本"
    }
    if (report.skipReason == "disabled") {
        return "自动整理未开始：《$title》的记忆已关闭"
    }
    // Before the "nothing to do" line: a stepped-over batch leaves the chat with no pending work
    // and no rows either, which would otherwise read as a finished chat.
    if (report.declinedFloors > 0) {
        return "自动整理完成：$title 有 ${report.declinedFloors} 条没有整理"
    }
    if (report.processed == 0 && report.remaining == 0) return "自动整理：$title 没有新消息需要整理"
    if (report.remaining > 0) return "自动整理完成本轮：$title 仍有 ${report.remaining} 条待整理"
    return "自动整理完成：$title"
}

/**
 * Dispatches the per-chat memory pass on its own.
 *
 * The reader should not have to open a page to keep memory up to date, but every pass is a paid
 * model call, so the trigger is the size of the backlog rather than the clock: a chat that has
 * accumulated the number of floors the reader chose gets consolidated the next time the console is
 * idle. [INTERVAL_MS] only stops a long backlog from re-dispatching in a tight loop.
 */
object MemoryRunScheduler {
    private const val TAG = "MemoryRun"
    private const val PREFS = "memory_run"
    private const val KEY_LAST_RUN = "last_run"
    private const val KEY_INTERVAL = "interval"
    // The gap between passes, not the trigger. One pass can only work through part of a long
    // backlog, so the number recorded alongside the run decides when the next one may start.
    private const val INTERVAL_MS = 10 * 60 * 1000L
    // After a pass that left messages behind, come back quickly instead of sitting out the full
    // interval: the threshold said "keep up", and waiting ten minutes with thirteen floors
    // still showing is what makes the switch look broken.
    private const val CATCH_UP_MS = 2 * 60 * 1000L

    fun isDue(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_RUN, 0L)
        val interval = prefs.getLong(KEY_INTERVAL, INTERVAL_MS).coerceAtLeast(CATCH_UP_MS)
        return System.currentTimeMillis() - last >= interval
    }

    /**
     * Runs one dispatch and reports how many chats advanced. Returns null when it did not run:
     * the switch is off, it is not due yet, or the runtime is not reachable.
     */
    suspend fun maybeRun(context: Context): Int? {
        if (!SettingsState.chatMemoryEnabled()) return null
        // A pass is at least one paid model call per chat, so it waits until a chat has piled up
        // the backlog the reader chose to pay for. Zero keeps it manual.
        val threshold = SettingsState.chatMemoryPendingThreshold()
        if (threshold <= 0) return null
        // Local-only mode has no model to call: a dispatch would be refused by the runtime.
        if (!SettingsState.memoryAgentTakeover()) return null
        if (!isDue(context)) return null
        if (MemoryTaskState.busy) return null
        val port = AgentClient.findPort() ?: return null
        val snapshot = AgentClient.memoryState(port) ?: return null
        // The chat a generation last went to, and only while it is still the one being read.
        val candidate = scheduledChat(snapshot, threshold) ?: return null
        // Recorded before the pass starts: a broken provider must not make the next idle tick
        // dispatch again while this one is still running.
        markRun(context)
        // Said out loud, not only shown on the island. The pass starts because the backlog crossed
        // the threshold the reader set, and a run that begins without a word reads as the app
        // spending money on its own.
        val title = candidate.characterId.ifBlank { candidate.chatId }
        // A chat waiting out a failure would be refused by the runtime anyway, so the wait is
        // respected here and the interval set to the long one. Nothing is announced: the pass runs
        // on its own schedule and a line about a backlog arriving every few minutes is an
        // interruption, not information. The task island is where a run shows itself.
        val waitLeft = candidate.retryAt - System.currentTimeMillis()
        if (waitLeft > 0) {
            markRun(context, INTERVAL_MS)
            return null
        }
        // Through the shared state, so an unattended pass shows on the task island exactly like
        // the one the reader starts by hand.
        MemoryTaskState.start(
            memoryChatKey(candidate.characterId, candidate.chatId),
            title,
        ) { onProgress ->
            // One chat, a few rounds, one pass: enough to stay current, bounded so an idle console
            // cannot turn into a running bill.
            val block = SettingsState.chatMemoryBlockFloors().coerceAtLeast(1)
            val rounds = ((candidate.pending + block - 1) / block).coerceIn(3, 10)
            val report = runMemoryDispatch(
                port = port,
                chatId = candidate.chatId,
                // The tavern names chat files by date, so a name alone can belong to two
                // characters; the runtime refuses an ambiguous one rather than reading a stranger's
                // archive.
                characterId = candidate.characterId,
                maxChats = null,
                // One round reads at most one block, so a backlog of two hundred floors is ten
                // rounds: capping the pass at three of them meant five passes and forty minutes
                // of wall clock to work through it. The rounds scale with what is behind, and the
                // deadline with them, because a round that is cut off mid-call has already been
                // paid for.
                maxRounds = rounds,
                deadlineMs = rounds * 2 * 60_000L,
                // Nothing here is a person deciding anything: a chat waiting out a failure is
                // waiting on purpose, and a scheduled pass that pushed past the wait would pay for
                // the same refused batch every couple of minutes.
                force = false,
                // No repair on a schedule: the rows a repair rewrites are old ones, and the reader
                // never asked for those to be touched — let alone paid for — while they were away.
                maintain = false,
                onProgress = onProgress,
            )
            if (report != null && report.failed > 0) {
                Log.w(TAG, "pass finished with ${report.failed} failure(s)")
            }
            // Still behind after a pass that ran → come back soon. A pass that read nothing is the
            // same case even when the runtime reports no remainder: the backlog is unchanged, and
            // waiting the full interval is what let it grow for hours. A pass that was stepped
            // over has its own reason and its own wait, so it keeps the long interval.
            val nothingRead = report != null && report.processed == 0 && report.failed == 0
            if (report != null && report.skipReason.isEmpty()
                && (report.remaining > 0 || nothingRead)) {
                markRun(context, CATCH_UP_MS)
            }
            MemoryTaskState.Finished(
                memoryChatKey(candidate.characterId, candidate.chatId),
                title,
                report != null && report.failed == 0,
                autoRunOutcomeText(title, report),
            )
        }
        return null
    }

    /** Used by the page's manual button so an unattended run does not repeat it immediately. */
    fun markRun(context: Context, intervalMs: Long = INTERVAL_MS) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_RUN, System.currentTimeMillis())
            .putLong(KEY_INTERVAL, intervalMs)
            .apply()
    }

    suspend fun runNow(context: Context): AgentClient.MemoryRunReport? {
        val port = AgentClient.findPort() ?: return null
        val report = withContext(Dispatchers.IO) {
            AgentClient.memoryRun(port, chatId = null, force = true)
        }
        if (report != null) markRun(context)
        return report
    }
}
