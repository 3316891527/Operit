package com.ai.assistance.operit.data.collects

import com.ai.assistance.operit.data.config.model.ApiProviderType
import java.net.URI

data class ProviderEndpointOption(
    val endpoint: String,
    val label: String
)

data class ProviderApiConfig(
    val providerType: ApiProviderType,
    val defaultApiEndpoint: String = "",
    val endpointOptions: List<ProviderEndpointOption> = emptyList(),
    val requiresApiKey: Boolean = true
)

object ApiProviderConfigs {
    private val configs: Map<ApiProviderType, ProviderApiConfig> = listOf(
        ProviderApiConfig(
            providerType = ApiProviderType.OPENAI,
            defaultApiEndpoint = "https://api.openai.com/v1/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.XAI,
            defaultApiEndpoint = "https://api.x.ai/v1/chat/completions",
            endpointOptions = listOf(
                ProviderEndpointOption("https://api.x.ai/v1/chat/completions", "Chat Completions"),
                ProviderEndpointOption("https://api.x.ai/v1/responses", "Responses"),
            )
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.OPENAI_RESPONSES,
            defaultApiEndpoint = "https://api.openai.com/v1/responses"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.OPENAI_CODEX,
            defaultApiEndpoint = "https://chatgpt.com/backend-api/codex/responses",
            requiresApiKey = false,
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.ANTIGRAVITY,
            defaultApiEndpoint = "https://daily-cloudcode-pa.googleapis.com",
            requiresApiKey = false,
        ),        ProviderApiConfig(
            providerType = ApiProviderType.OPENAI_RESPONSES_GENERIC,
            defaultApiEndpoint = ""
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.OPENAI_GENERIC,
            defaultApiEndpoint = ""
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.ANTHROPIC,
            defaultApiEndpoint = "https://api.anthropic.com/v1/messages"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.ANTHROPIC_GENERIC,
            defaultApiEndpoint = ""
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.GOOGLE,
            defaultApiEndpoint = "https://generativelanguage.googleapis.com/v1beta/models"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.GEMINI_GENERIC,
            defaultApiEndpoint = ""
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.DEEPSEEK,
            defaultApiEndpoint = "https://api.deepseek.com/v1/chat/completions",
            endpointOptions = listOf(
                ProviderEndpointOption(
                    endpoint = "https://api.deepseek.com/v1/chat/completions",
                    label = "Chat Completions"
                ),
                ProviderEndpointOption(
                    endpoint = "https://api.deepseek.com/v1/responses",
                    label = "Responses"
                )
            )
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.BAIDU,
            defaultApiEndpoint = "https://qianfan.baidubce.com/v2/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.ALIYUN,
            defaultApiEndpoint = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.XUNFEI,
            defaultApiEndpoint = "https://spark-api-open.xf-yun.com/x2/chat/completions",
            endpointOptions = listOf(
                ProviderEndpointOption("https://spark-api-open.xf-yun.com/x2/chat/completions", "Spark X2"),
                ProviderEndpointOption("https://spark-api-open.xf-yun.com/agent/v1/chat/completions", "Spark X2 Flash"),
                ProviderEndpointOption("https://spark-api-open.xf-yun.com/v2/chat/completions", "Spark X1.5"),
            )
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.ZHIPU,
            defaultApiEndpoint = "https://open.bigmodel.cn/api/paas/v4/chat/completions",
            endpointOptions = listOf(
                ProviderEndpointOption(
                    endpoint = "https://open.bigmodel.cn/api/paas/v4/chat/completions",
                    label = "CN standard / AutoGLM-Phone"
                ),
                ProviderEndpointOption(
                    endpoint = "https://open.bigmodel.cn/api/coding/paas/v4/chat/completions",
                    label = "CN coding"
                ),
                ProviderEndpointOption(
                    endpoint = "https://api.z.ai/api/paas/v4/chat/completions",
                    label = "International standard"
                ),
                ProviderEndpointOption(
                    endpoint = "https://api.z.ai/api/coding/paas/v4/chat/completions",
                    label = "International coding"
                )
            )
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.BAICHUAN,
            defaultApiEndpoint = "https://api.baichuan-ai.com/v1/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.MOONSHOT,
            defaultApiEndpoint = "https://api.moonshot.cn/v1/chat/completions",
            endpointOptions = listOf(
                ProviderEndpointOption(
                    endpoint = "https://api.moonshot.cn/v1/chat/completions",
                    label = "China (moonshot.cn)"
                ),
                ProviderEndpointOption(
                    endpoint = "https://api.moonshot.ai/v1/chat/completions",
                    label = "International (moonshot.ai)"
                ),
                ProviderEndpointOption(
                    endpoint = "https://api.kimi.com/coding/v1/chat/completions",
                    label = "Kimi Code (api.kimi.com)"
                )
            )
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.MIMO,
            defaultApiEndpoint = "https://api.xiaomimimo.com/v1/chat/completions",
            endpointOptions = listOf(
                ProviderEndpointOption("https://api.xiaomimimo.com/v1/chat/completions", "Chat Completions"),
                ProviderEndpointOption("https://api.xiaomimimo.com/v1/responses", "Responses"),
            )
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.MISTRAL,
            defaultApiEndpoint = "https://codestral.mistral.ai/v1/chat/completions",
            endpointOptions = listOf(
                ProviderEndpointOption("https://codestral.mistral.ai/v1/chat/completions", "Codestral"),
                ProviderEndpointOption("https://api.mistral.ai/v1/chat/completions", "Mistral API"),
            ),
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.SILICONFLOW,
            defaultApiEndpoint = "https://api.siliconflow.cn/v1/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.OPENROUTER,
            defaultApiEndpoint = "https://openrouter.ai/api/v1/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.OPENCODE,
            defaultApiEndpoint = "https://opencode.ai/inference",
            endpointOptions = listOf(
                ProviderEndpointOption("https://opencode.ai/inference", "Console"),
                ProviderEndpointOption("https://opencode.ai/inference/go", "Go"),
            )
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.FOUR_ROUTER,
            defaultApiEndpoint = "https://4router.net/v1/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.NOUS_PORTAL,
            defaultApiEndpoint = "https://inference-api.nousresearch.com/v1/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.INFINIAI,
            defaultApiEndpoint = "https://cloud.infini-ai.com/maas/v1/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.ALIPAY_BAILING,
            defaultApiEndpoint = "https://api.tbox.cn/api/llm/v1/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.DOUBAO,
            defaultApiEndpoint = "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
            endpointOptions = listOf(
                ProviderEndpointOption(
                    endpoint = "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
                    label = "CN standard"
                ),
                ProviderEndpointOption(
                    endpoint = "https://ark.cn-beijing.volces.com/api/coding/v3/chat/completions",
                    label = "CN coding"
                ),
                ProviderEndpointOption("https://ark.cn-beijing.volces.com/api/v3/responses", "Responses"),
            )
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.NVIDIA,
            defaultApiEndpoint = "https://integrate.api.nvidia.com/v1/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.LMSTUDIO,
            defaultApiEndpoint = "http://localhost:1234/v1/chat/completions",
            requiresApiKey = false
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.OLLAMA,
            defaultApiEndpoint = "http://localhost:11434/v1/chat/completions",
            requiresApiKey = false
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.OPENAI_LOCAL,
            defaultApiEndpoint = "http://localhost:8000/v1/chat/completions",
            requiresApiKey = false
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.MNN,
            defaultApiEndpoint = "",
            requiresApiKey = false
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.LLAMA_CPP,
            defaultApiEndpoint = "",
            requiresApiKey = false
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.PPINFRA,
            defaultApiEndpoint = "https://api.ppinfra.com/openai/v1/chat/completions"
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.NOVITA,
            defaultApiEndpoint = "https://api.novita.ai/openai/v1/chat/completions",
            endpointOptions = listOf(
                ProviderEndpointOption(
                    endpoint = "https://api.novita.ai/openai/v1/chat/completions",
                    label = "OpenAI-compatible"
                ),
                ProviderEndpointOption(
                    endpoint = "https://api.novita.ai/anthropic/v1/messages",
                    label = "Anthropic-compatible"
                )
            )
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.MINIMAX,
            defaultApiEndpoint = "https://api.minimaxi.com/v1/chat/completions",
            endpointOptions = listOf(
                ProviderEndpointOption(
                    endpoint = "https://api.minimaxi.com/v1/chat/completions",
                    label = "China (minimaxi.com)"
                ),
                ProviderEndpointOption(
                    endpoint = "https://api.minimax.io/v1/chat/completions",
                    label = "International (minimax.io)"
                )
            )
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.STEPFUN,
            defaultApiEndpoint = "https://api.stepfun.com/step_plan/v1/chat/completions",
            endpointOptions = listOf(
                ProviderEndpointOption("https://api.stepfun.com/step_plan/v1/chat/completions", "Step Plan · China"),
                ProviderEndpointOption("https://api.stepfun.com/v1/chat/completions", "Pay as you go · China"),
                ProviderEndpointOption("https://api.stepfun.ai/step_plan/v1/chat/completions", "Step Plan · International"),
                ProviderEndpointOption("https://api.stepfun.ai/v1/chat/completions", "Pay as you go · International"),
            ),
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.LONGCAT,
            defaultApiEndpoint = "https://api.longcat.chat/openai/v1/chat/completions",
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.GROQ,
            defaultApiEndpoint = "https://api.groq.com/openai/v1/chat/completions",
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.OLLAMA_CLOUD,
            defaultApiEndpoint = "https://ollama.com/v1/chat/completions",
        ),
        ProviderApiConfig(
            providerType = ApiProviderType.OTHER,
            defaultApiEndpoint = ""
        )
    ).associateBy(ProviderApiConfig::providerType)

