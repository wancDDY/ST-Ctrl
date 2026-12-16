package com.tavern.app.console.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.tavern.app.console.theme.LocalAppColors

/**
 * The console's one progress bar.
 *
 * Every screen that shows progress takes this one, so the height, the colour and the track are
 * the same wherever the waiting happens: an import, a model download, an archive being unpacked.
 *
 * [progress] null draws the indeterminate form, for work with no countable total.
 */
@Composable
fun AppProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(percent = 50)
    val bar = Modifier
        .fillMaxWidth()
        .height(4.dp)
        .clip(shape)
    val track = LocalAppColors.current.action.copy(alpha = 0.16f)
    if (progress == null) {
        LinearProgressIndicator(
            modifier = bar,
            color = LocalAppColors.current.action,
            trackColor = track,
        )
    } else {
        // The bar keeps Material's own spec. This version's LinearProgressIndicator takes no
        // animationSpec, and driving it from an animated Float would put two smoothings in series:
        // the indicator would interpolate toward a value that was itself still moving.
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = bar,
            color = LocalAppColors.current.action,
            trackColor = track,
        )
    }
}

/** [AppProgressBar] with the line that says what is being counted, above it. */
@Composable
fun AppProgressLine(
    label: String,
    progress: Float?,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        AppProgressBar(progress)
    }
}
