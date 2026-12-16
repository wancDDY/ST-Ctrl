package com.tavern.app.console.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.tavern.app.R

// Win11 Fluent palette. "Approximate Mica": solid layers, no translucency blur.

object FluentColors {
    // Light. Accent is a darker teal than the dark-theme accent so accent text and
    // glyphs clear 4.5:1 on the light background; the bright teal of the dark theme
    // is unreadable there.
    val LightBackground = Color(0xFFF3F3F3)
    val LightSurface = Color(0xFFFFFFFF)
    // The surface-container family. Left unset, Material falls back to its own baseline palette,
    // which is lavender-tinted: every menu, dialog and sheet drawn by a Material component came out
    // a different colour from the cards around it.
    val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
    val LightSurfaceContainerLow = Color(0xFFFAFAFA)
    val LightSurfaceContainer = Color(0xFFF5F5F5)
    val LightSurfaceContainerHigh = Color(0xFFEFEFEF)
    val LightSurfaceContainerHighest = Color(0xFFE9E9E9)
    val LightSurfaceVariant = Color(0xFFEBEBEB)
    val LightOnBackground = Color(0xFF1A1A1A)
    val LightOnSurface = Color(0xFF1A1A1A)
    val LightOnSurfaceVariant = Color(0xFF5F5F5F)
    val LightPrimary = Color(0xFF0F766E)
    val LightOnPrimary = Color(0xFFFFFFFF)
    val LightPrimaryContainer = Color(0xFFD5EAE7)
    val LightOnPrimaryContainer = Color(0xFF04302C)
    val LightSecondary = Color(0xFF5F5F5F)
    val LightOnSecondary = Color(0xFFFFFFFF)
    val LightSecondaryContainer = Color(0xFFEBEBEB)
    val LightOnSecondaryContainer = Color(0xFF1A1A1A)
    val LightError = Color(0xFFC42B1C)
    val LightOnError = Color(0xFFFFFFFF)
    val LightErrorContainer = Color(0xFFF9D4D1)
    val LightOnErrorContainer = Color(0xFF4C0A04)
    val LightOutline = Color(0x29000000)
    val LightOutlineVariant = Color(0x0D000000)

    // Dark. Near-black, not black: at #000 there is nothing for a raised surface to
    // rise from, so every card had to be fenced with a shadow, and a shadow on black
    // is invisible anyway. The ladder is three steps of lightness — page #121418,
    // card #1B1E24, plate #252931 — and each step separates on its own. A hairline
    // from DarkOutline / DarkOutlineVariant carries the edge where a component needs
    // one; the shadow is the fallback, not the mechanism.
    //
    // Text is off-white rather than #FFF. At 15:1 the page glares on a panel held at
    // arm's length, and the last two points of contrast buy nothing legible. The
    // secondary grey is a cool one, so it belongs to the same family as the surfaces
    // instead of reading as a neutral dropped onto them.
    val DarkBackground = Color(0xFF121418)
    val DarkSurface = Color(0xFF1B1E24)
    val DarkSurfaceContainerLowest = Color(0xFF121418)
    val DarkSurfaceContainerLow = Color(0xFF171A20)
    val DarkSurfaceContainer = Color(0xFF1B1E24)
    val DarkSurfaceContainerHigh = Color(0xFF20242B)
    val DarkSurfaceContainerHighest = Color(0xFF252931)
    val DarkSurfaceVariant = Color(0xFF252931)
    val DarkOnBackground = Color(0xFFE6E8EC)
    val DarkOnSurface = Color(0xFFE6E8EC)
    val DarkOnSurfaceVariant = Color(0xFFA8AEB8)
    // The accent is a light teal because it does two jobs: a fill with ink on it
    // (switches, the active segment, progress bars) and text on the page. One value
    // has to clear 4.5:1 in both directions, and #5EEAD4 against #121418 is 12.5:1
    // whichever side the text is on, so the same token serves both without a second hue.
    val DarkPrimary = Color(0xFF5EEAD4)
    val DarkOnPrimary = Color(0xFF121418)
    val DarkPrimaryContainer = Color(0xFF04302C)
    val DarkOnPrimaryContainer = Color(0xFF99F6E4)
    val DarkSecondary = Color(0xFFA8AEB8)
    val DarkOnSecondary = Color(0xFF121418)
    val DarkSecondaryContainer = Color(0xFF252931)
    val DarkOnSecondaryContainer = Color(0xFFE6E8EC)
    // A pale red rather than a saturated one: at full saturation the error colour on a
    // near-black page reads as a warning block and outranks the accent it sits beside.
    val DarkError = Color(0xFFFF8A8A)
    val DarkOnError = Color(0xFF3F1010)
    val DarkErrorContainer = Color(0xFF3A1D1F)
    val DarkOnErrorContainer = Color(0xFFF5D5D5)
    // 20% white is a hairline that holds an edge on #121418 (1.98:1) without turning
    // into a drawn box; the variant at 12% is for dividers inside a card.
    val DarkOutline = Color(0x33FFFFFF)
    val DarkOutlineVariant = Color(0x1FFFFFFF)

