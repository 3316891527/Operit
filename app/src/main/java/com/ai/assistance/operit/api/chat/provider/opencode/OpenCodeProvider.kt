package com.ai.assistance.operit.api.chat.provider.opencode

import android.content.Context
import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.api.chat.AIService
import com.ai.assistance.operit.api.chat.keypool.ApiKeyProvider
import com.ai.assistance.operit.api.chat.model.ModelListFetcher
import com.ai.assistance.operit.api.chat.model.ThinkingConfigurationApplier
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.ModelOption
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.data.stats.ProviderUsageSnapshot
import com.ai.assistance.operit.util.stream.Stream
import okhttp3.OkHttpClient

/** Routes OpenCode Zen/Go models to the protocol-specific provider already used by Operit. */
class OpenCodeProvider private constructor(
    private val delegate: AIService,
    private val baseEndpoint: String,
    private val configuredModelName: String,
    private val protocol: ApiProviderType,
    private val apiKeyProvider: ApiKeyProvider,
    private val thinkingConfigurations: String,
    private val thinkingOptionId: String
) : AIService by delegate {
    // Keep the routed provider identity so shared response handling recognizes Responses/Gemini streams.
    override val providerModel: String = delegate.providerModel

    override suspend fun getModelsList(context: Context): Result<List<ModelOption>> {
        return ModelListFetcher.getModelsList(
            context = context,
            apiKey = apiKeyProvider.getApiKey(),
            apiEndpoint = baseEndpoint,
            apiProviderType = ApiProviderType.OPENCODE
        )
    }

    override suspend fun sendMessage(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>>,
        enableThinking: Boolean,
        thinkingOptionId: String?,
        stream: Boolean,
        availableTools: List<ToolPrompt>?,
        preserveThinkInHistory: Boolean,
        onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit,
        onUsageReported: (suspend (ProviderUsageSnapshot, attempt: Int) -> Unit)?,
        onNonFatalError: suspend (error: String) -> Unit,
        enableRetry: Boolean,
        recordTokenUsage: Boolean,
        onUsageFinalized: (suspend (attempt: Int?) -> Unit)?,
    ): Stream<String> {
        val (thinkingMapping, opencodeParameters) = ThinkingConfigurationApplier.modelParameters(
            providerTypeId = ApiProviderType.OPENCODE.name,
            modelName = configuredModelName,
            apiEndpoint = baseEndpoint,
            thinkingConfigurations = thinkingConfigurations,
            enableThinking = enableThinking,
            optionId = thinkingOptionId ?: this.thinkingOptionId,
            protocol = protocol,
        )
        val thinkingEnabled = enableThinking || thinkingMapping.reasoningRequired

        return delegate.sendMessage(
            context = context,
            chatHistory = chatHistory,
            modelParameters = modelParameters + opencodeParameters,
            enableThinking = thinkingEnabled && protocol == ApiProviderType.OPENAI_RESPONSES_GENERIC,
            stream = stream,
            availableTools = availableTools,
            preserveThinkInHistory = preserveThinkInHistory,
            onTokensUpdated = onTokensUpdated,
            onUsageReported = onUsageReported,
            onNonFatalError = onNonFatalError,
            enableRetry = enableRetry,
            recordTokenUsage = recordTokenUsage,
            onUsageFinalized = onUsageFinalized,
        )
    }

    companion object {
        fun create(
            config: ModelConfigData,
            context: Context,
            client: OkHttpClient,
            customHeaders: Map<String, String>,
            apiKeyProvider: ApiKeyProvider,
            supportsVision: Boolean,
            supportsAudio: Boolean,
            supportsVideo: Boolean,
            enableToolCall: Boolean
        ): AIService {
            val model = config.modelName.trim().removePrefix("opencode/").removePrefix("opencode-go/")
            val endpoint = OpenCodeRouting.endpointFor(config.apiEndpoint, model)
            val provider = OpenCodeRouting.protocolFor(config.apiEndpoint, model)
            val routedHeaders = customHeaders.toMutableMap().apply {
                // Go requires an agent-owned user agent and a stable session header so its
                // gateway can identify the client and keep prompt-cache routing stable.
                put("User-Agent", "Operit/${BuildConfig.VERSION_NAME}")
                if (OpenCodeRouting.isGo(config.apiEndpoint)) {
                    put("x-opencode-session", "operit-${config.id}")
                }
            }
            val routed: AIService = when (provider) {
                ApiProviderType.OPENAI_RESPONSES_GENERIC -> OpenCodeResponsesProvider(
                    endpoint, apiKeyProvider, model, client, routedHeaders,
                    supportsVision, supportsAudio, supportsVideo, enableToolCall
                )
                ApiProviderType.ANTHROPIC_GENERIC -> OpenCodeClaudeProvider(
                    endpoint, apiKeyProvider, model, client, routedHeaders, enableToolCall
                )
                ApiProviderType.GEMINI_GENERIC -> OpenCodeGeminiProvider(
                    endpoint, apiKeyProvider, model, client, routedHeaders, enableToolCall
                )
                else -> OpenCodeChatProvider(
                    endpoint, apiKeyProvider, model, context.applicationContext, client, routedHeaders,
                    supportsVision, supportsAudio, supportsVideo, enableToolCall
                )
            }
            return OpenCodeProvider(
                delegate = routed,
                baseEndpoint = config.apiEndpoint,
                configuredModelName = config.modelName,
                protocol = provider,
                apiKeyProvider = apiKeyProvider,
                thinkingConfigurations = config.thinkingConfigurations,
                thinkingOptionId = config.thinkingOptionId
            )
        }
    }
}
