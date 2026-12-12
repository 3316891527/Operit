package com.ai.assistance.operit.api.chat.provider.codex

import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.api.chat.SharedHttpClient
import com.ai.assistance.operit.data.api.CodexOAuthProtocol
import com.ai.assistance.operit.data.config.model.ModelOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

object CodexModelListFetcher {
    suspend fun getModelsList(
        httpClient: OkHttpClient = SharedHttpClient.instance,
    ): Result<List<ModelOption>> {
        return try {
            val request = Request.Builder()
                .url(CodexOAuthProtocol.MODEL_CATALOG_ENDPOINT)
                .get()
                .header("User-Agent", "Operit/${BuildConfig.VERSION_NAME}")
                .header("Accept", "application/json")
                .build()
            val responseBody = withContext(Dispatchers.IO) {
                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IllegalStateException("OpenCode model catalog request failed with HTTP ${response.code}")
                    }
                    body
                }
            }
            Result.success(parseModels(responseBody))
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    internal fun parseModels(responseBody: String): List<ModelOption> {
        val root = JSONObject(responseBody)
        val openAiProvider = root.optJSONObject("openai")
            ?: throw IllegalArgumentException("OpenCode model catalog has no openai provider")
        val models = openAiProvider.optJSONObject("models")
            ?: throw IllegalArgumentException("OpenCode model catalog has no openai models")
        val result = mutableListOf<ModelOption>()
        val modelKeys = models.keys()
        while (modelKeys.hasNext()) {
            val modelKey = modelKeys.next()
            val model = models.optJSONObject(modelKey) ?: continue
            val id = model.optString("id").trim()
            val name = model.optString("name").trim()
            if (id.isBlank() || name.isBlank() || !CodexModelPolicy.allows(id)) {
                continue
            }
            result += ModelOption(id = id, name = name)

            val modes = model.optJSONObject("experimental")?.optJSONObject("modes") ?: continue
            val modeKeys = modes.keys()
            while (modeKeys.hasNext()) {
                val mode = modeKeys.next().trim()
                if (mode.isBlank()) continue
                val modeConfig = modes.optJSONObject(mode) ?: continue
                val reasoningMode = modeConfig
                    .optJSONObject("provider")
                    ?.optJSONObject("body")
                    ?.optJSONObject("reasoning")
                    ?.optString("mode")
                    ?.trim()
                if (!CodexModelPolicy.allows(id, reasoningMode)) continue

                result += ModelOption(
                    id = "$id-$mode",
                    name = "$name ${mode.replaceFirstChar { it.uppercaseChar() }}",
                )
            }
        }
        return result
    }
}
