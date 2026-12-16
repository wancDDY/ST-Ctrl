package com.tavern.app.console.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.theme.thumbSpring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButtonColors
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.pressScale
import com.tavern.app.console.theme.rememberHaptics

// Shared looks for the controls every page uses. A page that restates one of
// these locally is how the console ended up with three chevron glyphs and two
// dozen hand-written field colour sets.

// The track settles before the thumb's spring does, so the state reads as decided while the thumb
// is still travelling. It was 150 while the thumb was a tween and the two finished together.
private const val SWITCH_TRACK_MS = 160

/**
 * The console's single text-field look: the accent outlines a focused field, a
 * hairline neutral the rest of the time. Text and cursor colours are left at the
 * theme's defaults so a field cannot drift from the same field on another page.
 */
@Composable
fun appTextFieldColors(): TextFieldColors {
    val accent = LocalAppColors.current.accent
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = accent,
        unfocusedBorderColor = MaterialTheme.colorScheme.onBackground.copy(alpha = AppAlpha.subtle),
        cursorColor = accent,
    )
}

/**
 * The toggle the console uses, drawn the way a phone draws one.
 *
 * Sizes follow UISwitch (51 x 31, 27pt thumb): it is what every Chinese app ships on both
 * platforms, so it is the one shape a reader already knows how to work without looking. The track
 * takes the console's accent rather than iOS green, so a switch and a selected tab do not announce
 * themselves in two different colours.
 */
