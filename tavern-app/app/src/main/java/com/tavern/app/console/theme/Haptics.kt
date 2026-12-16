package com.tavern.app.console.theme

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView

/**
 * The tactile half of a control's answer.
 *
 * A switch that only repaints reads as a label that changed; the tick is what tells the hand the
 * press landed, and it is the part of the feedback a reader notices without looking. Kept to the
 * gestures that change a stored value or enter a selection mode: a tick under every tap becomes
 * noise the reader learns to ignore.
 */
class Haptics internal constructor(
    private val view: View,
    private val feedback: HapticFeedback,
) {

    // One gesture can emit the same event twice: a drag crossing a detent re-reports it on the
    // following frame, and a row that both selects and navigates ticks on the way out. 80ms is
    // shorter than the quickest deliberate double press, so a real second action still fires.
    private var lastSelectMs = 0L
    private var lastToggleMs = 0L
    private var lastRejectMs = 0L
    private var lastDetentMs = 0L

    /**
     * A switch settling into its new state.
     *
     * The platform constant rather than a Compose type: the enum this version of compose-ui ships
     * carries only the long press, and the toggle tick is the one a switch is supposed to make.
     * A device without a haptic actuator reports false and nothing else is tried — the long press
     * buzz is a different, heavier gesture and would misreport what happened.
     */
    fun toggle() {
        // Deduped like a selection tick: one gesture reached this twice — the press completing and
        // the control it confirms reporting its own change — and the hand felt two taps.
        val now = SystemClock.uptimeMillis()
        if (now - lastToggleMs < DEDUPE_MS) return
        lastToggleMs = now
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** A press held long enough to mean something other than a tap. */
    fun hold() = feedback.performHapticFeedback(HapticFeedbackType.LongPress)

    /**
     * A tab or segment taking the selection.
     *
     * SEGMENT_TICK arrives in API 29; on 26-28 the constant is unknown to the platform and the
     * call is dropped silently, so the older clock tick is chosen by version instead.
     */
    fun select() {
        val now = SystemClock.uptimeMillis()
        if (now - lastSelectMs < DEDUPE_MS) return
        lastSelectMs = now
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                HapticFeedbackConstants.SEGMENT_TICK
            } else {
                HapticFeedbackConstants.CLOCK_TICK
            }
        )
    }

    /**
     * A destructive action refused, or a validation that failed.
     *
     * REJECT arrives in API 30 and is ignored by older platforms, which need the explicit
     * fallback. It fires when the action is refused, not when the button is pressed: the press
     * already has its own feedback and the refusal is the news.
     */
    fun reject() {
        val now = SystemClock.uptimeMillis()
        if (now - lastRejectMs < DEDUPE_MS) return
        lastRejectMs = now
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.REJECT
            } else {
                HapticFeedbackConstants.LONG_PRESS
            }
        )
    }

    /** A drag reaching a detent, or a sheet snapping to a stop. */
    fun detent() {
        val now = SystemClock.uptimeMillis()
        if (now - lastDetentMs < DEDUPE_MS) return
        lastDetentMs = now
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private companion object {
        const val DEDUPE_MS = 80L
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    val feedback = LocalHapticFeedback.current
    return remember(view, feedback) { Haptics(view, feedback) }
}
