package com.tavern.app.console.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.LocalAppColors
import androidx.compose.ui.unit.Dp

/** A progress bar with fully rounded ends (pill shape).
 *  Pass [progress] 0..1 for determinate, or null for an indeterminate sweep. */
@Composable
fun RoundedProgressBar(
    modifier: Modifier = Modifier,
    progress: Float? = null,
    color: Color = LocalAppColors.current.accent,
    trackColor: Color = color.copy(alpha = AppAlpha.tint),
    height: Dp = AppDimens.progressBar
) {
    val radius = height / 2

    if (progress != null) {
        // Linear and short: a percentage is a fact, not a movement. Easing it would make the bar
        // arrive before the number does, and a spring would overshoot into a value that was never
        // reported.
        val animated by animateFloatAsState(
            targetValue = progress.coerceIn(0f, 1f),
            animationSpec = tween(240, easing = LinearEasing)
        )
        Box(
            modifier = modifier
                .height(height)
                .fillMaxWidth()
                .clip(RoundedCornerShape(radius))
                .background(trackColor)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animated)
                    .background(color)
            )
        }
    } else {
        // A segment travelling across the track, not a bar that grows and shrinks: the latter
        // reverses direction twice a second and reads as the control bouncing rather than as work
        // in progress. The track is measured so the segment can start fully off one edge.
        val infinite = rememberInfiniteTransition(label = "indeterminate")
        val shift by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sweep"
        )
        BoxWithConstraints(
            modifier = modifier
                .height(height)
                .fillMaxWidth()
                .clip(RoundedCornerShape(radius))
                .background(trackColor)
        ) {
            val segment = maxWidth * 0.35f
            Box(
                modifier = Modifier
                    .height(height)
                    .width(segment)
                    .offset(x = (maxWidth - segment) * shift)
                    .background(color)
            )
        }
    }
}
