package com.tavern.app.console.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import com.tavern.app.console.OptMode
import com.tavern.app.console.SettingsState
import com.tavern.app.console.TabScrollRequest
import com.tavern.app.console.ThemeState
import com.tavern.app.console.components.ListGroup
import com.tavern.app.console.components.SectionLabel
import com.tavern.app.console.components.AppSwitch
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.rowPressable
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import kotlinx.coroutines.launch
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner


@Composable
fun SettingsScreen(
    onNavigate: (String) -> Unit = {}
) {
    val ctx = LocalContext.current
    var notifyOn by remember { mutableStateOf(SettingsState.notifyGenerationEnd()) }
    // Read on resume: the permission is granted on a system page, so it can change while this
    // screen is off-screen and the row has to follow it back.
    var notifyGranted by remember {
        mutableStateOf(com.tavern.app.update.PeriodicUpdateChecker.hasNotificationPermission(ctx))
    }
    val notifyLifecycle = LocalLifecycleOwner.current
    DisposableEffect(notifyLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                notifyGranted =
                    com.tavern.app.update.PeriodicUpdateChecker.hasNotificationPermission(ctx)
            }
        }
        notifyLifecycle.lifecycle.addObserver(observer)
        onDispose { notifyLifecycle.lifecycle.removeObserver(observer) }
    }
    val scope = rememberCoroutineScope()
    val isDark by ThemeState.isDarkMode.collectAsState()
    val appColors = LocalAppColors.current
    val onBg = MaterialTheme.colorScheme.onBackground
    val bg = MaterialTheme.colorScheme.background

    val aboutVer = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "1.0.0"
    } catch (_: Exception) {
        "1.0.0"
    }
    val optMode = SettingsState.optMode()
    val optTier = SettingsState.optTier()
    val factor = SettingsState.currentFactor()
    val renderBudget = when {
        factor <= 0.25 -> "省电渲染"
        factor < 0.5 -> "轻量渲染"
        factor < 0.75 -> "均衡渲染"
        else -> "完整渲染"
    }
    val thermal = SettingsState.thermalLabel()


    val pageScroll = rememberScrollState()
    // A second tap on the tab that is already open returns the page to the top, the same
    // gesture every other tab bar answers.
    val scrollRequest by TabScrollRequest.route.collectAsState()
    LaunchedEffect(scrollRequest) {
        if (scrollRequest == "settings") {
            // Consumed after the scroll, not before: the request is this effect's key, and
            // clearing it first restarts the effect and cancels the animation it just started.
            pageScroll.animateScrollTo(0)
            TabScrollRequest.consume()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(bg)) {
        // Rows are full-bleed and carry their own gutter, so a section reads as a
        // list rather than as an inset card. Only the page heading and the section
        // labels need the gutter applied here.
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(pageScroll)
                .padding(top = AppSpacing.sm, bottom = AppSpacing.xxl)
        ) {
            Column(Modifier.padding(horizontal = AppSpacing.lg)) {
                Text("设置", style = MaterialTheme.typography.headlineSmall, color = onBg)
            }
            SectionLabel("外观")
            ListGroup {
                // Named for what the switch does, not for a category it might belong to: the
                // setting has two states, and a title reading "theme mode" promised a choice of
                // modes that this build does not offer.
                SettingsEntry(
                    title = "深色模式",
                    onClick = { scope.launch { ThemeState.toggle(ctx) } },
                    checked = isDark,
                    onCheckedChange = { scope.launch { ThemeState.toggle(ctx) } }
                )
            }

            SectionLabel("优化")
            ListGroup {
                SettingsEntry(
                    title = "核心优化",
                    onClick = { onNavigate("settings_optimize") }
                )
                SettingsEntry(
                    title = "性能调节",
                    subtitle = (if (optMode == OptMode.AUTO) "智能自动" else optTier.label) +
                        "、${SettingsState.maxOldSpaceMb()}MB、${SettingsState.uvPoolSize()}线程、$renderBudget" +
                        if (thermal != "正常") "、$thermal" else "",
                    onClick = { onNavigate("settings_perf") }
                )
                // A switch rather than a page: the only thing left to choose is whether to be
                // told, and a page for one switch made the choice look more involved than it is.
                // When the system permission is missing the row says so and leads to the page
                // that can grant it, because a switch that cannot post would look broken.
                SettingsEntry(
                    title = "回复提醒",
                    subtitle = if (notifyGranted) {
                        "开启后将在回复写完或中途中断时震动提醒"
                    } else {
                        "通知权限未开启，点此设置"
                    },
                    checked = notifyOn,
                    onCheckedChange = {
                        notifyOn = it
                        SettingsState.setNotifyGenerationEnd(ctx, it)
                        if (it && !notifyGranted) openNotificationSettings(ctx)
                    },
                    onClick = {
                        if (!notifyGranted) openNotificationSettings(ctx)
                    }
                )
            }

            SectionLabel("关于")
            ListGroup {
                SettingsEntry(
                    title = "版本与更新",
                    onClick = { onNavigate("update") }
                )
                SettingsEntry(
                    title = "ST Ctrl v$aboutVer",
                    onClick = { onNavigate("settings_about") }
                )
            }
            Spacer(Modifier.height(AppSpacing.xxl))
        }
    }
}

/**
 * One settings row. The second line is reserved for the row's own value — a live state, a
 * measurement, the current tier — because a list where every row carries a sentence of prose
 * reads as a page of paragraphs with switches in it, and the value the reader came for gets
 * lost among them. A row that only needs a name passes no subtitle.
 *
 * No leading glyph and no trailing arrow: the subtitle already carries the current value, so an
 * arrow would add an element the reference settings screen does without.
 */
@Composable
private fun SettingsEntry(
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
    checked: Boolean? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null
) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onBackground.copy(alpha = AppAlpha.onSurfaceTertiary)
    // Two heights, one per kind of row, so every one-line row in the list is the same
    // height and every two-line row is the same height. Deriving the height from the
    // row's padding instead made the shorter row the taller strip.
    val rowHeight = if (subtitle.isNullOrBlank()) AppDimens.rowSingle else AppDimens.rowDouble
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = rowHeight)
            .rowPressable(onClick = onClick)
            // The same gutter the section label uses. A wider one here put every row's
            // title 8dp right of the label that introduces it.
            .padding(horizontal = AppSpacing.lg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = onSurface)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
        if (checked != null && onCheckedChange != null) {
            Spacer(Modifier.width(AppSpacing.sm))
            // The switch consumes its own taps, so toggling it never opens the sub-page.
            AppSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}


