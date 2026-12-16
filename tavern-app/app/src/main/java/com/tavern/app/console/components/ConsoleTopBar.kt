package com.tavern.app.console.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tavern.app.console.ConsoleTask
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.theme.offsetSpring
import com.tavern.app.node.NodeState

private fun compactStatusText(text: String, isRunning: Boolean): String {
    if (!isRunning) {
        return text
    }
    val fraction = Regex("(\\d+)\\s*/\\s*(\\d+)").find(text)
    val percent = fraction?.let {
        val done = it.groupValues[1].toIntOrNull()
        val total = it.groupValues[2].toIntOrNull()
        if (done != null && total != null && total > 0) "${done * 100 / total}%" else null
    }
    return when {
        text.startsWith("正在备份") && percent != null -> "备份 $percent"
        text.startsWith("正在还原") && percent != null -> "还原 $percent"
        text.startsWith("正在备份") -> "备份中"
        text.startsWith("正在还原") -> "还原中"
        else -> text.removePrefix("正在")
    }
}

internal data class TaskIslandDisplay(
    val text: String?,
    val running: Boolean,
    val info: Boolean
)

/**
 * Notice for an update found in the background. The island is one narrow slot, so the text names
 * the version rather than repeating a headline.
 */
internal fun pendingNoticeText(updates: com.tavern.app.update.PeriodicUpdateChecker.PendingUpdates): String? =
    updates.appVersion?.let { "新版本 v$it" }

internal fun resolveTaskIslandDisplay(
    tasks: List<ConsoleTask>,
    doneText: String?,
    versionNoticeText: String?
): TaskIslandDisplay {
    // Two operations at once cannot both be named in one slot, and shortening either one drops
    // the part that identifies it; the count stays true for however many are running.
    val text = when {
        tasks.size > 1 -> "${tasks.size} 个任务进行中"
        tasks.size == 1 -> compactStatusText(tasks[0].label, true)
        else -> doneText ?: versionNoticeText
    }
    return TaskIslandDisplay(
        text = text,
        running = tasks.isNotEmpty(),
        info = tasks.isEmpty() && doneText == null && versionNoticeText != null
    )
}

/**
 * Console home top bar: brand on the left, run state on the right, and the task island in the
 * middle. The island reports work that outlived its page, so tapping it returns to that work.
 *
 * The island sits between the two rather than replacing the run state: the run state answers a
 * different question, and hiding it whenever something was running made the bar look like it had
 * changed meaning rather than gained an item.
 */
@Composable
fun ConsoleTopBar(
    modifier: Modifier = Modifier,
    tasks: List<ConsoleTask> = emptyList(),
    doneNotice: CompletionNotice? = null,
    versionNoticeText: String? = null,
    updateNoticeText: String? = null,
    backupNoticeText: String? = null,
    notificationNoticeText: String? = null,
    onInflightClick: () -> Unit = {},
    onVersionNoticeClick: () -> Unit = {},
    onUpdateNoticeClick: () -> Unit = {},
    onBackupNoticeClick: () -> Unit = {},
    onNotificationNoticeClick: () -> Unit = {}
) {
    val state by NodeState.state.collectAsState()
    val isRunning = state == NodeState.State.RUNNING
    val isStarting = state == NodeState.State.STARTING
    val textColor = MaterialTheme.colorScheme.onBackground
    val appColors = LocalAppColors.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(AppDimens.topBarHeight)
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = AppSpacing.lg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The mark takes the icon ladder's large step: at the extra-large one it
        // outweighed the name beside it, which is the pair the about page sets the
        // proportion for.
        BrandMark(size = AppDimens.iconLg)
        Spacer(modifier = Modifier.width(AppSpacing.sm))
        BrandWordmark(
            style = MaterialTheme.typography.titleLarge,
            color = textColor
        )

        // A pending update outranks the changelog reminder: it is the one the
        // user can act on. Both share the slot, so only one is shown at a time.
        //
        // Four notices share it, and whichever holds it is the one a tap acts on, so the order
        // here is the same order the click below reads.
        val noticeText = updateNoticeText ?: backupNoticeText ?: versionNoticeText
            ?: notificationNoticeText
        val chip = resolveTaskIslandDisplay(
            tasks = tasks,
            doneText = doneNotice?.text,
            versionNoticeText = noticeText
        )

        // The slot keeps a gutter of its own on both sides. A long report has to shrink into an
        // ellipsis rather than grow into the brand name or the run state: those two sit where the
        // reader expects to find them, and a pill that touched either would look like one thing
        // running into another.
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = AppSpacing.md),
            contentAlignment = Alignment.Center
        ) {
            if (chip.text != null) {
                InFlightChipHost(
                    text = chip.text,
                    isRunning = chip.running,
                    isInfo = chip.info,
                    isUpdate = updateNoticeText != null,
                    isNotification = notificationNoticeText != null,
                    completionSuccess = doneNotice?.success,
                    onClick = {
                        if (chip.running) {
                            onInflightClick()
                        } else if (chip.info) {
                            when {
                                updateNoticeText != null -> onUpdateNoticeClick()
                                backupNoticeText != null -> onBackupNoticeClick()
                                versionNoticeText != null -> onVersionNoticeClick()
                                else -> onNotificationNoticeClick()
                            }
                        }
                    },
                    modifier = Modifier.widthIn(max = 200.dp)
                )
            }
        }

        RunStateBadge(
            isRunning = isRunning,
            isStarting = isStarting,
            color = textColor,
        )
    }
}

