package com.tavern.app.console.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.rowPressable
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.backup.AutoBackupWorker
import com.tavern.app.backup.BackupScope
import com.tavern.app.console.ConsoleViewModel
import com.tavern.app.console.components.AppSegmentedControl
import com.tavern.app.console.components.AppSwitch
import com.tavern.app.console.components.PageScaffold
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Auto backup as a page of its own.
 *
 * It was a section of the manual backup page, where a schedule that runs on its own read as one
 * more step of the copy the reader starts by hand. The data tab lists it beside that page, the
 * way the two were listed before they were merged.
 */
@Composable
fun AutoBackupScreen(viewModel: ConsoleViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var remindOnly by remember { mutableStateOf(AutoBackupWorker.isRemindOnly(context)) }
    var scope by remember { mutableStateOf(AutoBackupWorker.getScope(context)) }
    val lastBackupMs = remember { AutoBackupWorker.lastBackupMs(context) }
    PageScaffold(title = "自动备份", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "控制台页在前台时定期检查，距上次备份达到间隔就生成一份。" +
                    "备份文件存放在与手动备份相同的位置。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AppSpacing.lg),
            )
            Spacer(modifier = Modifier.height(AppSpacing.md))
            AutoBackupCard(
                modifier = Modifier.padding(horizontal = AppSpacing.page),
                viewModel = viewModel,
                remindOnly = remindOnly,
                onRemindOnly = { on ->
                    remindOnly = on
                    AutoBackupWorker.setRemindOnly(context, on)
                },
                scope = scope,
                onScope = { next ->
                    scope = next
                    AutoBackupWorker.setScope(context, next)
                },
            )
            Text(
                text = if (lastBackupMs > 0L) {
                    "上次备份：" + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                        .format(Date(lastBackupMs))
                } else {
                    "上次备份：无记录"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
            )
        }
    }
}

/**
 * The schedule, edited where it is read.
 *
 * Four settings, each with its label above and its control below, all starting on the same left
 * edge. The segmented control brings that edge with it, so the card carries no horizontal padding
 * of its own — every block inside adds the same one and the rows line up.
 */
@Composable
private fun AutoBackupCard(
    modifier: Modifier = Modifier,
    viewModel: ConsoleViewModel,
    remindOnly: Boolean,
    onRemindOnly: (Boolean) -> Unit,
    scope: BackupScope,
    onScope: (BackupScope) -> Unit,
) {
    val enabled = viewModel.autoBackupEnabled
    val interval = viewModel.autoBackupInterval
    val keep = viewModel.autoBackupMaxKeep
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
        // A floor for the closed state: one line of text in an otherwise empty card read as a
        // stray row rather than as a setting that is switched off.
        modifier = modifier.fillMaxWidth().heightIn(min = 104.dp),
    ) {
        Column(
            modifier = Modifier.padding(vertical = AppSpacing.md),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "自动备份",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (enabled) "到期生成一份，保留最近 $keep 份" else "关闭时不会自动生成",
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                    )
                }
                AppSwitch(
                    checked = enabled,
                    onCheckedChange = { viewModel.setAutoBackup(it) },
                )
            }

            if (enabled) {
                Spacer(modifier = Modifier.height(AppSpacing.lg))
                CardGroupLabel("间隔")
                Spacer(modifier = Modifier.height(AppSpacing.sm))
                // Four options, the last one letting the reader pick the number of days: a
                // schedule that only offers a day, three days or a week is a schedule someone
                // will outgrow, and the field for it already exists below.
                AppSegmentedControl(
                    options = listOf("每天", "3 天", "每周", "自定义"),
                    selectedIndex = when (interval) {
                        1 -> 0
                        3 -> 1
                        7 -> 2
                        else -> 3
                    },
                    onSelect = { index ->
                        viewModel.setAutoBackupInterval(
                            when (index) {
                                0 -> 1
                                1 -> 3
                                2 -> 7
                                else -> 14
                            }
                        )
                    },
                )
                if (interval != 1 && interval != 3 && interval != 7) {
                    Spacer(modifier = Modifier.height(AppSpacing.sm))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StepperButton(
                            icon = Icons.Outlined.Remove,
                            label = "减少",
                            enabled = interval > 1,
                            onClick = { viewModel.setAutoBackupInterval((interval - 1).coerceAtLeast(1)) },
                        )
                        Text(
                            text = "每 $interval 天",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(96.dp),
                        )
                        StepperButton(
                            icon = Icons.Outlined.Add,
                            label = "增加",
                            enabled = interval < 90,
                            onClick = { viewModel.setAutoBackupInterval((interval + 1).coerceAtMost(90)) },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(AppSpacing.lg))
                CardGroupLabel("保留份数")
                Spacer(modifier = Modifier.height(AppSpacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StepperButton(
                        icon = Icons.Outlined.Remove,
                        label = "减少",
                        enabled = keep > 1,
                        onClick = { viewModel.setAutoBackupMaxKeep((keep - 1).coerceAtLeast(1)) },
                    )
                    Text(
                        text = "$keep 份",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(72.dp),
                    )
                    StepperButton(
                        icon = Icons.Outlined.Add,
                        label = "增加",
                        enabled = keep < 30,
                        onClick = { viewModel.setAutoBackupMaxKeep((keep + 1).coerceAtMost(30)) },
                    )
                }

                Spacer(modifier = Modifier.height(AppSpacing.lg))
                CardGroupLabel("内容")
                Spacer(modifier = Modifier.height(AppSpacing.sm))
                // The rows carry the gutter themselves; adding padding here would indent them off
                // the labels above.
                BackupScopeSection(
                    scope = scope,
                    onBg = MaterialTheme.colorScheme.onSurface,
                    muted = muted,
                    onChange = onScope,
                )

                Spacer(modifier = Modifier.height(AppSpacing.lg))
                // Two segmented rows stacked read as one control drawn twice. The mode is a
                // single on/off, so it is a switch, and the only segmented row on the card is the
                // one that actually picks between three things.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "只提醒，不自动备份",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "到期时在首页提示，备份仍要手动开始",
                            style = MaterialTheme.typography.labelSmall,
                            color = muted,
                        )
                    }
                    AppSwitch(checked = remindOnly, onCheckedChange = onRemindOnly)
                }
            }
        }
    }
}

@Composable
private fun CardGroupLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = AppSpacing.lg),
    )
}

@Composable
private fun StepperButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (enabled) {
        LocalAppColors.current.action
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary)
    }
    Surface(
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .size(40.dp)
            .clip(AppCardShape)
            .then(if (enabled) Modifier.rowPressable(onClick = onClick) else Modifier),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
        }
    }
}
