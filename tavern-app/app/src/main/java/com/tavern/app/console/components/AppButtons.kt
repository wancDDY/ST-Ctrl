package com.tavern.app.console.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.rowPressable
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors

// Buttons follow the emphasis levels the platform's own settings app uses: a
// page's actions are outlined in neutral ink, a dialog's actions are labels with
// no container at all, and the only colour a button carries is the semantic one
// of an action that is about to destroy something. A tinted or filled container
// turns a single action into a block of colour, which is what the accent is kept
// away from — it belongs on switches, the segmented control and progress bars,
// where it says something the user is reading for.

/**
 * A page's action. Outlined rather than filled: the console's pages are settings
 * and lists, and one filled button among them reads as an advertisement.
 * [color] is passed only where the action itself is semantic (a confirmation of
 * something destructive, or a dismissal of an error).
 */
@Composable
fun SoftActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.onSurface,
    icon: ImageVector? = null,
    // A button that answers a tap with a spinner in place is the one place the wait belongs:
    // the reader is looking at the control they just pressed, not at the middle of the page.
    loading: Boolean = false,
) {
    // The panel's own surface with one outline: the outline names the control, and the
    // label carries the meaning. A surfaceVariant fill rose above the page in the dark
    // theme and sank below it in the light one, where the page is already white.
    Surface(
        modifier = modifier
            .heightIn(min = AppDimens.controlHeight)
            .clip(AppCardShape)
            .then(
                if (enabled && !loading) {
                    Modifier.rowPressable(onClick = onClick, pressScale = 0.95f, radius = AppRadius.md)
                } else {
                    // A control that cannot run does not shrink: the scale is the strongest thing
                    // this button says, and spending it on a disabled press claims the action took.
                    Modifier
                }
            ),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(AppDimens.hairline, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
        if (loading) {
            // Same colour as the label. The accent read as a second brand on a control that is
            // not the primary action, and the red of a destructive label already carries its own
            // meaning — the ring should not add a third voice.
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = color,
            )
            // A blank label leaves the ring alone in the box: the word it replaces has already
            // been read, and repeating it beside a turning ring states the same thing twice.
            if (text.isNotEmpty()) Spacer(Modifier.width(AppSpacing.sm))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.padding(end = 4.dp))
        }
        if (text.isNotEmpty()) {
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = color)
        }
        }
    }
}

/**
 * A dialog's confirming action: a label, no container. The accent goes on this one
 * and nowhere else in the row — the platform's own dialogs colour the action that
 * carries the decision and leave the dismissal plain, which is also the only way a
 * pair of containerless labels tells the user which one commits.
 */
@Composable
fun DialogConfirmButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = LocalAppColors.current.accent
) {
    // A floor on the width: these buttons swap their label for a running state, and without it
    // the control grew and shrank under the reader's finger.
    // The ripple follows the button's content colour, so a destructive label drew a red disc
    // behind the text the instant it was held. The label keeps its colour; the press stays neutral.
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.widthIn(min = 88.dp),
        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            // Naming the colour here overrides the button's own disabled tint, so the faded state
            // has to be applied by hand or an action that cannot run still looks available.
            color = if (enabled) color else color.copy(alpha = AppAlpha.disabled)
        )
    }
}

/**
 * A text action that sits inside a card or a row: the retry link on a diagnosis card, the value on
 * a settings row.
 *
 * A TextButton's press is drawn as a pill the width of its minimum, so a four-character link turns
 * into a capsule under the finger and reads as a second button appearing. The highlight here is
 * the app's own row ripple, bounded to the padded text.
 */
@Composable
fun InlineTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = LocalAppColors.current.accent,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Medium,
        color = if (enabled) color else color.copy(alpha = AppAlpha.disabled),
        modifier = modifier
            .rowPressable(enabled = enabled, radius = AppRadius.sm, onClick = onClick)
            .padding(horizontal = AppSpacing.xs, vertical = 2.dp),
    )
}

@Composable
fun DialogDismissButton(
    text: String = "取消",
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceSecondary)
        )
    }
}
