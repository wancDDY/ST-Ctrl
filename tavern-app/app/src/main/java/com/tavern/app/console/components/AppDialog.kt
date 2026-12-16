package com.tavern.app.console.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.FluentEasingOut

/**
 * The entrance a dialog does not get from the platform.
 *
 * A Compose dialog is a window that appears whole on its first frame: the scrim, the panel and its
 * text all land at once, which is what makes a confirmation read as a page swap rather than as
 * something opening over the page. The panel is scaled and faded in instead, so the eye has a
 * direction to follow.
 *
 * Applied to the surface the dialog draws, not to a wrapper, so the measurements of that surface
 * are unchanged. A dialog that draws its own body takes the same modifier and gets the same
 * entrance as one built from [AppAlertDialog].
 *
 * The exit is the window closing, which cannot be animated from inside the composition being
 * removed. That is deliberate: a panel fading out under a scrim that stays would read as slower,
 * not smoother.
 */
@Composable
fun Modifier.dialogEnter(): Modifier {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        appear.animateTo(1f, tween(DIALOG_ENTER_MS, easing = FluentEasingOut))
    }
    // The scale starts close to full: a panel that grows from much smaller reads as a new screen
    // arriving, while a dialog is a small thing placed over the one already there.
    return this.graphicsLayer {
        alpha = appear.value
        val scale = DIALOG_ENTER_SCALE + (1f - DIALOG_ENTER_SCALE) * appear.value
        scaleX = scale
        scaleY = scale
    }
}

/**
 * The console's dialog: Material's own layout with [dialogEnter] on its surface.
 *
 * Every parameter is Material's, so a screen tuned against the platform dialog keeps its spacing,
 * its buttons and its scrim. The shape defaults to the console's panel radius instead of Material's
 * 28dp: the dialogs in this app already passed it by hand in most places, and the ones that did not
 * were the only surfaces in the console drawn rounder than the cards behind them.
 */
@Composable
fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = AppPanelShape,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    iconContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    titleContentColor: Color = MaterialTheme.colorScheme.onSurface,
    textContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    tonalElevation: Dp = 0.dp,
    properties: DialogProperties = DialogProperties(),
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier.dialogEnter(),
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = shape,
        containerColor = containerColor,
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = tonalElevation,
        properties = properties,
    )
}

// A tween, not a spring: the panel is drawn inside a window that clips at its own bounds, so any
// overshoot past full size is cut off rather than seen. 200ms is the longest that still lands
// inside the frame where the reader has just looked up.
private const val DIALOG_ENTER_MS = 200
private const val DIALOG_ENTER_SCALE = 0.94f
