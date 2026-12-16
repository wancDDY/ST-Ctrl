package com.tavern.app.console

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import com.tavern.app.log.TavernLog

/**
 * Tails the server output and the Node lines while a log page is on screen.
 *
 * The poll writes into [TavernLog] and nothing else, so the page keeps reading the buffer it
 * always read. Collecting [tailing] is what starts the poll and leaving the screen stops it: a
 * log tail that outlived the reader would keep a file read every three seconds for nothing.
 */
object LogTailState {

    private const val POLL_MS = 3_000L

    // The screen is stepped back into and out of constantly while a failure is investigated;
    // holding the tail for a moment avoids restarting the read cursors on every tap.
    private const val IDLE_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Application context only, handed over by the page: the poll reads both logs out of the
    // app's files directory, and a screen's context must not outlive the screen.
    @Volatile
    private var appContext: Context? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    /**
     * True while the tail is running.
     *
     * The value itself carries nothing: collecting this flow is the whole point, because that is
     * what keeps the poll alive for as long as the page is composed.
     */
    val tailing: StateFlow<Boolean> = flow {
        while (true) {
            val ctx = appContext
            if (ctx != null) {
                TavernLog.pollServerLog(ctx)
                // Reads the shared file, so it belongs on the same background thread as the
                // server tail instead of the frame that is composing this screen.
                TavernLog.pollNodeLog()
            }
            emit(true)
            delay(POLL_MS)
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(IDLE_MS), false)
}
