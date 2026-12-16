package com.tavern.app.console.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp

/**
 * Entrance for a block that is already on screen when the page opens, staggered by its position in
 * the group.
 *
 * Only for the first screen's static blocks. A lazy list must not use it: its items enter and leave
 * as the reader scrolls, and replaying the entrance every time one came back read as the list
 * twitching.
 *
 * The delay is capped at six steps. A page with twenty blocks would otherwise spend half a second
 * fading in, and the reader is already looking at the last one by then.
 */
@Composable
fun Modifier.staggeredEntrance(index: Int): Modifier {
    val motion = LocalFluentMotion.current
    var arrived by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { arrived = true }
    val progress by animateFloatAsState(
        targetValue = if (arrived) 1f else 0f,
        animationSpec = tween(
            durationMillis = motion.entranceMs,
            delayMillis = index.coerceIn(0, ENTRANCE_MAX_STEPS) * motion.entranceStepMs,
            easing = motion.easingOut,
        ),
        label = "staggeredEntrance",
    )
    return graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * ENTRANCE_RISE.toPx()
    }
}

// A count, not a duration: how many stagger steps the cap allows.
private const val ENTRANCE_MAX_STEPS = 5
// The travel is a distance of its own, not a step on the spacing scale.
private val ENTRANCE_RISE = 12.dp

// expand is declared over Dp because height offsets are Dp, while the height transitions and
// animateContentSize animate IntSize; the tier's numbers are copied into a matching spec. The fade
// stays a tween: alpha above 1 is clamped, so a spring there would read as a pause at the end.
val FluentMotionSpec.expandSizeSpring: SpringSpec<IntSize>
    get() = spring(dampingRatio = expand.dampingRatio, stiffness = expand.stiffness)

/**
 * Expandable-row entrance: vertical grow + fade. Every in-place reveal in the console consumes
 * this pair, so a row opens the same way on any page.
 */
@Composable
fun FluentMotionSpec.enterExpand(): EnterTransition =
    // Top, not the default bottom: growth anchored at the bottom pulls the content up out of the
    // edge, while anchoring it at the top opens the block downward and pushes what follows it
    // down by the same amount, which is what an expandable row is supposed to look like.
    expandVertically(
        expandFrom = Alignment.Top,
        animationSpec = expandSizeSpring,
    ) + fadeIn(animationSpec = tween(expandMs * 2 / 3, easing = easingOut))

/**
 * Expandable-row collapse: shrink + fade, with the fade finishing before the height does.
 *
 * The content has to be gone before the space it occupied closes, otherwise the rows below sit
 * under a faded rectangle until the layout snaps back.
 */
@Composable
fun FluentMotionSpec.exitShrink(): ExitTransition =
    // The mirror of the entrance: the block closes upward and the rows below come back with it.
    shrinkVertically(
        shrinkTowards = Alignment.Top,
        animationSpec = expandSizeSpring,
    ) + fadeOut(animationSpec = tween(expandMs * 3 / 4, easing = easingOut))

/**
 * Travel for a thumb — switch, segmented control, any control whose handle moves between slots.
 *
 * A spring rather than a tween: a handle that stops dead reads as the state having been swapped
 * rather than thrown, and the small overshoot is what makes the new position legible. The settle
 * tier overshoots by 2%, enough to show arrival without a second bounce, which would read as the
 * tap having missed.
 *
 * The tier itself is declared over Float for the press scaling; a thumb travels in Dp, so the same
 * numbers are copied into a Dp spec here.
 */
fun FluentMotionSpec.thumbSpring(): SpringSpec<Dp> =
    spring(dampingRatio = settle.dampingRatio, stiffness = settle.stiffness)

/**
 * Press-down for a whole card.
 *
 * A card that grows on tap cannot use a tint or a ripple: the shape changes underneath the
 * feedback. Scale reads as the card being pushed in, costs no colour, and settles once.
 */
fun FluentMotionSpec.cardPressSpring(): SpringSpec<Float> = pressIn

/**
 * A tier re-expressed for a pixel offset.
 *
 * SpringSpec is bound to a single value type, so a tier declared over Float or Dp cannot drive
 * slideInVertically or animateItem, which animate IntOffset. Copying the numbers keeps the tier the
 * only place they are written down.
 */
fun FluentMotionSpec.offsetSpring(tier: SpringSpec<*>): SpringSpec<IntOffset> =
    spring(dampingRatio = tier.dampingRatio, stiffness = tier.stiffness)

/**
 * The expand tier re-expressed for a float.
 *
 * The arrow on an expandable row turns through animateFloatAsState while the block it controls
 * grows on `expand`, which is declared over Dp; on different specs the arrow settles first and the
 * content is still opening. Copying the numbers keeps the two on one beat.
 */
fun FluentMotionSpec.expandF(): SpringSpec<Float> =
    spring(dampingRatio = expand.dampingRatio, stiffness = expand.stiffness)
