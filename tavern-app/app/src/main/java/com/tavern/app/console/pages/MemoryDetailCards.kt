package com.tavern.app.console.pages

import com.tavern.app.console.components.InlineTextAction
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.tavern.app.console.AgentClient
import com.tavern.app.console.components.CollapsibleSection
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing

// The cards the detail page stacks above its timeline: the current state, the digest, pinned rows and the edit log.

/**
 * The state the model is told about the present, slot by slot. A value is only useful if the
 * reader can tell when it became true, so every row carries the floor it started at.
 */
@Composable
internal fun StateCard(state: AgentClient.MemoryState, onSource: (Int, Int) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("当前状态", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text(
                    if (state.source == "ledger") "按聊天内容推断" else "按整理结果",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(AppSpacing.xs))
            if (state.time.isNotEmpty() || state.location.isNotEmpty()) {
                Row {
                    StateField("时间", state.time, Modifier.weight(1f))
                    Spacer(Modifier.width(AppSpacing.sm))
                    StateField("地点", state.location, Modifier.weight(1f))
                }
                Spacer(Modifier.height(AppSpacing.xs))
            }
            val cast = castOnly(state.present)
            if (cast.isNotEmpty()) {
                StateHeading("在场")
                Text(cast.joinToString("、"), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(AppSpacing.xs))
            }
            StateFacts("人物", state.people, onSource)
            StateFacts("物品", state.items, onSource)
            StateFacts("着装", state.wear, onSource)
            StateFacts("约定", state.promises, onSource)
            StateFacts("关系", state.relations, onSource)
        }
    }
}
/**
 * The cast list as the model wrote it carries the room and descriptions of people as well as
 * names. A phrase of five characters or more is a description, and one ending in a place word
 * names where the scene stands, so neither belongs beside the people standing in it.
 */