@Composable
fun AppSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trackColor: Color = LocalAppColors.current.accent,
) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    // The thumb is the ink colour of the track it sits on, not a fixed white: the
    // dark track is a pale teal, and a white thumb on it is a shape you cannot see.
    val thumbColor = MaterialTheme.colorScheme.onPrimary
    val motion = LocalFluentMotion.current
    val haptics = rememberHaptics()
    // The tick follows the value, not the tap. A settings row that toggles the same switch when
    // its label is pressed goes through a different handler, and a switch that ticks only when its
    // own thumb is hit reads as the two halves of one control behaving differently.
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(checked) {
        if (settled) haptics.toggle() else settled = true
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = motion.thumbSpring(),
        label = "appSwitchThumb",
    )
    // Held, the thumb stretches toward the side it would move to, the way a phone's switch does:
    // it shows which slot is being taken before the finger lifts. The offset compensates by the
    // same amount so the edge that is not moving stays put.
    val stretch by animateDpAsState(
        targetValue = if (pressed && enabled) 6.dp else 0.dp,
        animationSpec = motion.thumbSpring(),
        label = "appSwitchStretch",
    )
    // The track commits the new state before the thumb arrives. Reversed, the thumb would slide
    // into a slot that still looked like the old one, and the two halves of the control would
    // disagree for the length of the travel.
    val track by animateColorAsState(
        targetValue = when {
            !enabled -> onSurface.copy(alpha = AppAlpha.hairline)
            checked -> trackColor
            else -> onSurface.copy(alpha = 0.12f)
        },
        animationSpec = tween(SWITCH_TRACK_MS),
        label = "appSwitchTrack",
    )
    Box(
        modifier = modifier
            .size(width = 51.dp, height = 31.dp)
            .clip(RoundedCornerShape(AppRadius.pill))
            // Before the background: alpha applied after it dims the thumb and leaves the track at
            // full strength, which is the opposite of what a disabled control should look like.
            .alpha(if (enabled) 1f else 0.55f)
            .background(track)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
            ) {
                onCheckedChange(!checked)
            },
    ) {
        Box(
            modifier = Modifier
                .offset(x = if (checked) thumbOffset - stretch else thumbOffset, y = 2.dp)
                .size(width = 27.dp + stretch, height = 27.dp)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}

/**
 * Outline colours plus the border that has to match them. Restating an outlined
 * button locally means restating the border too, which is how the same control
 * ended up with several edge alphas.
 */
@Composable
fun appOutlinedButtonColors(
    contentColor: Color = LocalAppColors.current.accent,
): ButtonColors {
    val onSurface = MaterialTheme.colorScheme.onSurface
    return ButtonDefaults.outlinedButtonColors(
        contentColor = contentColor,
        disabledContentColor = onSurface.copy(alpha = AppAlpha.disabled),
    )
}

/**
 * Border for [appOutlinedButtonColors]. Drawn at [AppAlpha.strong] of the same
 * colour as the label, so an error-coloured outline always matches its text; the
 * default tracks the colour factory's default so the pair cannot be mismatched.
 */
@Composable
fun appOutlinedButtonBorder(contentColor: Color = LocalAppColors.current.accent): BorderStroke {
    return BorderStroke(AppDimens.hairline, contentColor.copy(alpha = AppAlpha.strong))
}

/**
 * The console's one radio look. Only the selected colour is pinned: the ring of
 * an unselected radio and the disabled states stay at the theme defaults.
 */
@Composable
fun appRadioButtonColors(selectedColor: Color = LocalAppColors.current.accent): RadioButtonColors {
    return RadioButtonDefaults.colors(selectedColor = selectedColor)
}

/**
 * The console's one checkbox look. [uncheckedColor] is set because the box sits
 * on a row background rather than a plain surface in most places.
 */
@Composable
fun appCheckboxColors(
    checkedColor: Color = LocalAppColors.current.accent,
    uncheckedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
): CheckboxColors {
    return CheckboxDefaults.colors(checkedColor = checkedColor, uncheckedColor = uncheckedColor)
}

/**
 * The segmented control's only colour set: the chosen segment is the accent
 * plate with a surface label — the active state, defined once instead of drawn
 * by hand at every call site. The unused segment stays transparent so the plate
 * reads as a selected mark, not as a container.
 */
@Composable
fun appSegmentedControlColors(): SegmentedButtonColors {
    val accent = LocalAppColors.current.accent
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    return SegmentedButtonDefaults.colors(
        activeContainerColor = accent,
        // Ink on the accent plate is onPrimary, not surface: the two match on the light
        // theme and only onPrimary stays readable when the accent is a pale teal.
        activeContentColor = MaterialTheme.colorScheme.onPrimary,
        activeBorderColor = accent,
        inactiveContainerColor = Color.Transparent,
        inactiveContentColor = onSurfaceVariant,
        inactiveBorderColor = onSurface.copy(alpha = AppAlpha.subtle),
        disabledActiveContainerColor = accent.copy(alpha = AppAlpha.subtle),
        disabledActiveContentColor = onSurface.copy(alpha = AppAlpha.disabled),
        disabledActiveBorderColor = Color.Transparent,
        disabledInactiveContainerColor = Color.Transparent,
        disabledInactiveContentColor = onSurface.copy(alpha = AppAlpha.disabled),
        disabledInactiveBorderColor = onSurface.copy(alpha = AppAlpha.hairline),
    )
}

/**
 * The console's one segmented control: equal-width segments, the active one on
 * the accent plate. Material 3's own row and buttons are used underneath, so
 * the control keeps the platform's selection semantics and the shared colours.
 */
@Composable
fun AppSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    // The tick slides in and out with the selection. On a page that also carries switches the
    // movement reads as a second kind of state change; a caller that wants only the plate to
    // move can turn it off.
    showCheckIcon: Boolean = true,
) {
    val haptics = rememberHaptics()
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg)) {
        options.forEachIndexed { index, label ->
            val segmentSource = remember { MutableInteractionSource() }
            SegmentedButton(
                selected = index == selectedIndex,
                onClick = {
                    // Re-selecting the current segment changes nothing, so it does not tick: a
                    // control that answers a no-op teaches the hand that the tick means nothing.
                    // The callback still runs, because a caller may use it to re-run a query.
                    if (index != selectedIndex) haptics.select()
                    onSelect(index)
                },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                colors = appSegmentedControlColors(),
                modifier = Modifier.pressScale(segmentSource, 0.96f),
                interactionSource = segmentSource,
                icon = if (showCheckIcon) {
                    { SegmentedButtonDefaults.Icon(active = index == selectedIndex) }
                } else {
                    {}
                },
                label = { Text(label) },
            )
        }
    }
}


