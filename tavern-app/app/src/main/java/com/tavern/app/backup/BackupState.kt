package com.tavern.app.backup

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * State shared between the backup worker, the console top bar and the keep-alive paths.
 *
 * A backup reads the data tree while the core keeps running, so the only thing the recovery
 * paths need to know is that a copy or a restore owns the tree: the heartbeat and the keep-alive
 * alarm must not start a restore against a directory being written, and a second backup must
 * not race the first.
 */
object BackupState {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    /** What the copy is doing right now, shown next to the island label. */
    private val _detail = MutableStateFlow<String?>(null)
    val detail: StateFlow<String?> = _detail.asStateFlow()

    /** A due backup that the reader asked to be reminded about instead of run. */
    private val _reminder = MutableStateFlow<String?>(null)
    val reminder: StateFlow<String?> = _reminder.asStateFlow()

    /**
     * Why the last copy stopped short: null while one runs, after one that finished, and before
     * the first.
     *
     * An unattended copy that fails on an exception writes nothing to [log] and the page that
     * follows it therefore had one ending for two outcomes. The reason is kept here so the monitor
     * can say which ending it was.
     */
    private val _failure = MutableStateFlow<String?>(null)
    val failure: StateFlow<String?> = _failure.asStateFlow()

    private val _current = MutableStateFlow(0)
    val current: StateFlow<Int> = _current.asStateFlow()

    private val _total = MutableStateFlow(0)
    val total: StateFlow<Int> = _total.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    /** Read from the recovery paths, which do not collect flows. */
    @Volatile
    var inProgress: Boolean = false
        private set

    @Volatile
    var restoreInProgress: Boolean = false
        private set

    /**
     * Set when the reader asks the copy to stop. Read between files rather than inside one: a zip
     * entry cannot be half-written, and the archive is discarded whole when the copy aborts.
     */
    @Volatile
    var cancelRequested: Boolean = false
        private set

    /** Thrown message when a copy stops on request, so the page can tell it from a real failure. */
    const val CANCELLED_MESSAGE = "备份已取消"

    fun requestCancel() {
        if (inProgress) cancelRequested = true
    }

    val isDataOperationInProgress: Boolean
        get() = inProgress || restoreInProgress

    fun begin(context: String? = null) {
        inProgress = true
        cancelRequested = false
        _running.value = true
        _detail.value = context
        _failure.value = null
        _current.value = 0
        _total.value = 0
        _log.value = emptyList()
    }

    fun setDetail(context: String?) {
        if (inProgress) _detail.value = context
    }

    fun updateProgress(current: Int, total: Int, context: String? = null) {
        _current.value = current.coerceAtLeast(0)
        _total.value = total.coerceAtLeast(0)
        if (context != null) _detail.value = context
    }

    fun appendLog(line: String) {
        if (line.isBlank()) return
        _log.value = (_log.value + line).takeLast(200)
    }

    fun end() {
        inProgress = false
        cancelRequested = false
        _running.value = false
        _detail.value = null
    }

    fun beginRestore() {
        restoreInProgress = true
    }

    fun endRestore() {
        restoreInProgress = false
    }

    fun postReminder(text: String) {
        _reminder.value = text
    }

    fun clearReminder() {
        _reminder.value = null
    }

    /** Records an ending the monitor has to tell apart from a copy that finished. */
    fun postFailure(reason: String) {
        _failure.value = reason.ifBlank { null }
    }
}
