package com.tavern.app.console.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.theme.rememberHaptics
import kotlin.math.abs
import kotlin.math.roundToInt

/** The action behind a row, revealed by dragging towards the trailing edge. */
data class SwipeAction(
    val label: String,
    val icon: ImageVector,
    val container: Color,
    val content: Color,
    val onClick: () -> Unit,
)

private val RevealWidth = 88.dp

// Where the finger has to reach before letting go commits to the action. Under half the reveal, so
// a drag that overshoots the icon still opens it; far enough that a scroll which starts sideways
// does not.
private const val REVEAL_COMMIT = 0.42f

// A flick counts even when it never travelled far: a hand that throws the row expects it to open.
private const val REVEAL_VELOCITY_DP = 800f

/**
 * A row whose trailing action is revealed by dragging left.
 *
 * Revealed, not fired: the reader drags, sees what is behind the row, then taps it. These entries
 * delete without a confirmation step, so a gesture that commits on release would put that one
 * careless swipe away from a fact that took model calls to produce.
 *
 * Once open, the row is closed by tapping anywhere on it, and only one row in a list is open at a
 * time — the caller owns that state, because a row cannot see its siblings.
 *
 * The drag follows the finger exactly and the settle is a spring, so a row pushed part of the way
 * and released comes back on the same curve it would have left on.
 */
@Composable
fun SwipeActionRow(
    endAction: SwipeAction,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val motion = LocalFluentMotion.current
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val revealPx = with(density) { RevealWidth.toPx() }
    val commitPx = revealPx * REVEAL_COMMIT
    val flickPx = with(density) { REVEAL_VELOCITY_DP.dp.toPx() }

    // Deltas land in a plain float while the finger is down. A coroutine per delta queued snapTo
    // calls behind a fast drag, so the row trailed the finger and the settle then started from
    // wherever the queue happened to have reached. The Animatable only carries the settle.
    val offset = remember { Animatable(0f) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    // Ticked once per crossing, not once per frame: the tick marks the point where letting go would
    // commit, and repeating it while the finger rests there would buzz.
    var ticked by remember { mutableStateOf(false) }

    // The caller can close this row without dragging it: another row was opened, the list scrolled,
    // or the action ran. Closing from here has to take the same curve a drag would.
    LaunchedEffect(expanded) {
        if (!expanded && !dragging && offset.value != 0f) offset.animateTo(0f, motion.sheet)
    }

    Box(
        modifier
            .fillMaxWidth()
            // Reachable without the gesture: a swipe is invisible to a screen reader, and this is
            // the only way to delete an entry.
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(endAction.label) {
                        endAction.onClick()
                        onExpandedChange(false)
                        true
                    },
                )
            },
    ) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Box(
                modifier = Modifier
                    .width(RevealWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(AppRadius.sm))
                    .background(endAction.container)
                    .clickable {
                        endAction.onClick()
                        onExpandedChange(false)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        endAction.icon,
                        contentDescription = null,
                        tint = endAction.content,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        endAction.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = endAction.content,
                        modifier = Modifier.padding(top = AppSpacing.xs),
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // The drag value is read inside the layout lambda, not during composition: every
                // delta then invalidates the offset alone instead of recomposing the row.
                .offset {
                    IntOffset((if (dragging) dragOffset else offset.value).roundToInt(), 0)
                }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        // Clamped rather than allowed to stretch: an action that keeps following
                        // the finger past its own width reads as elastic, not as arrived at.
                        val next = ((if (dragging) dragOffset else offset.value) + delta)
                            .coerceIn(-revealPx, 0f)
                        dragOffset = next
                        val past = abs(next) >= commitPx
                        if (past != ticked) {
                            ticked = past
                            if (past) haptics.detent()
                        }
                    },
                    onDragStarted = {
                        dragOffset = offset.value
                        dragging = true
                    },
                    onDragStopped = { velocity ->
                        ticked = false
                        // Hand the finger's last position to the Animatable before it settles, so
                        // the spring starts from the row's own place on screen.
                        offset.snapTo(dragOffset)
                        val open = when {
                            velocity <= -flickPx -> true
                            dragOffset <= -commitPx -> true
                            else -> false
                        }
                        dragging = false
                        offset.animateTo(if (open) -revealPx else 0f, motion.sheet)
                        onExpandedChange(open)
                    },
                ),
        ) {
            content()
            // Sits over the row only while it is open, so a tap closes it instead of reaching the
            // floor link underneath. The exposed action is outside this box and still pressable.
            if (expanded) {
                val closer = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .matchParentSize()
                        .clickable(interactionSource = closer, indication = null) {
                            onExpandedChange(false)
                        },
                )
            }
        }
    }
}
