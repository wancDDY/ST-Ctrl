package com.tavern.app.console

/**
 * Whether the tavern page is producing a reply right now.
 *
 * The unattended pass waits for this: a consolidation call goes to the same provider the reader's
 * own reply does, and starting one mid-generation puts a minute of work in front of the words they
 * are waiting for. Between replies there is nothing to queue behind, which is when a pass belongs.
 *
 * Written from the page through the bridge and read by the scheduler tick, both in this process.
 */
object GenerationState {

    /** A pass started sooner than this after a reply ends can still land on the next send. */
    const val SETTLE_MS = 60_000L

    /**
     * Upper bound on one reply. Destroy and reload both clear the flag, so this only covers a
     * report lost while the page stays alive. Kept generous: expiring a real reply early puts a
     * pass in front of it.
     *
     * The clock is the wall clock, so moving it back extends the window by as much as it moved.
     */
    const val MAX_GENERATION_MS = 20 * 60 * 1000L

    @Volatile private var generating = false
    @Volatile private var startedAt = 0L
    @Volatile private var finishedAt = 0L

    /** Injectable so tests can step over the settle window and the stale-generation bound. */
    internal var clock: () -> Long = System::currentTimeMillis

    /** The page that reported a reply is gone, so its end event will never arrive. */
    fun reset() {
        generating = false
        startedAt = 0L
        finishedAt = 0L
    }

    fun set(value: Boolean) {
        val now = clock()
        generating = value
        if (value) startedAt = now else finishedAt = now
    }

    fun busy(): Boolean = generating && clock() - startedAt < MAX_GENERATION_MS

    /** True when no reply is being written and the last one ended long enough ago. */
    fun settled(): Boolean = !busy() && clock() - finishedAt >= SETTLE_MS
}
