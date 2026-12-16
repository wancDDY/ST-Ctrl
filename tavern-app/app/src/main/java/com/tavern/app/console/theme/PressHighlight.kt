package com.tavern.app.console.theme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.semantics.Role

/**
 * Press feedback for a list row.
 *
 * The row keeps the platform ripple: a flat fill cannot be seen on a long press that is still
 * held, while the ripple spreads from the finger and says the press is being held. The rows
 * reach both screen edges, so the disc is clipped by the row's own rectangle instead of
 * stopping short of the gutter.
 *
 * The colour is the theme's ink, lightened for the dark theme by the same token. The platform
 * default is a dark state layer, which on a black page is darker than the page it is drawn on
 * and looks like no feedback at all.
 */
private const val HIGHLIGHT_ALPHA = 0.10f

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.rowPressable(
    enabled: Boolean = true,
    radius: Dp = Dp.Unspecified,
    onLongClick: (() -> Unit)? = null,
    pressScale: Float = 1f,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Modifier
        // Scaled first, so the highlight below is inside the same layer: drawn outside it, the
        // highlight kept its full size while the control shrank, and stuck out past the border.
        .pressScale(source, pressScale)
        // Drawn over the component's own content, not behind it: several of these controls paint
        // their own fill, and a background layer under it is a layer nobody sees. Only where
        // nothing scales: a control that shrinks on press answers with its size and its fade, and
        // a layer drawn over it would keep the size it had before the press.
        .rowStateLayer(source, enabled, radius, active = pressScale == 1f)
        .then(
            if (onLongClick == null) {
                Modifier.clickable(
                    enabled = enabled,
                    interactionSource = source,
                    indication = null,
                    onClick = onClick,
                )
            } else {
                // A row that offers a long press has to be built with combinedClickable: keeping
                // clickable and adding a second gesture detector on the same node left the long
                // press to whichever won the pointer, which is not stable across rows.
                Modifier.combinedClickable(
                    enabled = enabled,
                    interactionSource = source,
                    indication = null,
                    onClick = onClick,
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    },
                )
            }
        )
}

/**
 * Press feedback for a row that picks one of several.
 *
 * Same 10% ink layer and the same timing as [rowPressable] — one token for both, or a pick-one
 * row answers the finger differently from a navigation row beside it. The node is a radio rather
 * than a button: a screen reader says whether this is the chosen one, and the group around the
 * rows says how many there are. The platform's own selectable indication is left off for the
 * reason the ripple is: it is drawn outside the control, on a colour that does not follow the
 * theme's ink.
 */
fun Modifier.rowSelectable(
    selected: Boolean,
    enabled: Boolean = true,
    radius: Dp = Dp.Unspecified,
    role: Role? = Role.RadioButton,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    Modifier
        .rowStateLayer(source, enabled, radius)
        .selectable(
            selected = selected,
            enabled = enabled,
            role = role,
            interactionSource = source,
            indication = null,
            onClick = onClick,
        )
}

/**
 * The 10% ink layer a row draws while it is held.
 *
 * [active] is false for a control that answers the press by shrinking: its size is the answer,
 * and a layer drawn at the size it had before the press is the mismatch this exists to avoid.
 */
@Composable
private fun Modifier.rowStateLayer(
    source: MutableInteractionSource,
    enabled: Boolean,
    radius: Dp,
    active: Boolean = true,
): Modifier {
    val ink = MaterialTheme.colorScheme.onSurface
    val pressed by source.collectIsPressedAsState()
    val highlight by animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = tween(if (pressed) 40 else 160),
        label = "pressHighlight",
    )
    return drawWithContent {
        drawContent()
        if (active && highlight > 0f) {
            // Rounded by the caller's own radius. A plain rectangle ran its corners square over
            // the rounded border of every card-shaped control it was drawn on.
            val r = if (radius == Dp.Unspecified) 0f else radius.toPx()
            drawRoundRect(
                color = ink.copy(alpha = HIGHLIGHT_ALPHA * highlight),
                size = size,
                cornerRadius = CornerRadius(r, r),
            )
        }
    }
}
