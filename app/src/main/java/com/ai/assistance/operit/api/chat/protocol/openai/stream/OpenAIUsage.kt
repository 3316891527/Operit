package com.ai.assistance.operit.api.chat.protocol.openai.stream

import com.ai.assistance.operit.api.chat.protocol.openai.responses.OpenAIResponsesPayloadAdapter
import org.json.JSONObject

internal suspend fun OpenAIStreamProcessor.applyUsageToCounters(
    usage: JSONObject?,
    onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit,
    onUsageReported: (suspend (com.ai.assistance.operit.data.stats.ProviderUsageSnapshot, attempt: Int) -> Unit)? = null,
    attemptNumber: Int = 1
) {
    val parsed = OpenAIResponsesPayloadAdapter.parseUsageCounts(usage) ?: return
    tokenCacheManager.updateActualTokens(parsed.actualInputTokens, parsed.cachedInputTokens)
    tokenCacheManager.setOutputTokens(parsed.outputTokens)
    onTokensUpdated(
        parsed.totalInputTokens,
        parsed.cachedInputTokens,
        tokenCacheManager.outputTokenCount
    )
    onUsageReported?.invoke(
        if (useResponsesApi) {
            com.ai.assistance.operit.data.stats.ProviderUsageNormalizer.openAiResponses(usage)
        } else {
            com.ai.assistance.operit.data.stats.ProviderUsageNormalizer.openAiChatCompletions(usage)
        } ?: return,
        attemptNumber
    )
}