    // Semantic colors (no M3 slot, consumed via LocalAppColors). The *Container
    // values are the low-alpha pill backgrounds paired with the matching text.
    //
    // Both themes carry their own set: a colour tuned for a white page turns to mud
    // on #121418, which is why the platform's own apps keep a values-night file
    // instead of reusing one set. Warning is the warm end of the scale, which the
    // cool accent leaves free; success is lighter and less saturated than a raw green
    // so it sits beside the pale accent without competing with it.
    val LightSuccess = Color(0xFF1B7A32)
    val LightSuccessContainer = Color(0xFFDCF0E0)
    val LightWarning = Color(0xFFA8480A)
    val LightWarningContainer = Color(0xFFFBE6D4)
    val DarkSuccess = Color(0xFF6FD97F)
    val DarkSuccessContainer = Color(0xFF10301A)
    val DarkWarning = Color(0xFFFFB86B)
    val DarkWarningContainer = Color(0xFF3A2606)

    // One accent, not two. A separate blue for filled actions, held apart so they would
    // not read as chrome, makes the app carry a teal accent and a blue accent at the same
    // time, and the eye reads that as two products stitched together long before it can
    // say why. The accent carries filled actions too, and emphasis comes from the fill and
    // the size rather than from a second hue.
    val LightAction = LightPrimary
    val LightOnAction = LightOnPrimary
    // Read as a label rather than as a block, so it has to clear body-text contrast
    // on the card it sits on.
    val DarkAction = DarkPrimary
    val DarkOnAction = DarkOnPrimary
}

// Dark readout palette. It stays fixed so a plate painted over a dark surface — the image viewer
// and the terminal cards — keeps its ink whatever the page behind it is set to; each value is
// tuned for contrast against LogColors.Plate rather than against the page background. Severities
// sit at a lower saturation than a default terminal scheme so six of them side by side still read
// as one scale. The log board, which sits on the page itself, reads LocalLogPalette instead.

object LogColors {
    val Plate = Color(0xFF16161A)
    val Default = Color(0xFFD4D4D8)
    val Muted = Color(0xFF8A8A93)
    val Error = Color(0xFFDD8F88)
    val Success = Color(0xFF8FBF8F)
    val Warning = Color(0xFFD6BE7E)
    val Info = Color(0xFF86B8D8)
    val Trace = Color(0xFFBBA0CC)
    val Debug = Color(0xFF7FB8B0)
}

/**
 * The log board's plate and line colours, one set per theme.
 *
 * On a light page a dark block reads as a hole cut in the screen, and every severity colour tuned
 * against a near-black plate turns to mud on paper. Each mode carries its own set; every value is
 * at least 4.5:1 against its own plate, which is also what a log has to clear to be read at 11sp.
 */
data class LogPalette(
    val plate: Color,
    val ink: Color,
    val muted: Color,
    val error: Color,
    val success: Color,
    val warning: Color,
    val info: Color,
    val trace: Color,
    val debug: Color,
)

val DarkLogPalette = LogPalette(
    plate = LogColors.Plate,
    ink = LogColors.Default,
    muted = LogColors.Muted,
    error = LogColors.Error,
    success = LogColors.Success,
    warning = LogColors.Warning,
    info = LogColors.Info,
    trace = LogColors.Trace,
    debug = LogColors.Debug,
)

val LightLogPalette = LogPalette(
    plate = Color(0xFFF0F1F2),
    ink = Color(0xFF1A1A1A),
    muted = Color(0xFF5F5F5F),
    error = Color(0xFFB3261E),
    success = Color(0xFF1B6E2E),
    warning = Color(0xFF8A4B08),
    info = Color(0xFF1A5A80),
    trace = Color(0xFF6A4C93),
    debug = Color(0xFF0F6B66),
)

val LocalLogPalette = staticCompositionLocalOf { DarkLogPalette }