    fun get(providerType: ApiProviderType): ProviderApiConfig {
        return configs[providerType] ?: ProviderApiConfig(providerType = providerType)
    }

    fun getDefaultApiEndpoint(providerType: ApiProviderType): String {
        return get(providerType).defaultApiEndpoint
    }

    fun getEndpointOptions(providerType: ApiProviderType): List<ProviderEndpointOption>? {
        return get(providerType).endpointOptions.takeIf { it.isNotEmpty() }
    }

    fun requiresApiKey(providerType: ApiProviderType, apiEndpoint: String = ""): Boolean {
        if (!get(providerType).requiresApiKey) {
            return false
        }

        return !isLoopbackEndpoint(apiEndpoint)
    }

    fun requiresApiKey(providerTypeId: String, apiEndpoint: String = ""): Boolean {
        val providerType = ApiProviderType.fromProviderTypeId(providerTypeId) ?: return !isLoopbackEndpoint(apiEndpoint)
        return requiresApiKey(providerType, apiEndpoint)
    }

    fun isDefaultApiEndpoint(endpoint: String): Boolean {
        return configs.values.any { it.defaultApiEndpoint == endpoint }
    }

    fun isLoopbackEndpoint(apiEndpoint: String): Boolean {
        if (apiEndpoint.isBlank()) {
            return false
        }

        val normalizedEndpoint = apiEndpoint.trim().lowercase()
        return try {
            val host = URI(apiEndpoint).host
            if (host != null) {
                isLoopbackHost(host)
            } else {
                isLoopbackEndpointText(normalizedEndpoint)
            }
        } catch (_: Exception) {
            isLoopbackEndpointText(normalizedEndpoint)
        }
    }

    private fun isLoopbackHost(host: String): Boolean {
        return when (host.lowercase().trim('[', ']')) {
            "localhost",
            "127.0.0.1",
            "::1",
            "0.0.0.0",
            "10.0.2.2" -> true
            else -> false
        }
    }

    private fun isLoopbackEndpointText(apiEndpoint: String): Boolean {
        return apiEndpoint.startsWith("localhost:") ||
            apiEndpoint.startsWith("127.0.0.1:") ||
            apiEndpoint.startsWith("[::1]:") ||
            apiEndpoint.startsWith("::1:") ||
            apiEndpoint.startsWith("0.0.0.0:") ||
            apiEndpoint.startsWith("10.0.2.2:")
    }
}
