package com.tavern.app.console.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tavern.app.console.AgentClient
import com.tavern.app.console.components.InlineTextAction
import com.tavern.app.console.components.appTextFieldColors
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing

/**
 * One block of the diagnosis pane.
 *
 * Every block on that pane shares this frame — title row with its action on the right, a summary
 * under it, then whatever the block carries — so the pane reads as one list of cards rather than
 * a mix of cards and loose text.
 */
@Composable
internal fun DiagnosisCard(
    title: String,
    summary: String,
    modifier: Modifier = Modifier,
    summaryColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
    action: (@Composable () -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                action?.invoke()
            }
            Spacer(Modifier.height(AppSpacing.xs))
            Text(
                summary,
                style = MaterialTheme.typography.labelSmall,
                color = summaryColor,
            )
            content?.invoke(this)
        }
    }
}

/**
 * What the recall check found, in one line. The percentage is the whole point, so it goes last
 * and carries the sample size beside it: "85%" of nothing would be a promise.
 */
internal fun probeNote(probe: AgentClient.ProbeResult?): String = when {
    probe == null -> "用聊天原句检索，检查能否找回原楼层。"
    probe.reason == "too_short" -> "消息不足，整理后再测。"
    probe.checked == 0 -> "暂无可测内容。"
    // The limit is the search's result window, not the first six samples: each sampled turn is
    // searched on its own, and a hit means it landed inside that window.
    else -> "抽 ${probe.checked} 段原句检索，${probe.hits} 段出现在前 ${probe.limit} 条结果内（${probe.rate}%）。"
}

/**
 * The floors a pass stepped over. They are past the watermark, so without a rewind the only way
 * to read them again is to wipe the archive.
 */
@Composable
internal fun SkippedCard(count: Int, from: Int, to: Int, running: Boolean, onRun: () -> Unit) {
    DiagnosisCard(
        title = "被跳过的楼层",
        summary = buildString {
            append("有 $count 层没能整理：那一轮的回答里没有可用的条目。")
            if (from >= 0 && to >= 0) {
                // The range, the reason and the fact that it will not be retried: without all
                // three the card reads as a chat that is fully organised, and the reader keeps
                // waiting for a gap that will not fill itself.
                append("第 ${from + 1}–${to + 1} 层模型回了说明、没有按档案格式给内容，已跳过。")
            }
            append("这些楼层未记录，重读会从最早的那一层开始，已经整理的部分按正文去重。")
        },
        action = {
            InlineTextAction(
                text = if (running) "整理中…" else "重读",
                enabled = !running,
                onClick = onRun,
            )
        },
    )
}

/**
 * How much of the archive a reworded question can still reach, and the one action that raises it.
 *
 * One call repairs a batch of twenty rows, so the count is shown beside the button: a bare number
 * reads as a free tidy-up, and this is a paid pass.
 */
@Composable
internal fun CueCard(
    chat: AgentClient.ChatMemory,
    running: Boolean,
    onRun: () -> Unit,
) {
    val missing = (chat.liveEntries - chat.cuedEntries).coerceAtLeast(0)
    DiagnosisCard(
        title = "按意思匹配",
        summary = "有 $missing 条只能按字面匹配。补齐后可按意思检索；" +
            "每次 20 条，共约 ${(missing + 19) / 20} 次模型调用。",
        action = if (missing > 0) {
            {
                InlineTextAction(
                    text = if (running) "整理中…" else "补齐",
                    enabled = !running,
                    onClick = onRun,
                )
            }
        } else {
            null
        },
    )
}

/**
 * The excerpt search, asked directly. One tap runs the same ranking the prompt uses — people on
 * stage, place, recency — so the lines shown are the lines the model would have been given.
 */
@Composable
internal fun MemoryTestCard(
    search: AgentClient.MemorySearch?,
    preview: AgentClient.MemoryPreview?,
    searching: Boolean,
    onSearch: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    DiagnosisCard(
        title = "记忆测试",
        summary = "输入一句话，查看会带入哪些原文。",
        action = {
            InlineTextAction(
                text = if (searching) "正在检索…" else "检索",
                enabled = !searching && text.isNotBlank(),
                onClick = { onSearch(text) },
            )
        },
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("问题") },
            placeholder = { Text("输入一句话") },
            singleLine = true,
            colors = appTextFieldColors(),
            modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm),
        )
        val found = search ?: return@DiagnosisCard
        Spacer(Modifier.height(AppSpacing.xs))
        Text(
            sceneLine(found),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (found.lines.isEmpty()) {
            Text(
                // The empty answer is about the words, not about the archive: this half matches
                // the question's own words against the turns. Saying only "not found" reads as
                // "that never happened", which is how a paraphrase gets taken for a gap.
                "没有匹配到原文。这一段按字面匹配，问句里要有原文用过的词。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        found.lines.forEach { line ->
            Text(
                line,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
        // The passages above answer half the question. The other half — the rows a paraphrase has
        // to reach, and who was let in on them — only shows in the block itself.
        preview?.takeIf { it.chars > 0 }?.let { shown ->
            Spacer(Modifier.height(AppSpacing.sm))
            Text(
                "这一轮会带进 " + shown.entries + " 条记忆、" + shown.excerpts + " 段原文，共 " +
                    shown.chars + " 字",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = AppSpacing.xs)
                    .heightIn(max = 320.dp),
                shape = AppCardShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(AppSpacing.sm),
                ) {
                    Text(
                        shown.block,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
        if (preview != null && preview.block.isBlank()) {
            Spacer(Modifier.height(AppSpacing.sm))
            Text(
                "这句话没有带进任何记忆。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
