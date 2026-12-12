package com.ai.assistance.operit.api.chat.provider.opencode

import android.content.Context
import com.ai.assistance.operit.api.chat.keypool.ApiKeyProvider
import com.ai.assistance.operit.api.chat.provider.google.GeminiProvider
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.util.logging.AppLogger
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody

/** OpenCode's Google-compatible route, including its API key and SSE conventions. */
internal class OpenCodeGeminiProvider(
    private val endpoint: String,
    private val opencodeApiKeyProvider: ApiKeyProvider,
    private val opencodeModelName: String,
    client: OkHttpClient,
    private val opencodeCustomHeaders: Map<String, String>,
    enableToolCall: Boolean
) : GeminiProvider(
    apiEndpoint = endpoint,
    apiKeyProvider = opencodeApiKeyProvider,
    modelName = opencodeModelName,
    client = client,
    customHeaders = opencodeCustomHeaders,
    providerType = ApiProviderType.GEMINI_GENERIC,
    enableToolCall = enableToolCall,
    thinkingConfigurations = "[]"
) {
    override suspend fun createRequest(
        context: Context,
        requestBody: RequestBody,
        isStreaming: Boolean,
        requestId: String
    ): Request {
        val base = OpenCodeRouting.apiBase(endpoint)
        val method = if (isStreaming) "streamGenerateContent" else "generateContent"
        val suffix = if (isStreaming) "?alt=sse" else ""
        val requestUrl = base + "/models/" + opencodeModelName + ":" + method + suffix
        val builder = Request.Builder()
            .url(requestUrl)
            .post(requestBody)
            .addHeader("Content-Type", "application/json")
            .addHeader("x-goog-api-key", opencodeApiKeyProvider.getApiKey())
        opencodeCustomHeaders.forEach { (key, value) -> builder.addHeader(key, value) }
        AppLogger.d("OpenCodeGeminiProvider", "OpenCode Gemini request URL: " + requestUrl)
        return builder.build()
    }
}
