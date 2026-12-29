package com.ai.assistance.operit.data.config.model

import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgAiProviderRegistry

internal fun getBuiltInProviderDisplayName(provider: ApiProviderType, context: android.content.Context): String {
    return when (provider) {
        ApiProviderType.OPENAI -> context.getString(R.string.provider_openai)
        ApiProviderType.XAI -> context.getString(R.string.provider_xai)
        ApiProviderType.OPENAI_RESPONSES -> context.getString(R.string.provider_openai_responses)
        ApiProviderType.OPENAI_CODEX -> context.getString(R.string.provider_openai_codex)
        ApiProviderType.ANTIGRAVITY -> context.getString(R.string.provider_antigravity)
        ApiProviderType.OPENAI_RESPONSES_GENERIC -> context.getString(R.string.provider_openai_responses_generic)
        ApiProviderType.OPENAI_GENERIC -> context.getString(R.string.provider_openai_generic)
        ApiProviderType.ANTHROPIC -> context.getString(R.string.provider_anthropic)
        ApiProviderType.ANTHROPIC_GENERIC -> context.getString(R.string.provider_anthropic_generic)
        ApiProviderType.GOOGLE -> context.getString(R.string.provider_google)
        ApiProviderType.GEMINI_GENERIC -> context.getString(R.string.provider_gemini_generic)
        ApiProviderType.BAIDU -> context.getString(R.string.provider_baidu)
        ApiProviderType.ALIYUN -> context.getString(R.string.provider_aliyun)
        ApiProviderType.XUNFEI -> context.getString(R.string.provider_xunfei)
        ApiProviderType.ZHIPU -> context.getString(R.string.provider_zhipu)
        ApiProviderType.BAICHUAN -> context.getString(R.string.provider_baichuan)
        ApiProviderType.MOONSHOT -> context.getString(R.string.provider_moonshot)
        ApiProviderType.MIMO -> context.getString(R.string.provider_mimo)
        ApiProviderType.DEEPSEEK -> context.getString(R.string.provider_deepseek)
        ApiProviderType.MISTRAL -> context.getString(R.string.provider_mistral)
        ApiProviderType.SILICONFLOW -> context.getString(R.string.provider_siliconflow)
        ApiProviderType.OPENROUTER -> context.getString(R.string.provider_openrouter)
        ApiProviderType.OPENCODE -> context.getString(R.string.provider_opencode)
        ApiProviderType.FOUR_ROUTER -> context.getString(R.string.provider_4router)
        ApiProviderType.NOUS_PORTAL -> context.getString(R.string.provider_nous_portal)
        ApiProviderType.INFINIAI -> context.getString(R.string.provider_infiniai)
        ApiProviderType.ALIPAY_BAILING -> context.getString(R.string.provider_alipay_bailing)
        ApiProviderType.DOUBAO -> context.getString(R.string.provider_doubao)
        ApiProviderType.NVIDIA -> context.getString(R.string.provider_nvidia)
        ApiProviderType.LMSTUDIO -> context.getString(R.string.provider_lmstudio)
        ApiProviderType.OLLAMA -> context.getString(R.string.provider_ollama)
        ApiProviderType.OPENAI_LOCAL -> context.getString(R.string.provider_openai_local)
        ApiProviderType.MNN -> context.getString(R.string.provider_mnn)
        ApiProviderType.LLAMA_CPP -> context.getString(R.string.provider_llama_cpp)
        ApiProviderType.PPINFRA -> context.getString(R.string.provider_ppinfra)
        ApiProviderType.NOVITA -> context.getString(R.string.provider_novita)
        ApiProviderType.MINIMAX -> context.getString(R.string.provider_minimax)
        ApiProviderType.STEPFUN -> context.getString(R.string.provider_stepfun)
        ApiProviderType.LONGCAT -> context.getString(R.string.provider_longcat)
        ApiProviderType.GROQ -> context.getString(R.string.provider_groq)
        ApiProviderType.OLLAMA_CLOUD -> context.getString(R.string.provider_ollama_cloud)
        ApiProviderType.OTHER -> context.getString(R.string.provider_other)
    }
}

internal fun getProviderDisplayName(providerTypeId: String, context: android.content.Context): String {
    val builtInProvider = ApiProviderType.fromProviderTypeId(providerTypeId)
    if (builtInProvider != null) {
        return getBuiltInProviderDisplayName(builtInProvider, context)
    }
    return ToolPkgAiProviderRegistry.get(providerTypeId)?.localizedName(context) ?: providerTypeId
}