// Semantic tokens: supplementary colors consumed by components. Containers are
// kept alongside their foreground so a pill never guesses its own background.

data class AppColors(
    val accent: Color,
    val action: Color,
    val onAction: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val error: Color,
    val errorContainer: Color,
    /**
     * The plate under a selected chip, a chosen option, or a running banner.
     *
     * One wash for every "this one is active" surface. At full strength the accent reads as a
     * warning block and competes with the filled buttons that are actually meant to be pressed,
     * and three different alphas in three screens made one state look like three different
     * things. Text on the wash stays [accent]; the fill is what changes with the state.
     */
    val accentWash: Color = accent.copy(alpha = 0.14f)
)

// The fallback for a composition that never ran AppTheme (a preview, a test). It reads
// the dark tokens rather than its own literals: a second set of values here is how the
// accent default drifted to a teal the theme never painted.
val LocalAppColors = staticCompositionLocalOf {
    AppColors(
        accent = FluentColors.DarkPrimary,
        action = FluentColors.DarkAction,
        onAction = FluentColors.DarkOnAction,
        success = FluentColors.DarkSuccess,
        successContainer = FluentColors.DarkSuccessContainer,
        warning = FluentColors.DarkWarning,
        warningContainer = FluentColors.DarkWarningContainer,
        error = FluentColors.DarkError,
        errorContainer = FluentColors.DarkErrorContainer
    )
}

// Fluent motion spec

val FluentEasing: Easing = CubicBezierEasing(0.2f, 0.6f, 0.2f, 1f)
// Exit/collapse. The previous fast-out curve (0.9, 0.1, 1, 0.2) covered most of the distance in
// the first few frames, so a short block read as the content snapping away rather than folding.
val FluentEasingOut: Easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
// Long moves: gentle decel, avoids slamming.
val FluentEasingMove: Easing = CubicBezierEasing(0.33f, 0f, 0.1f, 1f)

data class FluentMotionSpec(
    val quickMs: Int = 150,
    val normalMs: Int = 250,
    // Opening a block is read, not glanced at: the reader watches where the new content came
    // from. Height now follows the expand spring; this duration remains the nominal value for the
    // tween-driven call sites that have not moved onto that spring.
    val expandMs: Int = 280,
    // Entrance of a page's static blocks, and the step between two of them. Its own tier rather
    // than quick: a block fading in on the same 150ms as a pressed control reads as a flicker.
    val entranceMs: Int = 220,
    val entranceStepMs: Int = 24,

    // Spring tiers. A tween restarts from zero when its target changes mid-flight; a spring keeps
    // the velocity it already has, so a press released before it finishes continues into the
    // return instead of stuttering. Ratios and stiffnesses are fixed by
    // docs/reports/2026-12-11-console-motion-redesign.md 2.1.
    val pressIn: SpringSpec<Float> = spring(dampingRatio = 0.90f, stiffness = 900f),
    val pressOut: SpringSpec<Float> = spring(dampingRatio = 0.80f, stiffness = 600f),
    val settle: SpringSpec<Float> = spring(dampingRatio = 0.78f, stiffness = 500f),
    val sheet: SpringSpec<Float> = spring(dampingRatio = 0.86f, stiffness = 380f),
    // Below 0.9 the vertical expansion overshoots the measured height for a frame or two and the
    // last row of the block is clipped, so this tier stays damped.
    val expand: SpringSpec<Dp> = spring(dampingRatio = 0.92f, stiffness = 240f),
    // Route travel is animated as a Dp offset and its cross-fade as a Float; one SpringSpec is
    // bound to one value type, so the page tier is declared once per type. pageF copies its numbers
    // from page, so retuning the tier is a single edit and the two cannot drift apart.
    val page: SpringSpec<Dp> = spring(dampingRatio = 0.90f, stiffness = 260f),
    val pageF: SpringSpec<Float> = spring(dampingRatio = page.dampingRatio, stiffness = page.stiffness),
    val emphasis: SpringSpec<Float> = spring(dampingRatio = 0.55f, stiffness = 500f),

    val easing: Easing = FluentEasing,
    val easingOut: Easing = FluentEasingOut,
    val easingMove: Easing = FluentEasingMove
)

val LocalFluentMotion = staticCompositionLocalOf { FluentMotionSpec() }

// Win11 type scale (Segoe UI Variable weight mapping). Screens read these via
// MaterialTheme.typography instead of literal fontSize values.
//
// The app name on the about page is the one display element in the console, so the
// scale carries a step above the headings for it.