internal fun castOnly(names: List<String>): List<String> = names.map { it.trim() }.filter { name ->
    name.length in 2..4 && "内里外中上下边口".indexOf(name.last()) < 0
}
@Composable
internal fun StateField(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.ifBlank { "未记录" }, style = MaterialTheme.typography.bodyMedium)
    }
}
@Composable
internal fun StateHeading(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable
internal fun StateFacts(title: String, facts: List<AgentClient.MemoryFact>, onSource: (Int, Int) -> Unit) {
    if (facts.isEmpty()) return
    StateHeading(title)
    facts.forEach { fact ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .then(
                    if (fact.from >= 0) {
                        // The plate behind this row is rounded, so the feedback is clipped to match it
                        // rather than squaring off inside it.
                        Modifier
                            .clip(RoundedCornerShape(AppRadius.sm))
                            .clickable { onSource(fact.from, fact.to) }
                    } else {
                        Modifier
                    },
                ),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(fact.title, style = MaterialTheme.typography.bodyMedium)
                if (fact.note.isNotEmpty()) {
                    Text(
                        fact.note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (fact.from >= 0) {
                Text(
                    floorLabel(fact.from, fact.to, fact.seen, fact.conflict),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (fact.conflict) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
    Spacer(Modifier.height(AppSpacing.xs))
}
/**
 * Floors are stored zero-based; the reader counts messages from one. `seen` is the floor the value
 * was last confirmed at, so a slot nobody has restated for a long stretch reads as older than the
 * scene; `conflict` marks two writers that disagreed at the same floor and both versions were kept.
 */
internal fun floorLabel(from: Int, to: Int, seen: Int, conflict: Boolean): String {
    val range = if (to >= 0) "第 ${from + 1}–${to + 1} 层" else "第 ${from + 1} 层起"
    val parts = mutableListOf(range)
    if (seen > from) parts += "第 ${seen + 1} 层确认"
    if (conflict) parts += "并存"
    return parts.joinToString("，")
}
/** The floors a digested row covers, as a prefix the eye can scan past. */
internal fun floorHead(from: Int, to: Int): String = when {
    from < 0 -> ""
    to >= from -> "第 ${from + 1}–${to + 1} 层｜"
    else -> "第 ${from + 1} 层起｜"
}
@Composable
internal fun DigestCard(detail: AgentClient.MemoryDetail) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            if (detail.arcs.isNotEmpty()) {
                // Reference material, read once at most. Open by default it pushed the timeline
                // — the thing this page exists for — below the fold on every visit.
                CollapsibleSection(
                    label = "更早的经过（${detail.arcs.size} 段）",
                    content = detail.arcs.joinToString("\n\n") { arc -> floorHead(arc.from, arc.to) + arc.text },
                )
                Spacer(Modifier.height(AppSpacing.sm))
            }
            Text("最近经过", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(AppSpacing.xs))
            Text(
                detail.digest.ifBlank { "尚无摘要。整理后显示聊天经过。" },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (detail.summaries.isNotEmpty()) {
                Spacer(Modifier.height(AppSpacing.sm))
                CollapsibleSection(
                    label = "分段摘要（${detail.summaries.size} 段）",
                    content = detail.summaries.takeLast(12)
                        .joinToString("\n\n") { row -> floorHead(row.from, row.to) + row.text },
                )
            }
            val stats = buildList {
                add("${detail.entries.size} 条记忆")
                if (detail.scenes.isNotEmpty()) add("${detail.scenes.size} 段")
                if (detail.attributes.isNotEmpty()) add("${detail.attributes.size} 条属性")
                detail.entities.count { it.kind == "person" }.takeIf { it > 0 }?.let { add("$it 个人物") }
                detail.entities.count { it.kind == "place" }.takeIf { it > 0 }?.let { add("$it 个地点") }
            }.joinToString("｜")
            Spacer(Modifier.height(AppSpacing.xs))
            Text(
                stats,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (detail.incompatibleSchema != null) {
                Spacer(Modifier.height(AppSpacing.sm))
                Text(
                    "这份记忆由更新的应用版本写入，当前版本只读取不写入；要整理它，请先更新应用。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (detail.damagedFile != null) {
                Spacer(Modifier.height(AppSpacing.sm))
                // The counts above read zero for two different reasons; this is the one that
                // means something was there and no longer is.
                Text(
                    "档案损坏，原文件已保留为 " + detail.damagedFile + "，重新整理会另建一份。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(AppSpacing.sm))
            // Never more floors than the chat has: the watermark can sit past the end until a pass
            // or an injection rewinds it.
            val organised = minOf(detail.lastIndex + 1, detail.messageCount)
            val progress = when {
                detail.lastIndex < 0 -> "还没开始记"
                detail.pending > 0 -> "记到第 $organised 层，还差 ${detail.pending} 层"
                else -> "记到第 $organised 层"
            }
            Text(
                "共 ${detail.messageCount} 层，$progress" +
                    if (detail.updatedAt > 0) "，更新于 " + formatTime(detail.updatedAt) else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // What the pass holds back, counted apart from what is pending. The last exchange is
            // still being written, so it is not work waiting for a button; it joins the next read
            // once a new message arrives.
            val tail = detail.messageCount - detail.lastIndex - 1 - detail.pending
            if (tail > 0) {
                Spacer(Modifier.height(AppSpacing.xs))
                Text(
                    "末尾 $tail 条等新消息",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
/** Counts shown next to the timeline heading: the page should say how much it is holding. */
internal fun timelineCount(detail: AgentClient.MemoryDetail): String {
    val parts = mutableListOf("${detail.entries.size} 条记忆")
    if (detail.scenes.isNotEmpty()) parts += "${detail.scenes.size} 段"
    return parts.joinToString("，")
}
/**
 * The rows the reader pinned. They are also in the timeline below, but a pinned row is the one
 * thing that must not be missed, and a reader who pinned it should not have to scroll to find out
 * whether it is still there.
 */
@Composable
internal fun PinnedCard(
    entries: List<AgentClient.MemoryEntry>,
    onUnpin: (AgentClient.MemoryEntry) -> Unit,
    onSource: (Int, Int) -> Unit,
    onAdd: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("固定的记忆", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onAdd,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text("添加记忆", style = MaterialTheme.typography.labelSmall)
                }
            }
            // Empty, the card only has to offer the way to add one. The explanation belongs beside
            // rows it applies to, not on a card with nothing in it.
            if (entries.isNotEmpty()) {
                Text(
                    "固定记忆不参与淘汰；整理未记录的内容可在此手动补充。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(AppSpacing.xs))
            entries.forEach { entry ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(entry.text, style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (entry.from >= 0) {
                            Text(
                                if (entry.to > entry.from) {
                                    "第 ${entry.from + 1}–${entry.to + 1} 层"
                                } else {
                                    "第 ${entry.from + 1} 层"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(AppRadius.sm))
                                    .clickable { onSource(entry.from, entry.to) },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = { onUnpin(entry) },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text("取消固定", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
/**
 * What changed recently and what the reader asked to forget. A pass retires rows on its own and a
 * reader deletes them by hand; before this card neither event left a trace on the page, so a row
 * that vanished looked like a bug rather than a decision.
 */
@Composable
internal fun EditsCard(
    journal: List<AgentClient.MemoryJournalRow>,
    forgotten: List<String>,
    onUndo: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("最近的改动", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                if (journal.isNotEmpty()) {
                    InlineTextAction(text = "撤销上一步", onClick = onUndo)
                }
            }
            if (journal.isNotEmpty()) {
                Text(
                    "每次撤销最近一步。一个聊天最多保留 400 条记忆，超出时淘汰旧条目，固定的条目不参与。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            journal.take(5).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        formatTime(row.at),
                        modifier = Modifier.width(72.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        row.summary,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (forgotten.isNotEmpty()) {
                Spacer(Modifier.height(AppSpacing.xs))
                Text(
                    "已忘掉：" + forgotten.joinToString("、") + "。后续整理不会写入。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
