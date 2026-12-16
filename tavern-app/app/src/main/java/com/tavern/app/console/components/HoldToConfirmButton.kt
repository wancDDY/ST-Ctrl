package com.tavern.app.console.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.theme.rememberHaptics
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.material3.minimumInteractiveComponentSize

// Long enough that a tap cannot finish it by accident, short enough that a reader who means it does
// not sit waiting. Under a second, the hand starts to doubt the button took the press.
private const val HOLD_MS = 1100

/**
 * A confirm action that has to be held rather than tapped.
 *
 * For the few actions in this app that destroy data nothing else can rebuild: clearing a chat's
 * memory, restoring a backup over the current one, emptying the trash. A dialog's confirm button is
 * one mis-tap away from the same place the finger already is, and these dialogs open from rows the
 * reader is tapping anyway.
 *
 * Releasing early springs the fill back and ticks a rejection, so an aborted press is answered
 * rather than ignored.
 *
 * Screen readers get a plain activation instead: a hold is a gesture they cannot express, and the
 * dialog's own text is the confirmation.
 */
@Composable
fun HoldToConfirmButton(
    text: String,
    color: Color,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalFluentMotion.current
    val haptics = rememberHaptics()
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val progress = remember { Animatable(0f) }
    // Resolved here: the draw block runs on every frame and must not read composition state.
    // Opaque, not a tint: the fill is the answer to the press, and a wash of colour read as a
    // hover state rather than as something being consumed.
    val fill = color

    LaunchedEffect(pressed) {
        if (pressed) {
            // The remaining distance, not the whole hold: a press resumed after a slip finishes in
            // the time that is left rather than starting over.
            val remaining = ((1f - progress.value) * HOLD_MS).toInt().coerceAtLeast(1)
            progress.animateTo(1f, tween(remaining, easing = LinearEasing))
            if (progress.value >= 1f) {
                haptics.toggle()
                onConfirm()
            }
        } else if (progress.value < 1f) {
            if (progress.value > 0.04f) haptics.reject()
            progress.animateTo(0f, motion.pressOut)
        }
    }

    // Sized and padded like the dialog's other action, which is a Material text button, so the two
    // sit on one line at one height. Built by hand rather than with that button because the ripple
    // drew a pale capsule over the progress: two shapes for one press. The word that teaches the
    // gesture goes into the label instead of a second line.
    Box(
        modifier = modifier
            .widthIn(min = 88.dp)
            // The Material action beside it carries the platform's minimum touch target, which is
            // taller than its own content box. Without the same floor this button sat four points
            // higher in the row, because the row aligns to the top.
            .minimumInteractiveComponentSize()
            .heightIn(min = 40.dp)
            // Clipped to the shape the fill is drawn in, so the progress follows the capsule
            // instead of painting a square corner across it.
            .clip(CircleShape)
            .clickable(interactionSource = source, indication = null) { }
            .drawBehind {
                if (progress.value > 0f) {
                    drawRect(
                        color = fill,
                        size = Size(size.width * progress.value, size.height),
                    )
                }
            }
            .semantics {
                onClick(label = text) {
                    onConfirm()
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Two copies of the label: one in the button's colour, one in the colour that stays legible
        // on the fill, clipped to however much of the button the fill has covered. Painting the
        // label once cannot serve both halves.
        Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = "按住$text",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = color,
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawWithContent {
                        clipRect(right = size.width * progress.value) {
                            this@drawWithContent.drawContent()
                        }
                    },
            ) {
                Text(
                    text = "按住$text",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onError,
                )
            }
        }
    }
}
