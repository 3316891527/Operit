package com.ai.assistance.operit.api.chat.model

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.core.chat.protocol.ThinkingMarkup
import com.ai.assistance.operit.core.chat.protocol.ToolCallMarkup
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 只在本地应答指定的 echo，不向工具执行器分发模型返回的其他调用。 */
internal suspend fun probeGeminiEcho(send: suspend (List<PromptTurn>) -> String): Boolean {
    val request = PromptTurn(PromptTurnKind.USER, "Call echo once with text ping. After the result, reply with its text.")
    val response = send(listOf(request))
    val call = ToolCallMarkup.findCalls(response).singleOrNull() ?: return false
    if (call.groupValues[2] != "echo") return false
    val param = ChatMarkupRegex.toolParamPattern.findAll(call.groupValues[3]).singleOrNull() ?: return false
    if (param.groupValues[1] != "text" || param.groupValues[2].trim() != "ping") return false

    currentCoroutineContext().ensureActive()
    val tag = ChatMarkupRegex.generateRandomToolResultTagName()
    // 保留原始回复中的协议片段，不根据工具名重新合成模型历史。
    val answer = send(listOf(
        request,
        PromptTurn(PromptTurnKind.ASSISTANT, response),
        PromptTurn(PromptTurnKind.TOOL_RESULT, """<$tag name="echo" status="success"><content>ping</content></$tag>"""),
    ))
    return ToolCallMarkup.findCalls(answer).isEmpty() &&
        ChatMarkupRegex.removeGeminiThoughtSignatureMeta(ThinkingMarkup.remove(answer))
            .contains("ping", ignoreCase = true)
}
