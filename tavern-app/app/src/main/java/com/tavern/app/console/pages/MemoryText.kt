package com.tavern.app.console.pages

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tavern.app.console.AgentClient
import com.tavern.app.console.theme.AppSpacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A token count the way this page writes it.
 *
 * From ten thousand up the count is written in units of ten thousand: what it is compared
 * against is a window of that size, and five digits beside five digits cannot be compared at a
 * glance. The last digit is dropped when it is zero, so one figure does not change width between
 * two lines of the same block.
 */
internal fun tokenSize(value: Int): String {
    if (value < 10_000) return value.toString()
    val tenths = (value + 500) / 1000
    return if (tenths % 10 == 0) "${tenths / 10} 万" else "${tenths / 10}.${tenths % 10} 万"
}
/**
 * One wait, in the unit a reader would use for it: seconds once it reaches one, so a slow turn
 * does not have to be compared against a four-digit millisecond count.
 */
internal fun durationText(milliseconds: Int): String {
    if (milliseconds < 1000) return "$milliseconds 毫秒"
    val tenths = (milliseconds + 50) / 100
    return if (tenths % 10 == 0) "${tenths / 10} 秒" else "${tenths / 10}.${tenths % 10} 秒"
}
internal fun requestRoleName(role: String): String = when (role) {
    "system" -> "系统提示"
    "user" -> "用户"
    "assistant" -> "角色回复"
    else -> "其他"
}
/**
 * What the provider's refusal means, in the reader's terms.
 *
 * The provider answers with its own English sentence ("This model's maximum context length is
 * 163840 tokens"), and the chat page keeps none of it. A status alone is almost as useless, so
 * each case that has a next step is named: the key, the rate limit, the window, and a number
 * when the provider gave one.
 */
internal fun providerErrorText(status: Int, detail: String): String {
    val limit = Regex("\\b(\\d{4,})\\b").find(detail)?.groupValues?.get(1)?.toIntOrNull()
    val aboutLength = Regex("(?i)context|token|length|too long|prompt").containsMatchIn(detail)
    return when {
        status == 0 -> "没连上提供方"
        status == 401 || status == 403 -> "提供方拒绝了密钥（$status），检查 API 设置里的密钥"
        status == 429 -> "提供方限流（429）"
        status >= 500 -> "提供方出错（$status）"
        status == 400 && aboutLength && limit != null ->
            "超过提供方的上下文上限 ${tokenSize(limit)} token（400）"
        status == 400 && aboutLength -> "超过提供方的上下文上限（400）"
        status == 400 -> "提供方拒绝了请求（400）"
        else -> "提供方返回 $status"
    }
}
@Composable
internal fun CenteredHint(text: String) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}
/**
 * Why a memory read came back empty.
 *
 * A stopped service and a request that outlasted its window both end in a null, and the two call
 * for different answers: one is a service that is not there, the other is a read worth repeating.
 */
internal enum class MemoryReadFailure { NONE, NO_SERVICE, TIMEOUT }

/** The sentence the state and detail pages print for a failed read. */
internal fun readFailureText(failure: MemoryReadFailure): String = when (failure) {
    MemoryReadFailure.NO_SERVICE -> "记忆服务未运行"
    MemoryReadFailure.TIMEOUT -> "读取超时，可重试"
    // No cause recorded: the page still has to say something rather than leave the area blank.
    MemoryReadFailure.NONE -> "无法读取记忆"
}
/**
 * An empty state that offers the read again.
 *
 * The cause and the way out belong together: a page that only states the cause leaves the reader
 * to guess whether leaving and coming back is the only way to try again.
 */
@Composable
internal fun RetryHint(
    text: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(AppSpacing.xs))
        TextButton(onClick = onRetry) { Text("重试") }
    }
}
internal fun formatTime(at: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at))
/** A wait stated the way a reader would say it, rounded up so it never reads as zero minutes. */
internal fun retryInText(ms: Long): String = when {
    ms <= 0L -> ""
    ms < 60_000L -> "不到 1 分钟"
    ms < 3_600_000L -> "${(ms + 59_999L) / 60_000L} 分钟"
    else -> "${(ms + 3_599_999L) / 3_600_000L} 小时"
}
/**
 * What to say after pressing undo.
 *
 * The three answers are different facts: nothing was ever recorded, the record is about an archive
 * that has been rebuilt since, or a change was taken back. Collapsing the middle one into the first
 * tells the reader their undo did not exist when in fact it became impossible.
 */
internal fun undoText(result: AgentClient.MemoryUndo?): String = when {
    result == null -> "记忆服务未返回结果"
    result.stale -> "该改动之后聊天被改写，无法撤销"
    result.summary.isBlank() -> "无可撤销的改动"
    else -> "已撤销：" + result.summary
}
/**
 * The line under the "hide what memory already covers" switch.
 *
 * It names the switch this one depends on only while that one is off. A reader who has already
 * turned it on is being told to do something they did — at the exact spot that is supposed to
 * explain what the switch would do.
 */