@Composable
private fun RunStateBadge(
    isRunning: Boolean,
    isStarting: Boolean,
    color: Color,
) {
    val appColors = LocalAppColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        // The colour is animated because the dot is the only thing on the bar that reports the
        // service, and a red-to-green cut in one frame reads as a repaint rather than as the
        // service having come up.
        val dotColor by animateColorAsState(
            targetValue = when {
                isRunning -> appColors.success
                isStarting -> appColors.warning
                else -> appColors.error
            },
            animationSpec = tween(160),
            label = "runStateDot",
        )
        Canvas(modifier = Modifier.size(AppDimens.statusDot)) {
            drawCircle(color = dotColor, radius = size.minDimension / 2)
        }
        Spacer(modifier = Modifier.width(AppSpacing.xs))
        Text(
            text = when {
                isRunning -> "运行中"
                isStarting -> "启动中"
                else -> "已停止"
            },
            style = MaterialTheme.typography.labelMedium,
            color = color.copy(alpha = AppAlpha.onSurfaceTertiary)
        )
    }
}

/**
 * Top-level host for the in-flight chip. Keeps the pill a fixed-height element
 * so the row height does not change while it animates in and out.
 */
@Composable
private fun InFlightChipHost(
    text: String?,
    isRunning: Boolean,
    isInfo: Boolean,
    isUpdate: Boolean,
    /** The permission ask, which is an action like the update notice rather than a summary. */
    isNotification: Boolean,
    completionSuccess: Boolean?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val motion = LocalFluentMotion.current
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = text != null,
            // Deliberately not filling the host: the pill has to be as wide as its own text, and
            // the host is what caps it. Filling made every report the width of the slot, which
            // read as a bar rather than as one item.
            // The slide is a spring so the pill can be interrupted by the next report while it is
            // still arriving; the fade stays a tween, since alpha above 1 clamps and the overshoot
            // would show as a pause at the end.
            enter = fadeIn(animationSpec = tween(140)) +
                slideInVertically(
                    animationSpec = motion.offsetSpring(motion.settle),
                    initialOffsetY = { -it / 2 },
                ),
            exit = fadeOut(animationSpec = tween(140)) +
                slideOutVertically(
                    animationSpec = motion.offsetSpring(motion.settle),
                    targetOffsetY = { it / 2 },
                )
        ) {
            val content = text ?: return@AnimatedVisibility
            val glyphColor = when {
                isRunning -> appColors.accent
                isInfo -> appColors.accent
                completionSuccess == true -> appColors.success
                completionSuccess == false -> appColors.error
                else -> appColors.error
            }
            val completion = completionSuccess != null
            // The island reports four different things in one slot, and a filled
            // plate for each state turned the brand row into a coloured block that
            // changed hue with every operation. The plate stays neutral and the one
            // glyph carries the state.
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    // A slim pill: at the control height it filled the bar's full 56dp and read as
                    // a second bar rather than as a status item.
                    .heightIn(min = AppDimens.controlHeightDense)
                    .clickable(enabled = isRunning || isInfo, onClick = onClick)
                    .padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    completion -> Icon(
                        imageVector = if (completionSuccess == true) {
                            Icons.Outlined.CheckCircle
                        } else {
                            Icons.Outlined.ErrorOutline
                        },
                        contentDescription = null,
                        // The failure mark is the same red as every other warning glyph in the
                        // app, whatever the pill's own tint is.
                        tint = if (completionSuccess == true) {
                            glyphColor
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        modifier = Modifier.size(AppDimens.iconSm)
                    )
                    isInfo -> Icon(
                        imageVector = when {
                            isUpdate -> Icons.Outlined.SystemUpdate
                            isNotification -> Icons.Outlined.NotificationsActive
                            else -> Icons.Outlined.NewReleases
                        },
                        contentDescription = when {
                            isUpdate -> "发现新版本"
                            isNotification -> "开启通知"
                            else -> "查看版本概要"
                        },
                        tint = glyphColor,
                        modifier = Modifier.size(AppDimens.iconSm)
                    )
                    isRunning -> {
                        val inf = rememberInfiniteTransition(label = "inflight_spin")
                        val angle by inf.animateFloat(
                            initialValue = 0f, targetValue = 360f,
                            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
                            label = "inflight_angle"
                        )
                        Icon(
                            imageVector = Icons.Outlined.Sync,
                            contentDescription = "操作进行中",
                            tint = glyphColor,
                            modifier = Modifier
                                .size(AppDimens.iconSm)
                                .graphicsLayer { rotationZ = angle }
                        )
                    }
                }
                Spacer(modifier = Modifier.width(AppSpacing.xs))
                Text(
                    text = content,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (completion) FontWeight.Medium else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * One-shot completion signal shown by the top bar for a couple of seconds
 * after a backup/restore finishes (instead of the chip simply vanishing with
 * no feedback for the user).
 */
data class CompletionNotice(
    val success: Boolean,
    val text: String
)
