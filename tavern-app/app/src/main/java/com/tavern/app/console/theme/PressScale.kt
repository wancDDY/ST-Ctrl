package com.tavern.app.console.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch

/** How far a pressed control fades. Enough to see, not enough to look disabled. */
private const val FADED = 0.88f

/**
 * Press-down scale for a tappable surface.
 *
 * Call this inside the indication, never outside it: `clickable(...).pressScale(source, 0.985f)`
 * shrinks the content while the ripple keeps the node's full size and the finger's own position.
 * Chained the other way round the ripple shrinks with the content and the touch point drifts away
 * from where the finger landed.
 *
 * Only graphicsLayer is written, so the scale never enters measurement: row heights, heightIn and
 * animateItem placement stay still while the content shrinks.
 *
 * At the default [target] of 1f the modifier adds nothing, so a call site that does not want the
 * effect can pass the value straight through.
 */
@Composable
fun Modifier.pressScale(source: InteractionSource, target: Float = 1f): Modifier {
    if (target == 1f) return this
    val motion = LocalFluentMotion.current
    val scale = remember(source) { Animatable(1f) }
    // Each interaction starts its own coroutine. collect's lambda runs the animations in sequence,
    // so a release that arrives mid-press would wait for the whole press to finish; launched, the
    // new animateTo cancels the running one on the same Animatable and continues from the current
    // value and velocity, which is the interruption a spring exists to absorb.
    //
    // Two tiers, not one: the press has to answer the finger on the first frame, while the return
    // can afford a softer curve.
    LaunchedEffect(source, target, motion) {
        source.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> launch { scale.animateTo(target, motion.pressIn) }
                is PressInteraction.Release,
                is PressInteraction.Cancel -> launch { scale.animateTo(1f, motion.pressOut) }
                else -> Unit
            }
        }
    }
    // Faded as well as scaled, and both in this one layer: a press has to read on a control whose
    // only other cue is a few points of size. The two move together, so nothing inside the control
    // is left at its resting size.
    val fade = remember(source) { Animatable(1f) }
    LaunchedEffect(source, target, motion) {
        source.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> launch { fade.animateTo(FADED, motion.pressIn) }
                is PressInteraction.Release,
                is PressInteraction.Cancel -> launch { fade.animateTo(1f, motion.pressOut) }
                else -> Unit
            }
        }
    }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        alpha = fade.value
    }
}
