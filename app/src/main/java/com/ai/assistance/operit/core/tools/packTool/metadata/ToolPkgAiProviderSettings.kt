package com.ai.assistance.operit.core.tools.packTool.metadata

import kotlinx.serialization.Serializable

@Serializable
internal data class ToolPkgAiProviderSettings(
    val defaultEndpoint: String? = null,
    val endpointOptions: List<ToolPkgAiProviderEndpointOption> = emptyList(),
    val authMethods: List<ToolPkgAiProviderAuthMethod> = emptyList(),
) {
    val declaresSettings: Boolean
        get() = defaultEndpoint != null || endpointOptions.isNotEmpty() || authMethods.isNotEmpty()

    val usesAnonymousAccessOnly: Boolean
        get() = authMethods.isNotEmpty() && authMethods.all { it.kind == "none" }

    fun resolveEndpoint(value: String): String =
        if (value.isBlank() && defaultEndpoint != null) defaultEndpoint else value

    fun resolveApiKey(value: String): String = if (usesAnonymousAccessOnly) "" else value
}

@Serializable
internal data class ToolPkgAiProviderEndpointOption(val endpoint: String, val label: String)

@Serializable
internal data class ToolPkgAiProviderAuthMethod(val id: String, val kind: String, val label: String)