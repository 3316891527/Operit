package com.ai.assistance.operit.api.chat.protocol.anthropic.stream

import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONObject

internal class ClaudeUsageReporter(private val tokenCacheManager: TokenCacheManager) {
    private data class AnthropicUsageCounts(
        val actualInputTokens: Long,
        val cachedInputTokens: Long,
        val totalInputTokens: Long,
        val outputTokens: Long,
        val cacheCreationInputTokens: Long
    )

    private fun sumNumericFields(jsonObject: JSONObject?): Long {
        jsonObject ?: return 0L

        var total = 0L
        val keys = jsonObject.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            when (val value = jsonObject.opt(key)) {
                is Number -> total += value.toLong()
                is JSONObject -> total += sumNumericFields(value)
            }
        }
        return total
    }

    private fun parseAnthropicUsage(
        usage: JSONObject?,
        openAiCompatible: Boolean,
    ): AnthropicUsageCounts? {
        usage ?: return null
        if (openAiCompatible) return parseOpenAiCompatibleUsage(usage)

        // 评审 P1-5：显式全零 payload 也是“已观察到的 usage”——按字段存在判断，
        // 不能按 “>0” 过滤；P2-1：Long 解析，旧 UI 计数边界饱和 Int。
        val hasAny =
            usage.has("input_tokens") || usage.has("prompt_tokens") ||
                usage.has("cache_read_input_tokens") || usage.has("cached_tokens") ||
                usage.has("cache_creation_input_tokens") || usage.has("cache_creation") ||
                usage.has("output_tokens") || usage.has("completion_tokens")
        if (!hasAny) return null

        val cachedInputTokens = when {
            usage.has("cache_read_input_tokens") -> usage.optLong("cache_read_input_tokens", 0L)
            usage.optJSONObject("input_tokens_details") != null ->
                usage.optJSONObject("input_tokens_details")?.optLong("cached_tokens", 0L) ?: 0L
            else -> usage.optLong("cached_tokens", 0L)
        }.coerceAtLeast(0L)

        val cacheCreationInputTokens = when {
            usage.has("cache_creation_input_tokens") -> usage.optLong("cache_creation_input_tokens", 0L)
            usage.optJSONObject("cache_creation") != null ->
                sumNumericFields(usage.optJSONObject("cache_creation"))
            else -> 0L
        }.coerceAtLeast(0L)

        val actualInputTokens = if (usage.has("input_tokens")) {
            usage.optLong("input_tokens", 0L).coerceAtLeast(0L) + cacheCreationInputTokens
        } else {
            (usage.optLong("prompt_tokens", 0L).coerceAtLeast(0L) - cachedInputTokens)
                .coerceAtLeast(0L) + cacheCreationInputTokens
        }

        val totalInputTokens = actualInputTokens + cachedInputTokens
        val outputTokens =
            usage.optLong("output_tokens", usage.optLong("completion_tokens", 0L)).coerceAtLeast(0L)

        return AnthropicUsageCounts(
            actualInputTokens = actualInputTokens,
            cachedInputTokens = cachedInputTokens,
            totalInputTokens = totalInputTokens,
            outputTokens = outputTokens,
            cacheCreationInputTokens = cacheCreationInputTokens
        )
    }

    private fun parseOpenAiCompatibleUsage(usage: JSONObject): AnthropicUsageCounts? {
        val hasAny =
            usage.has("prompt_tokens") || usage.has("input_tokens") ||
                usage.has("completion_tokens") || usage.has("output_tokens")
        if (!hasAny) return null

        val totalInputTokens =
            usage.optLong("prompt_tokens", usage.optLong("input_tokens", 0L)).coerceAtLeast(0L)
        val cachedInputTokens =
            usage.optJSONObject("prompt_tokens_details")
                ?.optLong("cached_tokens", 0L)
                ?: usage.optJSONObject("input_tokens_details")
                    ?.optLong("cached_tokens", 0L)
                ?: usage.optLong("cached_tokens", 0L)
        val outputTokens =
            usage.optLong("completion_tokens", usage.optLong("output_tokens", 0L)).coerceAtLeast(0L)
        return AnthropicUsageCounts(
            actualInputTokens = (totalInputTokens - cachedInputTokens).coerceAtLeast(0L),
            cachedInputTokens = cachedInputTokens.coerceAtLeast(0L),
            totalInputTokens = totalInputTokens,
            outputTokens = outputTokens,
            cacheCreationInputTokens = 0L,
        )
    }

    suspend fun applyAnthropicUsage(
        usage: JSONObject?,
        onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit,
        source: String,
        overwriteOutputTokens: Boolean,
        onUsageReported: (suspend (com.ai.assistance.operit.data.stats.ProviderUsageSnapshot, attempt: Int) -> Unit)? = null,
        attemptNumber: Int = 1,
        completeSnapshot: Boolean = false,
        openAiCompatible: Boolean = false,
    ): Boolean {
        val parsed = parseAnthropicUsage(usage, openAiCompatible) ?: return false

        tokenCacheManager.updateActualTokens(
            actualInput = parsed.actualInputTokens,
            cachedInput = parsed.cachedInputTokens
        )

        if (overwriteOutputTokens) {
            tokenCacheManager.setOutputTokens(parsed.outputTokens)
        }

        AppLogger.d(
            "AIService",
            "Claude[$source]实际Token: 输入=${parsed.totalInputTokens}, 缓存=${parsed.cachedInputTokens}, 输出=${parsed.outputTokens}, cache_creation=${parsed.cacheCreationInputTokens}"
        )

        onTokensUpdated(
            parsed.totalInputTokens,
            parsed.cachedInputTokens,
            tokenCacheManager.outputTokenCount
        )
        val normalizedUsage =
            if (openAiCompatible) {
                com.ai.assistance.operit.data.stats.ProviderUsageNormalizer.openAiChatCompletions(
                    usage,
                    completeSnapshot,
                )
            } else {
                com.ai.assistance.operit.data.stats.ProviderUsageNormalizer.anthropic(
                    usage,
                    completeSnapshot,
                )
            }
        onUsageReported?.invoke(
            // 流式 start/delta 是部分更新（省略字段保留旧值）；非流式最终响应是
            // 完整快照中 null 表示明确未知，覆盖该 attempt 的旧值。
            normalizedUsage ?: return true,
            attemptNumber
        )
        return true
    }
}
