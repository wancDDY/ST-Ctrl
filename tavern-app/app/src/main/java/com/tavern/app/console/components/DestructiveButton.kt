package com.tavern.app.console.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.rowPressable
import com.tavern.app.console.theme.LocalAppColors

/**
 * A full-width action on a panel: one fill, one border, one label colour per meaning.
 *
 * Actions of the same weight sat in three different shapes on one screen — a bordered outline
 * with a green label, another outline with a black label, and a plain row with no box at all.
 * Read together they looked like three kinds of control. The fill is the page's surface, the
 * border is shared, and only the label carries the meaning: accent for a normal action, error for
 * one that removes something.
 */
@Composable
fun SurfaceActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    color: Color = LocalAppColors.current.action,
) {
    Surface(
        // The same press language as every row in the console: the ripple, clipped to the shape
        // the button is drawn in. A flat highlight was a second language for the same gesture.
        modifier = modifier
            .fillMaxWidth()
            .clip(AppCardShape)
            .rowPressable(onClick = onClick, pressScale = 0.95f),
        shape = AppCardShape,
        // The panel's own surface with a hairline edge: a filled block reads as a
        // warning before the label is read, and surfaceVariant inverts between themes.
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            com.tavern.app.console.theme.AppDimens.hairline,
            MaterialTheme.colorScheme.outline
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                color = color,
            )
        }
    }
}

/**
 * An outlined action that removes something.
 *
 * Material draws a button's press feedback in its content colour, so a red label produced a red
 * flood over the whole button the moment a finger rested on it — the row read as an error state
 * rather than as a press. The label stays red; the feedback is the app's neutral ink, the same
 * one every other row uses.
 */
@Composable
fun DestructiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    SurfaceActionButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        icon = icon,
        color = LocalAppColors.current.error,
    )
}
