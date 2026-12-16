package com.tavern.app.console.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.AppFigures
import com.tavern.app.console.theme.pressScale
import com.tavern.app.console.theme.rowPressable

// A card is a fill, not a frame: an outlined rectangle around every block turned
// the pages into a grid of boxes, and the fill alone already separates a block
// from the page behind it.

/**
 * A block of [ListRow]s. Rows sit straight on the page background with no painted
 * block and no separators between them: a group is delimited by the [SectionLabel]
 * above it and the gap that follows.
 */
@Composable
fun ListGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.fillMaxWidth(), content = content)
}

/**
 * Horizontal list row: leading mark, title with optional subtitle, optional
 * trailing slot. Used for grouped entries where one item owns the full width.
 * Carries no container of its own — wrap rows in a [ListGroup].
 *
 * [leading] replaces the icon when the mark is not a vector (an avatar, a
 * thumbnail); it is measured at whatever size the caller gives it, so a row that
 * needs the platform's list-item weight can pass a 44dp image.
 *
 * [trailing] is capped at [trailingMaxWidth]. Left unbounded, one long status
 * sentence took a third of the row and pushed the title onto three lines, so a
 * chat whose state was "not finished" read as an unbroken paragraph with no
 * separator between it and the next row. The default holds the widest case the
 * console has — a switch, a chevron and an icon button side by side; a row whose
 * trailing is a single status passes something tighter.
 */
@Composable
fun ListRow(
    icon: ImageVector,
    title: String,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    subtitle: String? = null,
    iconBadgeColor: Color? = null,
    // State rows keep the semantic colour of the state they report; the accent on
    // every other leading icon means "this row leads somewhere".
    iconTint: Color? = null,
    leading: (@Composable () -> Unit)? = null,
    trailingMaxWidth: Dp = 132.dp,
    trailing: (@Composable () -> Unit)? = null,
    // Dialogs already carry their own inset; a row there passes 0 so its title sits on the
    // dialog title's edge instead of one gutter further in.
    horizontalPadding: Dp = AppSpacing.lg,
    /**
     * How far the row shrinks while held, or null to decide from what the row answers. A row that
     * only leads somewhere does not move — the ripple already answers the finger — while one that
     * answers a long press does: the shrink says the press is being held and something is coming.
     * Left to the caller it was decided per page, and the same gesture looked different depending
     * on which tab the reader was on.
     */
    pressScale: Float? = null,
) {
    // A row without a second line takes the one-line height, and a row with one takes
    // the two-line height. Padding per case inverted that: the one-line row got 24 and
    // ended up taller than its neighbour with a subtitle, which read as a gap in the
    // list rather than as two kinds of row.
    //
    // A row with an avatar takes the two-line height whether or not it has a subtitle: the mark
    // is 44–48dp and the one-line height left it 4dp of air above and below, which read as a
    // list of thumbnails rather than as list rows.
    val rowHeight = if (!subtitle.isNullOrBlank() || leading != null) {
        AppDimens.rowDouble
    } else {
        AppDimens.rowSingle
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = rowHeight)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.rowPressable(
                        onClick = { onClick?.invoke() },
                        onLongClick = onLongClick,
                        // Full-width row: the shrink is kept at the small end of the ladder so the
                        // leading mark and the trailing slot do not visibly drift toward the middle.
                        // Rows never scale. A list where some rows shrink and others only tint
                        // reads as two kinds of row; the state layer is the one feedback a row has.
                        pressScale = 1f,
                    )
                } else {
                    Modifier
                }
            )
            // The row carries the page gutter itself, and SectionLabel carries the same
            // 16 inside; both therefore land on one edge whether or not the container pads.
            // A row that used a wider inset was the reason titles sat right of the label.
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            leading != null -> leading()
            iconBadgeColor != null -> Box(
                modifier = Modifier
                    .size(AppDimens.iconBadge)
                    .clip(CircleShape)
                    .background(iconBadgeColor.copy(alpha = AppAlpha.iconBadge)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconBadgeColor,
                    modifier = Modifier.size(AppDimens.iconBadgeGlyph)
                )
            }
            else -> Icon(
                imageVector = icon,
                contentDescription = null,
                // The accent marks what the row leads to. A page of grey glyphs reads as
                // disabled, and the icons are how a reader finds the entry they want before
                // reading any of the titles.
                tint = iconTint ?: LocalAppColors.current.accent,
                modifier = Modifier.size(AppDimens.iconInline)
            )
        }
        Spacer(modifier = Modifier.width(AppSpacing.md))
        Column(modifier = Modifier.weight(1f)) {
            // Demibold, the same weight the settings entries carry: a row that
            // opens something and a row that changes it are the same rank, and two
            // weights for one rank made the console look assembled from two apps.
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(AppSpacing.xs))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(AppSpacing.sm))
            Box(
                modifier = Modifier.widthIn(max = trailingMaxWidth),
                contentAlignment = Alignment.CenterEnd
            ) {
                trailing()
            }
        }
    }
}

/**
 * Section label above a group of entries.
 *
 * Muted ink and a step down in size from the rows it names: at the rows' own size the label and the
 * first title under it are two headings at the same rank, and a group of one row then reads as a
 * heading with a subtitle rather than as a list. The accent stays out of it — a group heading is a
 * rank marker, not an action, and colouring every one of them puts the same emphasis on each group
 * as the app reserves for what the reader can press.
 */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    // Pages that already pad their content by the gutter pass 0; carrying the inset
    // here is what keeps a label on the same vertical line as the rows under it.
    horizontalInset: Dp = AppSpacing.lg
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(
            start = horizontalInset,
            end = horizontalInset,
            top = AppSpacing.xl,
            bottom = AppSpacing.sm
        )
    )
}

/**
 * Value tile: a label with the measurement underneath. Cards are reserved for
 * real data — never a wrapper around a decorative icon plus a caption.
 *
 * A tile opens what the reading is about, and every tile in the grid does open something: a row of
 * numbers where one is tappable and its neighbour is not reads as a broken row rather than as a
 * rule. The port opens its own editor, the rest open the page that explains them.
 */
@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    // The whole tile shrinks rather than just its contents: a fill that stays put while the label
    // shrinks inside it reads as the text moving, not as the surface being pressed. Scaling the
    // surface does pull the ripple's origin inward by a fraction of the tile, which is under 5dp
    // on a tile this size.
    val pressSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        modifier = modifier
            .heightIn(min = 72.dp)
            .pressScale(pressSource, 0.95f)
            .clip(AppCardShape),
        interactionSource = pressSource,
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.md, vertical = AppSpacing.md),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(AppSpacing.xs))
            Text(
                text = value,
                // The value is a reading, not a sentence: fixed advance so a port that
                // goes from four digits to five does not shift the tile's edge.
                style = AppFigures.style(MaterialTheme.typography.titleMedium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
