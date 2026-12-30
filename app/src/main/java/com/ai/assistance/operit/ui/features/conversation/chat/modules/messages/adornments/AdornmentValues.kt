package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.theme.script.AdornmentPart
import com.ai.assistance.operit.data.theme.script.AdornmentSource
import com.ai.assistance.operit.data.theme.script.AdornmentText
import com.ai.assistance.operit.ui.common.format.formatElapsedDuration
import com.ai.assistance.operit.ui.features.conversation.chat.foundation.format.formatCacheHitRate
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.details.calculateMessageTokenSpeed
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.details.formatMessageNumber
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.details.formatMessageTokenSpeed
import java.time.Instant
import java.time.ZoneId

/** 实时状态仅用于选择模板分支。这里不读取正文、草稿、思考内容或工具参数。 */
internal data class AdornmentStatus(
    val user: String = "idle",
    val ai: String = "idle",
    val reply: String? = null,
)

private fun ChatMessage.field(source: AdornmentSource): String? {
    val hasCounts = inputTokens >= 0 && outputTokens >= 0 && cachedInputTokens >= 0 &&
        (inputTokens > 0 || outputTokens > 0 || cachedInputTokens > 0)
    return when (source) {
        AdornmentSource.RoleName -> roleName.takeIf { sender == "ai" && it.isNotBlank() }
        AdornmentSource.ModelName -> modelName.takeIf { it.isNotBlank() }
        AdornmentSource.Provider -> provider.takeIf { it.isNotBlank() }
        AdornmentSource.InputTokens -> if (hasCounts) formatMessageNumber(inputTokens) else null
        AdornmentSource.OutputTokens -> if (hasCounts) formatMessageNumber(outputTokens) else null
        AdornmentSource.CachedInputTokens -> if (hasCounts) formatMessageNumber(cachedInputTokens) else null
        AdornmentSource.TotalTokens -> if (hasCounts && inputTokens <= Long.MAX_VALUE - outputTokens)
            formatMessageNumber(inputTokens + outputTokens) else null
        AdornmentSource.CacheHitRate -> if (inputTokens > 0 && cachedInputTokens in 0..inputTokens) formatCacheHitRate(cachedInputTokens, inputTokens) else null
        AdornmentSource.Tps -> calculateMessageTokenSpeed(outputTokens, outputDurationMs)?.let(::formatMessageTokenSpeed)
        AdornmentSource.WaitDuration -> if (waitDurationMs > 0) formatElapsedDuration(waitDurationMs) else null
        AdornmentSource.OutputDuration -> if (outputDurationMs > 0) formatElapsedDuration(outputDurationMs) else null
        else -> error("非消息字段：$source")
    }
}

/** 缺少任何必需值时隐藏整行，避免孤立的单位、前缀或分隔符。时间源仅在选中的分支读取。 */
internal fun AdornmentText<List<AdornmentPart>>.resolveText(
    message: ChatMessage,
    status: AdornmentStatus,
    now: (Long) -> Long,
    systemZone: () -> ZoneId,
): String? {
    val result = StringBuilder()
    fun appendParts(sequence: List<AdornmentPart>): Boolean {
        for (part in sequence) {
            val text = when (part) {
                is AdornmentPart.Literal -> part.value
                is AdornmentPart.Field -> message.field(part.source) ?: return false
                is AdornmentPart.Time -> {
                    val time = when (part.source) {
                        AdornmentSource.CurrentTime -> now(part.precisionMillis)
                        AdornmentSource.MessageTime -> message.timestamp
                        AdornmentSource.SentAt -> message.sentAt
                        AdornmentSource.CompletedAt -> message.completedAt
                        else -> error("非时间来源：${part.source}")
                    }
                    if (time <= 0L) return false
                    part.formatter.format(Instant.ofEpochMilli(time).atZone(part.zone ?: systemZone()))
                }
                is AdornmentPart.Select -> {
                    val state = when (part.source) {
                        AdornmentSource.UserState -> status.user
                        AdornmentSource.AiState -> status.ai
                        AdornmentSource.ReplyState -> status.reply ?: return false
                        else -> error("非状态来源：${part.source}")
                    }
                    val branch = part.values[state] ?: return false
                    val before = result.length
                    if (!appendParts(branch) || before == result.length) return false
                    continue
                }
            }
            if (result.length + text.length > 1024) return false
            result.append(text)
        }
        return true
    }
    return if (appendParts(value) && result.isNotBlank()) result.toString() else null
}
