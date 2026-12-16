package com.tavern.app.console.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tavern.app.backup.BackupScope
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.rowPressable

/**
 * One thing a backup can carry: what it is called, what it contains, and how to read and flip it.
 *
 * The switches and the confirmation summary both walk this list. The summary has to name exactly
 * what the switches say, and two hand-kept copies of the same titles drift apart.
 *
 * Settings and the core's config.yaml share one row: both are "how this install is set up", and a
 * single file is not a choice worth its own switch. They stay two flags underneath so an archive
 * made by an older build still restores.
 */
private class ScopeRowSpec(
    val title: String,
    val detail: (BackupScope) -> String,
    val isOn: (BackupScope) -> Boolean,
    val toggle: (BackupScope) -> BackupScope,
)

private val SCOPE_ROWS = listOf(
    ScopeRowSpec(
        title = "聊天与角色数据",
        detail = { "聊天记录、角色、世界书、记忆、主题与背景" },
        isOn = { it.chats },
        toggle = { it.copy(chats = !it.chats) },
    ),
    ScopeRowSpec(
        title = "角色卡仓库",
        detail = { "仓库里的角色卡与全部版本，存放在应用私有目录" },
        isOn = { it.library },
        toggle = { it.copy(library = !it.library) },
    ),
    ScopeRowSpec(
        title = "扩展程序",
        detail = { "已安装的扩展及其数据" },
        isOn = { it.extensions },
        toggle = { it.copy(extensions = !it.extensions) },
    ),
    ScopeRowSpec(
        title = "设置与配置",
        detail = { "主题、端口、开关、备份计划，与核心的 config.yaml" },
        isOn = { it.appSettings && it.coreConfig },
        toggle = {
            val on = it.appSettings && it.coreConfig
            it.copy(appSettings = !on, coreConfig = !on)
        },
    ),
    ScopeRowSpec(
        title = "包含 API Key",
        detail = { if (it.apiKeys) "备份可完整还原连接配置" else "备份不写入密钥文件" },
        isOn = { it.apiKeys },
        toggle = { it.copy(apiKeys = !it.apiKeys) },
    ),
)

/**
 * The six things a backup can carry, as switches.
 *
 * Shared by the automatic backup screen and the one-off backup page: the same
 * choice governs both, and a reader who ticked something off in one place should
 * not find it back on in the other.
 */
@Composable
internal fun BackupScopeSection(
    scope: BackupScope,
    onBg: Color,
    muted: Color,
    onChange: (BackupScope) -> Unit,
) {
    SCOPE_ROWS.forEach { row ->
        BackupScopeRow(
            title = row.title,
            detail = row.detail(scope),
            checked = row.isOn(scope),
            onBg = onBg,
            muted = muted,
            onToggle = { onChange(row.toggle(scope)) },
        )
    }
    if (scope.isEmpty) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            "一项都没选，备份会停在这里。",
            style = MaterialTheme.typography.labelSmall,
            color = muted
        )
    }
}

/** Titles in the order the switches show them, for a summary that must name the same six. */
internal fun BackupScope.selectedTitles(): List<String> =
    SCOPE_ROWS.filter { it.isOn(this) }.map { it.title }

@Composable
private fun BackupScopeRow(
    title: String,
    detail: String,
    checked: Boolean,
    onBg: Color,
    muted: Color,
    onToggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            // Full-bleed like every other list in the console, with the page gutter carried
            // inside the row. Rounded with the dialog it is drawn in: these rows sit in the backup
            // dialog, and a square band inside a rounded panel reads as a block from elsewhere.
            .clip(AppCardShape)
            .rowPressable(onClick = onToggle)
            .heightIn(min = AppDimens.rowDouble)
            .padding(horizontal = AppSpacing.lg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        // Twelve, not four: the box and the first line of text were close enough to read as one
        // crowded pair, which is what made the rows feel tight even though they were not.
        //
        // The box carries the state on its own. Fading the text to say "off" made five of six
        // rows read as disabled rather than as switched off, and put the faintest type on the
        // page exactly where the reader is looking for the one thing they wanted to turn back on.
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = onBg)
            Spacer(modifier = Modifier.height(4.dp))
            Text(detail, style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}