internal fun ghostHint(enabled: Boolean, takeover: Boolean): String =
    "较早消息标为隐藏，不再发送；最近对话保留原文。" +
        (if (enabled && takeover) "" else "需先开启「用模型整理」。") +
        // The hidden range stops at the last floor the archive covers, so a chat nobody has
        // consolidated yet keeps every floor in the request.
        if (enabled && takeover) "只隐藏已整理的整段。" else ""
/**
 * The same failure in a handful of characters.
 *
 * The list row has room for about eight of them, and the full sentence is written for the diagnosis
 * page where there is room to explain. A row that only says "failed" makes the reader open the page
 * to find out whether the archive is broken or the provider was busy for a minute.
 */
internal fun memoryErrorShort(raw: String): String {
    val text = raw.trim()
    return when {
        text.isEmpty() -> ""
        text.startsWith("empty completion") -> "返回内容为空"
        text.startsWith("reply truncated") -> "返回内容被截断"
        text.startsWith("declined") -> "返回格式不符"
        text.startsWith("unparsable reply") -> "返回内容无法解析"
        text.contains("timeout", ignoreCase = true) ||
            text.contains("timed out", ignoreCase = true) ||
            // The runtime phrases a timeout in Chinese for this page; matching only the English
            // word sent every timeout to the fallback and left the row pointing at a tab.
            text.contains("没有回应") -> "响应超时"
        else -> httpShort(text)
    }
}
/**
 * A run the service refused before it started.
 *
 * Each cause has its own way out, so they cannot share the "no new messages" sentence: a reader
 * whose model switch is off was told there was nothing to organise.
 */
internal fun refusalText(code: String, detail: String): String = when (code) {
    "local_only" -> "整理需要调用模型：打开设置里的「用模型整理」"
    "busy" -> "另一个聊天正在整理，稍后再试"
    "disabled" -> "这个聊天已关闭记忆"
    "chat_not_found" -> "找不到这个聊天的记录"
    "schema-too-new" -> "记忆来自更新的应用版本，这个版本无法整理"
    else -> if (detail.isBlank()) "整理没有开始" else "整理没有开始：$detail"
}
/** Which side failed and whether waiting helps, in one word where possible. */
private fun httpShort(raw: String): String {
    val code = Regex("""HTTP (\d{3})""").find(raw)?.groupValues?.get(1)?.toIntOrNull()
        ?: return "整理未完成"
    return when {
        code == 401 || code == 403 -> "密钥无效"
        code == 429 -> "服务限流"
        code in 500..599 -> "服务过载"
        code == 404 -> "接口地址无效"
        code in 400..499 -> "服务拒绝请求"
        else -> "原因见「诊断」页"
    }
}
/**
 * Engine failures are English sentences written for the log. The page translates the causes a
 * reader can act on and shows anything else as it is rather than guessing one.
 */
internal fun memoryErrorText(raw: String): String {
    val text = raw.trim()
    return when {
        text.isEmpty() -> ""
        text.startsWith("empty completion") -> "模型返回空内容"
        // The one failure the reader can actually fix by choosing differently: a model that stops at
        // its output ceiling answers with nothing, and retrying the same batch buys the same nothing.
        text.startsWith("reply truncated") ->
            "输出额度在整理中途耗尽，本批未完成。可改用非推理模型，或调小每批字数。"
        // A reply with no archive in it is not a broken object: the model answered with a
        // sentence instead. Calling that a format error sends the reader to retry a batch that
        // will answer the same way.
        text.startsWith("declined") -> "模型返回说明性文字，未按整理格式输出"
        text.startsWith("unparsable reply") -> "模型返回内容无法按格式解析"
        text.contains("timeout", ignoreCase = true) ||
            text.contains("timed out", ignoreCase = true) -> "模型响应超时"
        text.contains("401") || text.contains("403") -> "模型拒绝请求，检查 API 设置"
        else -> httpVerdict(text) ?: text
    }
}
/**
 * The verdict behind an "HTTP 503 {...}" line.
 *
 * The provider's body is an object with a request id in it; what the reader needs is which side
 * failed and whether waiting helps. Null when the line carries no status at all, so the caller
 * can fall back to the raw text.
 */
private fun httpVerdict(raw: String): String? {
    val code = Regex("""HTTP (\d{3})""").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: return null
    return when {
        code == 429 -> "模型服务限流（HTTP 429），稍后重试"
        code in 500..599 -> "模型服务过载（HTTP $code），稍后重试"
        code in 400..499 -> "模型拒绝了这次请求（HTTP $code），检查模型名与 API 设置"
        else -> "模型服务返回 HTTP $code"
    }
}
internal val CHAT_ID = Regex(
    """^(.*?) - (\d{4})-(\d{2})-(\d{2})@(\d{2})h(\d{2})m(\d{2})s(\d{3})ms(?: - (.*))?$"""
)
