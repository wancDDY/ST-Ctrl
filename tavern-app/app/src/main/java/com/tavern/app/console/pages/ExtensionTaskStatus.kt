package com.tavern.app.console.pages

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors

/**
 * A running install or update, as the extensions page states it: one line naming the extension.
 *
 * The terminal that listed every step, URL and byte lived on this page and turned a background
 * install into a second screen. The steps belong to the task centre; a reader deciding what to
 * do next here needs the name, and a way to call that run off without stopping the others.
 *
 * [onCancel] is null when the surface already carries the same run's cancel elsewhere, so one
 * task never shows two cancel actions in the same dialog.
 */
@Composable
internal fun ExtensionTaskStatusRow(
    task: ExtensionInstall.Task,
    onCancel: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(AppDimens.iconSm),
            strokeWidth = 2.dp,
            color = LocalAppColors.current.accent,
        )
        Spacer(Modifier.width(AppSpacing.sm))
        Text(
            text = if (task.updateFrom != null) "正在更新 ${task.name}" else "正在安装 ${task.name}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (onCancel != null) {
            TextButton(onClick = onCancel) {
                Text(
                    task.cancelLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