/**
 * One style factory for the whole scale, on the platform's own typeface.
 *
 * The system face is what the phone sets for itself — a bundled Chinese font costs ten megabytes
 * and looks the same on the devices that already ship something similar. Text keeps a 1.5x line
 * height so Chinese paragraphs breathe; headings take a tighter ratio, because at display sizes 1.5
 * pulls a two-line title apart.
 *
 * Two weights only: regular for text, demibold for headings and for the few labels that have to
 * stand apart. A third weight reads as an accident rather than as emphasis.
 *
 * Tabular figures are on everywhere — every count, floor number and percentage in this app sits in a
 * column, and proportional digits make that column jitter as the values change.
 */
private fun appText(size: Int, weight: FontWeight, ratio: Float): TextStyle = TextStyle(
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = (size * ratio).sp,
    fontFeatureSettings = "tnum",
)

val FluentTypography = Typography(
    headlineLarge = appText(32, FontWeight.SemiBold, 1.25f),
    headlineMedium = appText(26, FontWeight.SemiBold, 1.25f),
    headlineSmall = appText(22, FontWeight.SemiBold, 1.3f),
    titleLarge = appText(18, FontWeight.SemiBold, 1.35f),
    titleMedium = appText(16, FontWeight.SemiBold, 1.4f),
    titleSmall = appText(14, FontWeight.SemiBold, 1.45f),
    bodyLarge = appText(14, FontWeight.Normal, 1.5f),
    bodyMedium = appText(13, FontWeight.Normal, 1.5f),
    bodySmall = appText(12, FontWeight.Normal, 1.5f),
    labelLarge = appText(14, FontWeight.SemiBold, 1.45f),
    labelMedium = appText(12, FontWeight.SemiBold, 1.35f),
    labelSmall = appText(11, FontWeight.Normal, 1.45f)
)

// Brand wordmark face. The app name is set in Rajdhani on every surface that draws
// it, while the rest of the UI keeps the system face: a display font that also ran
// the body copy would read as decoration, and the name alone is what has to be
// recognisable. Its squared, straight-sided forms sit with the mark's plate where
// the previous rounded face read as a second, unrelated lettering. The face ships
// with the app under the SIL Open Font License (attribution in assets/NOTICE); only
// the Bold weight is packaged because the wordmark is never set at another one.
object BrandTypography {
    val family: FontFamily = FontFamily(Font(R.font.rajdhani_bold, FontWeight.Bold))

    // Tighter than the UI face. The wordmark is short, and at display sizes the
    // default tracking pulls its glyph groups apart instead of setting them as one
    // unit. Rajdhani already sets its pairs close, so the value carries over
    // unchanged from the face it replaced.
    private val tracking = (-0.02).em

    // Wordmark styles are taken from the scale above rather than declared here, so
    // the mark keeps the rhythm of the screen it sits on.
    fun wordmark(base: TextStyle): TextStyle = base.copy(
        fontFamily = family,
        fontWeight = FontWeight.Bold,
        letterSpacing = tracking
    )
}

/**
 * Face for readings taken off the running service: port, uptime, memory, core version.
 *
 * These are the only numbers in the app that are read as an instrument rather than as
 * prose, so they are the only ones set in a monospace face. A port that changes width
 * between 8000 and 8080 shifts everything beside it; a fixed advance holds the column.
 */
object AppFigures {
    val family: FontFamily = FontFamily.Monospace

    fun style(base: TextStyle): TextStyle = base.copy(
        fontFamily = family,
        fontFeatureSettings = "tnum"
    )
}

// One ladder for everything Material draws, the same three steps the console's own panels use:
// small parts, controls, surfaces. Left at a single step, every menu and dialog came out at the
// control radius while the card beside it was drawn rounder, and two panels of the same rank did
// not share an edge.
//
// These stay quarter circles. `Shapes` declares its slots as `CornerBasedShape`, and the
// continuous-corner shape is a plain `Shape` — Material's own menus and sheets cannot take it.
// The radii still match, and the two shapes are within a pixel of each other at these sizes; the
// surfaces this app draws itself use `AppCardShape` / `AppPanelShape`.
val FluentShapes = Shapes(
    extraSmall = RoundedCornerShape(AppRadius.sm),
    small = RoundedCornerShape(AppRadius.sm),
    medium = RoundedCornerShape(AppRadius.md),
    large = RoundedCornerShape(AppRadius.lg),
    extraLarge = RoundedCornerShape(AppRadius.lg)
)