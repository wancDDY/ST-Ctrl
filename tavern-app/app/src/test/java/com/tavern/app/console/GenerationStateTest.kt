package com.tavern.app.console

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The flag the scheduler reads before an unattended pass. It is written from the page through the
 * bridge, and a page that goes away mid-reply never sends its end event, so the timestamps decide
 * when a set flag stops counting.
 */
class GenerationStateTest {

    // Below MAX_GENERATION_MS so a leaked flag stays visible to busy(), and above SETTLE_MS so
    // the settle window can be observed; both follow the constants instead of a fixed number.
    private var now = maxOf(GenerationState.SETTLE_MS * 2, GenerationState.MAX_GENERATION_MS / 2)

    @Before
    fun freezeClock() {
        GenerationState.clock = { now }
        GenerationState.reset()
    }

    @After
    fun restoreClock() {
        GenerationState.reset()
        GenerationState.clock = System::currentTimeMillis
    }

    @Test
    fun aReplyBeingWrittenHoldsThePassBack() {
        GenerationState.set(true)
        assertTrue(GenerationState.busy())
        assertFalse(GenerationState.settled())
    }

    @Test
    fun thePassWaitsOutTheSettleWindowAfterAReplyEnds() {
        GenerationState.set(true)
        GenerationState.set(false)
        now += GenerationState.SETTLE_MS - 1
        assertFalse(GenerationState.busy())
        assertFalse(GenerationState.settled())
        now += 1
        assertTrue(GenerationState.settled())
    }

    @Test
    fun aReplyThatNeverReportsItsEndStopsBlockingAtTheBound() {
        GenerationState.set(true)
        now += GenerationState.MAX_GENERATION_MS - 1
        assertTrue(GenerationState.busy())
        now += 1
        assertFalse(GenerationState.busy())
        assertTrue(GenerationState.settled())
    }

    @Test
    fun aPageThatWentAwayLeavesNothingBehind() {
        // Both fields are stale when reset() runs: a reply ended a moment ago, and another one is
        // being written now.
        GenerationState.set(false)
        now += 1_000
        GenerationState.set(true)
        assertTrue(GenerationState.busy())

        GenerationState.reset()

        // Both have to be cleared for these two to hold: a kept flag leaves busy() true, and a
        // stale finishedAt holds the settle window open.
        assertFalse(GenerationState.busy())
        assertTrue(GenerationState.settled())
    }
}
