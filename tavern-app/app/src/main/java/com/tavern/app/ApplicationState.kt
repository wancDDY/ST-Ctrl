package com.tavern.app

import android.annotation.SuppressLint
import android.content.Context

@SuppressLint("StaticFieldLeak")
object ApplicationState {
    /**
     * The Application context, set once in `TavernApplication.onCreate`.
     *
     * Callers are preference writers reached from code that has no context of its own. An
     * Activity must never be assigned here: this object lives as long as the process, so the
     * reference would keep a destroyed screen and its WebView reachable.
     */
    @Volatile
    var ctx: Context? = null

    /** LAN IP detected at startup — empty if not on WiFi */
    @Volatile
    var lanIp: String = ""

    /** Current LAN access token — regenerated on each cold start and manual refresh */
    @Volatile
    var lanToken: String = ""

    /** Whether a LAN client has been authenticated in this session */
    @Volatile
    var lanSessionActive: Boolean = false

    /**
     * Whether the tavern page is the surface in front. A backup stops Node to copy a
     * still tree, which would tear down the session the page is holding; the flag lets
     * the automatic backup wait for a moment when the console is in front instead.
     */
    @Volatile
    var tavernPageOpen: Boolean = false

    /**
     * Whether an activity is in front. Android 12+ refuses to start a foreground
     * service from the background, so a backup that stops Node and finishes after the
     * user switched away cannot bring it back — the service stays down and the next
     * entry to the app reads as a cold boot. Work that stops the service checks this.
     */
    @Volatile
    var appInForeground: Boolean = false

    /**
     * Whether any of this app's screens is on the display at all.
     *
     * Distinct from [appInForeground], which follows focus: a window in split screen or a floating
     * one stays visible while the reader taps something behind it, and Android pauses the activity
     * without stopping it. Anything that asks "can the reader see this" has to use this one;
     * [appInForeground] answers "is this the app being used", which is what starting a foreground
     * service depends on.
     */
    @Volatile
    var appVisible: Boolean = false
}
