package com.tavern.app.util

import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * The console's short report after an action: saved, copied, failed.
 *
 * Delivered through a channel rather than drawn here, because the surface that shows it belongs to
 * the composition while this object is called from pages, workers and background threads alike.
 * When a console is on screen it attaches a host and takes the message; when one is not — the
 * tavern's WebView, a service finishing while the app is away — the platform toast is still the
 * only thing a plain context can draw.
 *
 * The message is deduplicated by text for two seconds: a page that reports the same failure from a
 * retry loop otherwise stacks the same sentence several times over.
 */
object AppToast {

    private const val DEDUP_WINDOW_MS = 2_000L

    data class Message(val text: String, val duration: Int)

    private val _messages = MutableSharedFlow<Message>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val messages: SharedFlow<Message> = _messages

    @Volatile
    private var hosted = false

    /** Called by the console while it is composed. */
    fun attachHost() {
        hosted = true
    }

    fun detachHost() {
        hosted = false
    }

    private var lastMessage: String? = null
    private var lastShownAt = 0L
    private var current: Toast? = null

    fun show(context: Context, message: CharSequence?, duration: Int = Toast.LENGTH_SHORT) {
        val text = message?.toString().orEmpty()
        if (text.isBlank()) return

        synchronized(this) {
            val now = SystemClock.elapsedRealtime()
            if (text == lastMessage && now - lastShownAt < DEDUP_WINDOW_MS) return

            lastMessage = text
            lastShownAt = now
            // A console on screen answers in its own surface. The platform toast draws at the
            // bottom of the window, over the tab bar, with no relation to the control that was
            // pressed, and on newer versions the system caps how many of them it will show.
            if (hosted && _messages.tryEmit(Message(text, duration))) {
                current?.cancel()
                current = null
                return
            }

            current?.cancel()
            current = Toast.makeText(context.applicationContext, text, duration).also { it.show() }
        }
    }
}
