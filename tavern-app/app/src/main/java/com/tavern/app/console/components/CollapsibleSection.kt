package com.tavern.app.console.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.theme.expandSizeSpring
import com.tavern.app.console.theme.rowPressable
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.AppDimens

@Composable
fun CollapsibleSection(label: String, content: String) {
    var expanded by remember { mutableStateOf(false) }
    val motion = LocalFluentMotion.current
    val shape = AppCardShape
    val preview = content.take(60).replace("\n", " ") + if (content.length > 60) "…" else ""
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = AppAlpha.disabled),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            // The header runs edge to edge so its ripple follows the card's own
            // corners. Insetting it (as it was) left the inner radius concentric
            // with nothing, which is what made the ripple look off.
            // Full-width header, so the shrink stays at the small end of the ladder: the
            // label and the chevron move inward by a few points and no more.
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .rowPressable(
                                                onClick = { expanded = !expanded }
                    )
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceSecondary)
                )
                ExpandChevron(
                    expanded = expanded,
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.disabled),
                    modifier = Modifier.size(AppDimens.iconMd)
                )
            }
            // One block owns the height. Two AnimatedVisibility blocks ran their size springs the
            // opposite way on collapse, so on the frames where the heights crossed both lines sat
            // on screen at once and the text read twice. A single Text that swaps its content and
            // lets animateContentSize move the height keeps one line legible at every frame: the
            // body is clipped away as the block closes instead of being cross-faded.
            Text(
                text = if (expanded) content else preview,
                style = if (expanded) {
                    MaterialTheme.typography.bodySmall
                } else {
                    MaterialTheme.typography.labelSmall
                },
                color = MaterialTheme.colorScheme.onSurface.copy(
                    alpha = if (expanded) AppAlpha.onSurfaceSecondary else AppAlpha.onSurfaceTertiary
                ),
                maxLines = if (expanded) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(motion.expandSizeSpring)
                    .padding(start = AppSpacing.lg, end = AppSpacing.lg, bottom = AppSpacing.md)
            )
        }
    }
}
