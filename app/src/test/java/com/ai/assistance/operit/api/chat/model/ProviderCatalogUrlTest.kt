package com.ai.assistance.operit.api.chat.model

import com.ai.assistance.operit.data.collects.ApiProviderConfigs
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.util.logging.AppLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderCatalogUrlTest {
    @Test
    fun manualRefreshRetainsSelectedHostAndPathAndUsesCloudAuthentication() {
        val expected = mapOf(
            ApiProviderType.STEPFUN to listOf(
                "https://api.stepfun.com/step_plan/v1", "https://api.stepfun.com/v1",
                "https://api.stepfun.ai/step_plan/v1", "https://api.stepfun.ai/v1",
            ),
            ApiProviderType.LONGCAT to listOf("https://api.longcat.chat/openai/v1"),
            ApiProviderType.GROQ to listOf("https://api.groq.com/openai/v1"),
            ApiProviderType.OLLAMA_CLOUD to listOf("https://ollama.com/v1"),
            ApiProviderType.MISTRAL to listOf("https://codestral.mistral.ai/v1", "https://api.mistral.ai/v1"),
        )
        val system = AppLogger.enableSystemLog
        val file = AppLogger.enableFileLogging
        try {
            AppLogger.enableSystemLog = false
            AppLogger.enableFileLogging = false
            for ((provider, roots) in expected) {
                val config = ApiProviderConfigs.get(provider)
                assertEquals("${roots.first()}/chat/completions", config.defaultApiEndpoint)
                val endpoints = if (roots.size == 1) listOf(config.defaultApiEndpoint) else config.endpointOptions.map { it.endpoint }
                assertEquals(roots.map { "$it/chat/completions" }, endpoints)
                assertTrue(provider.supportsApiKeyPool())
                for ((root, endpoint) in roots.zip(endpoints)) {
                    assertTrue(ApiProviderConfigs.requiresApiKey(provider, endpoint))
                    assertEquals("$root/models", ModelListFetcher.getModelsListUrl(endpoint, provider))
                }
            }
        } finally {
            AppLogger.enableSystemLog = system
            AppLogger.enableFileLogging = file
        }
    }
}
