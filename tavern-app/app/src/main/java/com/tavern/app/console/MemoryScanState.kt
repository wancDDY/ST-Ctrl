package com.tavern.app.console

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * State for the run that indexes chats predating the memory switch.
 *
 * It pages through every chat and can take minutes, so it lives here rather than in the memory
 * screen: a run scoped to that composition is cancelled without a word when the reader switches
 * hub sub-tabs, which is the defect the install path had too. The console's task island reads
 * this flow, so the run is reported from anywhere.
 *
 * [Running.text] is what the progress dialog shows; it carries counts and sometimes a chat name,
 * so it is a whole line rather than a fraction.
 */
object MemoryScanState {

    data class Running(val text: String)

    private val _running = MutableStateFlow<Running?>(null)
    val running: StateFlow<Running?> = _running

    private val _result = MutableStateFlow<String?>(null)
    val result: StateFlow<String?> = _result

    // Not tied to a composable's scope: leaving the screen is not a reason to abandon indexing
    // the reader asked for.
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    val busy: Boolean get() = _running.value != null

    /**
     * [run] reports progress and returns the sentence the result dialog shows. It is expected to
     * handle its own failures and describe them in that sentence: what counts as a failure is a
     * property of the paging, not of this holder.
     */
    fun start(run: suspend (onProgress: (String) -> Unit) -> String) {
        if (_running.value != null) return
        _running.value = Running("正在收录旧聊天")
        _result.value = null
        job = worker.launch {
            val text = try {
                run { text -> _running.value = Running(text) }
            } catch (cancelled: CancellationException) {
                // The reader ended it; the result sentence is already set by cancel().
                throw cancelled
            } catch (exception: Exception) {
                "收录失败：${exception.message ?: "未知错误"}"
            } finally {
                _running.value = null
            }
            _result.value = text
        }
    }

    /**
     * Ends the run the reader no longer wants. The paging is suspend-based, so it unwinds at the
     * next call rather than finishing the chats it had queued.
     */
    fun cancel() {
        job?.cancel()
        job = null
        _running.value = null
        _result.value = "已停止收录"
    }
}
