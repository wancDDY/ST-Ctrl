package com.tavern.app.console.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.theme.pressScale
import com.tavern.app.console.theme.rememberHaptics

/** One destination in the bar: the route it navigates to and how it is drawn. */
data class BottomBarTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

// The pill wraps the icon and the label rather than the icon alone. Material's 64x32 indicator
// behind a 20dp glyph left most of it empty and read as a dot that happened to sit under the tab;
// Fixed rather than derived from the item width: the pill marks where the selection is, and a
// pill that grew with the bar would read as a progress fill. Sized to sit behind the icon alone,
// so the label underneath keeps its own colour instead of being covered by the highlight.
private val PillWidth = 64.dp
// Measured against the drawn glyph, not the icon's 24dp box: the box carries its own padding, so a
// pill sized to the box leaves a wide margin above the glyph and none below it. These two put the
// glyph's ink on the pill's centre line and still leave the label clear — this bar is 64dp tall,
// shorter than the platform bar the 32dp indicator was designed for.
private val PillHeight = 32.dp
private val IconTopInset = 4.dp

/**
 * The tab bar, kept out of [ConsoleNavHost]'s own scope.
 *
 * Its height follows the keyboard, and the inset it reads is a snapshot value that changes on every
 * frame of the keyboard's animation. Read in the host's body, each of those frames recomposed the
 * whole console — the page, its lists and the task island — while the reader was only waiting for a
 * field to come above the keyboard.
 *
 * Drawn here rather than with Material's NavigationBar for one reason: the platform indicator
 * scales in place under each label, which makes four tabs read as four separate buttons. One pill
 * travelling between the four slots says they are one control with four positions.
 */
@Composable
fun ConsoleBottomBar(
    tabs: List<BottomBarTab>,
    selectedTabRoute: String?,
    onSelect: (BottomBarTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Under adjustResize the window shrinks for the keyboard, so the bar ends up sitting on top of
    // the field and reads as if it followed it. Collapsed while the keyboard is up, the way chat
    // apps behave.
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // The bar draws edge to edge, so its height has to leave the system's bottom inset on top of
    // the space the tabs need.
    val navigationBottom = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    val motion = LocalFluentMotion.current
    val barHeight by animateDpAsState(
        // A tween rather than a spring: the bar has to track the keyboard's own animation frame by
        // frame, and an overshoot would leave it detached from the window edge for part of it.
        // The duration is the normal tier because the keyboard rises over 250-300ms; at 180 the bar
        // finished first and left a strip of empty page that the keyboard then filled.
        targetValue = if (imeVisible) 0.dp else AppDimens.navBarHeight + navigationBottom,
        animationSpec = tween(motion.normalMs, easing = motion.easing),
        label = "navBarHeight",
    )

    val haptics = rememberHaptics()
    val accent = LocalAppColors.current.accent
    val wash = LocalAppColors.current.accentWash
    val selectedIndex = tabs.indexOfFirst { it.route == selectedTabRoute }.coerceAtLeast(0)
    // Started at the current tab, not at zero: a bar that slid in from the first slot on every
    // entry would announce a move that never happened.
    val slot = remember { Animatable(selectedIndex.toFloat()) }
    LaunchedEffect(selectedIndex) {
        if (slot.value != selectedIndex.toFloat()) {
            slot.animateTo(selectedIndex.toFloat(), motion.settle)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
            .background(MaterialTheme.colorScheme.surface),
    ) {
        // Zero-height while the keyboard is up, and a slot width is a division by the tab count:
        // either one at zero would crash the frame rather than just draw nothing.
        if (barHeight > 0.dp && tabs.isNotEmpty()) {
            // Capped at the bar's own height so the pill and the labels stay above the system
            // gesture inset, which is part of the outer box but not of the tab row.
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppDimens.navBarHeight)
                    .align(Alignment.TopCenter),
            ) {
                val slotWidth = maxWidth / tabs.size
                Box(
                    modifier = Modifier
                        .offset(x = slotWidth * slot.value + (slotWidth - PillWidth) / 2, y = IconTopInset)
                        .size(PillWidth, PillHeight)
                        .background(wash, RoundedCornerShape(AppRadius.pill)),
                )
                Row(modifier = Modifier.fillMaxSize().selectableGroup()) {
                    tabs.forEachIndexed { index, tab ->
                        val selected = index == selectedIndex
                        val source = remember { MutableInteractionSource() }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .selectable(
                                    selected = selected,
                                    interactionSource = source,
                                    // No ripple. An unbounded one is computed from the slot, which
                                    // is 300px wide here, so it drew a disc across two tabs; a
                                    // bounded one would fill the whole cell and read as a second
                                    // selection state. The bar answers with the shrink below and
                                    // with the pill moving, which are the two things it is for.
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = {
                                        // Only a move ticks: re-pressing the tab already open is a
                                        // no-op for the hand even when the page scrolls to top.
                                        if (!selected) haptics.select()
                                        onSelect(tab)
                                    },
                                )
                                // Stronger than a list row: a tab is a small target and the shrink is
                                // the only thing that answers the finger before the pill moves.
                                .pressScale(source, 0.90f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = null,
                                tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(AppDimens.iconMd),
                            )
                            // Measured from the pill, not from the icon: the label has to clear
                            // the highlight, and the highlight extends past the icon's own box.
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
