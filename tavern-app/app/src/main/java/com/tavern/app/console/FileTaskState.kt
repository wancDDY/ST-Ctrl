package com.tavern.app.console

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * A file operation that outlives the page that started it.
 *
 * Deleting a large folder is one blocking walk. Launched from a composition's scope it is abandoned
 * halfway through the tree when the page closes, with nothing on screen to say what happened. It
 * runs here instead and finishes whether or not the page is still open; the page reads [running]
 * and [result] when it comes back.
 */
object FileTaskState {

    data class Running(val label: String)

    private val _running = MutableStateFlow<Running?>(null)
    val running: StateFlow<Running?> = _running

    private val _result = MutableStateFlow<String?>(null)
    val result: StateFlow<String?> = _result

    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val busy: Boolean get() = _running.value != null

    /**
     * [run] receives a manager built on the application context, because the one the page holds
     * carries that page's lifetime.
     */
    fun start(context: Context, label: String, run: suspend (FileManager) -> String) {
        if (_running.value != null) return
        _running.value = Running(label)
        _result.value = null
        val appContext = context.applicationContext
        worker.launch {
            val text = try {
                run(FileManager(appContext))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                "失败：${error.message ?: "未知错误"}"
            } finally {
                _running.value = null
            }
            _result.value = text
        }
    }

    fun clearResult() {
        _result.value = null
    }
}
