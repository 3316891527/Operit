package com.ai.assistance.operit.api.chat.protocol.openai.responses


data class ResponsesWebSearchSource(
    val type: String,
    val title: String,
    val url: String,
    val metadata: Map<String, String> = emptyMap()
)
