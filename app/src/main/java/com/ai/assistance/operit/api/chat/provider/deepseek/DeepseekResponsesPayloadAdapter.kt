package com.ai.assistance.operit.api.chat.provider.deepseek

import com.ai.assistance.operit.api.chat.protocol.openai.responses.OpenAIResponsesPayloadAdapter
import com.ai.assistance.operit.core.chat.context.ChatUtils
import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.util.json.copyJsonObject
import com.ai.assistance.operit.util.logging.AppLogger
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

object DeepseekResponsesPayloadAdapter {
    // DeepSeek 的不同 Responses 版本使用过两种思考内容分片类型，回放时保留实际返回的类型。
    private val reasoningContentPartTypes = setOf("reasoning_text", "reasoning_content")

    fun toResponsesRequest(chatStyleRequest: JSONObject): JSONObject {
        val converted = copyJsonObject(chatStyleRequest)

        if (converted.has("max_tokens") && !converted.has("max_output_tokens")) {
            converted.put("max_output_tokens", converted.get("max_tokens"))
            converted.remove("max_tokens")
        }

        if (converted.has("response_format")) {
            val responseFormat = converted.get("response_format")
            val textConfig = converted.optJSONObject("text") ?: JSONObject()
            textConfig.put("format", responseFormat)
            converted.put("text", textConfig)
            converted.remove("response_format")
        }

        moveReasoningEffortToReasoningObject(converted)

        if (converted.has("tools")) {
            val originalTools = converted.optJSONArray("tools")
            if (originalTools != null) {
                converted.put("tools", convertToolsToResponsesFormat(originalTools))
            }
        }

        if (converted.has("messages")) {
            val messages = converted.optJSONArray("messages")
            if (messages != null) {
                converted.put("input", convertMessagesToResponsesInput(messages))
                converted.remove("messages")
            }
        }

        return converted
    }

    fun parseNonStreamingResponse(jsonResponse: JSONObject): OpenAIResponsesPayloadAdapter.ParsedResponseOutput {
        val textChunks = mutableListOf<String>()
        val reasoningChunks = mutableListOf<String>()
        val reasoningMetadataTags = mutableListOf<String>()
        val outputItemMetadataTags = mutableListOf<String>()
        val toolCalls = JSONArray()
        var reasoningObserved = false

        val output = jsonResponse.optJSONArray("output")
        if (output != null) {
            for (i in 0 until output.length()) {
                val item = output.optJSONObject(i) ?: continue
                when (item.optString("type", "")) {
                    "message" -> {
                        val isCommentaryMessage =
                            item.optString("phase", "").trim().equals("commentary", ignoreCase = true)
                        if (isCommentaryMessage) {
                            // Commentary is continuation state for the next request, not a second think block.
                            createCommentaryMetadataTag(item)?.let { metadataTag ->
                                outputItemMetadataTags.add(metadataTag)
                                reasoningObserved = true
                            }
                            continue
                        }
                        val contentArray = item.optJSONArray("content")
                        if (contentArray != null) {
                            for (j in 0 until contentArray.length()) {
                                val part = contentArray.optJSONObject(j) ?: continue
                                when (part.optString("type", "")) {
                                    "output_text", "text" -> {
                                        val text = part.optString("text", "")
                                        if (text.isNotEmpty()) {
                                            textChunks.add(text)
                                        }
                                    }

                                    "reasoning_text", "reasoning_content" -> {
                                        val text = part.optString("text", "")
                                        if (text.isNotEmpty()) {
                                            reasoningObserved = true
                                            reasoningChunks.add(text)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "reasoning" -> {
                        reasoningObserved = true
                        createReasoningMetadataTag(item)?.let { reasoningMetadataTags.add(it) }
                        val contentArray = item.optJSONArray("content")
                        if (contentArray != null) {
                            for (j in 0 until contentArray.length()) {
                                val part = contentArray.optJSONObject(j) ?: continue
                                if (isReasoningContentPart(part)) {
                                    val text = part.optString("text", "")
                                    if (text.isNotEmpty()) {
                                        reasoningChunks.add(text)
                                    }
                                }
                            }
                        }
                    }

                    "function_call" -> {
                        val toolCall = convertFunctionCallItemToChatToolCall(item)
                        if (toolCall != null) {
                            toolCalls.put(toolCall)
                        }
                    }

                    "web_search_call" -> {
                        OpenAIResponsesPayloadAdapter.createOutputItemMetadataTag(item)
                            ?.let { outputItemMetadataTags.add(it) }
                    }
                }
            }
        }

        return OpenAIResponsesPayloadAdapter.ParsedResponseOutput(
            textChunks = textChunks,
            reasoningChunks = reasoningChunks,
            reasoningMetadataTags = reasoningMetadataTags,
            outputItemMetadataTags = outputItemMetadataTags,
            reasoningObserved = reasoningObserved,
            toolCalls = toolCalls,
            usage = OpenAIResponsesPayloadAdapter.parseUsageCounts(jsonResponse.optJSONObject("usage"))
        )
    }

    fun createReasoningMetadataTag(item: JSONObject): String? {
        if (item.optString("type", "") != "reasoning") {
            return null
        }

        val id = item.optString("id", "").trim()
        val content = item.optJSONArray("content") ?: return null
        val hasReasoningText = containsReasoningText(content)
        if (id.isEmpty() || !hasReasoningText) {
            return null
        }

        val payload = JSONObject().apply {
            put("reasoning_id", id)
            put("content", JSONArray(content.toString()))
        }
        val payloadBase64 = Base64.getEncoder().encodeToString(payload.toString().toByteArray(Charsets.UTF_8))
        return ChatMarkupRegex.openAiResponsesReasoningMetaTag(payloadBase64)
    }

    fun createCommentaryMetadataTag(item: JSONObject): String? {
        if (item.optString("type", "") != "message" ||
            !item.optString("phase", "").trim().equals("commentary", ignoreCase = true)
        ) {
            return null
        }

        val content = item.optJSONArray("content") ?: return null
        if (!containsCommentaryText(content)) {
            return null
        }

        // DeepSeek 有时会把思考内容放在 commentary message 中，而不是 reasoning item。
        // 保存原始思考分片，使后续续写请求可以按服务端返回的类型恢复。
        val payload = JSONObject().apply {
            put("type", "message")
            put("role", "assistant")
            val id = item.optString("id", "").trim()
            if (id.isNotEmpty()) {
                put("id", id)
            }
            put("content", JSONArray(content.toString()))
        }
        val payloadBase64 = Base64.getEncoder().encodeToString(payload.toString().toByteArray(Charsets.UTF_8))
        return ChatMarkupRegex.openAiResponsesOutputItemMetaTag(payloadBase64)
    }

    fun createStreamingCommentaryMetadataTag(item: JSONObject, commentaryText: String): String? {
        if (item.optString("type", "") != "message" ||
            !item.optString("phase", "").trim().equals("commentary", ignoreCase = true) ||
            commentaryText.isEmpty()
        ) {
            return null
        }

        val payload = JSONObject().apply {
            put("type", "message")
            put("role", "assistant")
            val id = item.optString("id", "").trim()
            if (id.isNotEmpty()) {
                put("id", id)
            }
            put(
                "content",
                JSONArray().put(
                    JSONObject()
                        .put("type", "output_text")
                        .put("text", commentaryText)
                )
            )
        }
        val payloadBase64 = Base64.getEncoder().encodeToString(payload.toString().toByteArray(Charsets.UTF_8))
        return ChatMarkupRegex.openAiResponsesOutputItemMetaTag(payloadBase64)
    }

    private fun moveReasoningEffortToReasoningObject(requestJson: JSONObject) {
        if (!requestJson.has("reasoning_effort") || requestJson.isNull("reasoning_effort")) {
            return
        }

        val effort = requestJson.optString("reasoning_effort", "").trim()
        requestJson.remove("reasoning_effort")
        if (effort.isEmpty()) {
            return
        }

        val reasoningObject = requestJson.optJSONObject("reasoning") ?: JSONObject()
        val existingEffort = reasoningObject.optString("effort", "").trim()
        if (existingEffort.isEmpty()) {
            reasoningObject.put("effort", effort)
        }
        requestJson.put("reasoning", reasoningObject)
    }

    private fun convertToolsToResponsesFormat(chatTools: JSONArray): JSONArray {
        val converted = JSONArray()

        for (i in 0 until chatTools.length()) {
            val tool = chatTools.optJSONObject(i) ?: continue
            val toolType = tool.optString("type", "")
            if (toolType != "function") {
                converted.put(tool)
                continue
            }

            val function = tool.optJSONObject("function")
            if (function == null) {
                converted.put(tool)
                continue
            }

            val convertedFunction = JSONObject().apply {
                put("type", "function")
                put("name", function.optString("name", ""))
                if (function.has("description")) {
                    put("description", function.get("description"))
                }
                if (function.has("parameters")) {
                    put("parameters", function.get("parameters"))
                }
                if (function.has("strict")) {
                    put("strict", function.get("strict"))
                }
            }

            converted.put(convertedFunction)
        }

        return converted
    }

    private fun convertMessagesToResponsesInput(messages: JSONArray): JSONArray {
        val input = JSONArray()

        for (i in 0 until messages.length()) {
            val message = messages.optJSONObject(i) ?: continue
            val role = message.optString("role", "")
            if (role.isEmpty()) continue

            if (role == "tool") {
                val callId = message.optString("tool_call_id", "")
                if (callId.isNotEmpty()) {
                    val outputContent = extractToolOutputContent(message.opt("content"))
                    input.put(
                        JSONObject().apply {
                            put("type", "function_call_output")
                            put("call_id", callId)
                            put("output", outputContent)
                        }
                    )
                    continue
                }
            }

            if (role == "assistant") {
                val reasoningItemReplayed = appendReasoningItemsFromAssistantMessage(message, input)
                val commentaryMessageReplayed = appendOutputItemsFromAssistantMessage(message, input)
                val convertedContent = convertMessageContentForResponses(
                    content = message.opt("content"),
                    removeThinkingContent = reasoningItemReplayed || commentaryMessageReplayed
                )
                val hasContent =
                    when (convertedContent) {
                        is String -> convertedContent.isNotBlank()
                        is JSONArray -> convertedContent.length() > 0
                        else -> false
                    }

                if (hasContent) {
                    input.put(
                        JSONObject().apply {
                            put("type", "message")
                            put("role", "assistant")
                            put("content", convertedContent)
                        }
                    )
                }

                val toolCalls = message.optJSONArray("tool_calls")
                if (toolCalls != null && toolCalls.length() > 0) {
                    for (j in 0 until toolCalls.length()) {
                        val call = toolCalls.optJSONObject(j) ?: continue
                        val function = call.optJSONObject("function") ?: continue
                        val name = function.optString("name", "")
                        if (name.isEmpty()) continue

                        val callItem = JSONObject().apply {
                            put("type", "function_call")
                            put("name", name)
                            put("arguments", function.optString("arguments", "{}"))
                        }

                        val callId = call.optString("id", "")
                        if (callId.isNotEmpty()) {
                            callItem.put("call_id", callId)
                        }

                        input.put(callItem)
                    }
                }
                continue
            }

            val convertedContent = convertMessageContentForResponses(message.opt("content"))
            val hasContent =
                when (convertedContent) {
                    is String -> convertedContent.isNotBlank()
                    is JSONArray -> convertedContent.length() > 0
                    else -> false
                }

            if (hasContent) {
                val mappedRole =
                    when (role) {
                        "system" -> "developer"
                        else -> role
                    }

                input.put(
                    JSONObject().apply {
                        put("type", "message")
                        put("role", mappedRole)
                        put("content", convertedContent)
                    }
                )
            }
        }

        return input
    }

    private fun convertMessageContentForResponses(
        content: Any?,
        removeThinkingContent: Boolean = false
    ): Any {
        return when (content) {
            null -> ""
            is String -> sanitizeResponsesMessageText(content, removeThinkingContent)
            is JSONArray -> {
                val convertedParts = JSONArray()

                for (i in 0 until content.length()) {
                    val part = content.optJSONObject(i) ?: continue
                    when (part.optString("type", "")) {
                        "text", "output_text", "input_text" -> {
                            val text = sanitizeResponsesMessageText(
                                part.optString("text", ""),
                                removeThinkingContent
                            )
                            if (text.isNotEmpty()) {
                                convertedParts.put(
                                    JSONObject().apply {
                                        put("type", "input_text")
                                        put("text", text)
                                    }
                                )
                            }
                        }

                        "input_image" -> {
                            // 已规范化的图片块可能使用 file_id，保留引用及 detail，避免按 URL 重建时丢图。
                            convertedParts.put(JSONObject(part.toString()))
                        }

                        "file" -> {
                            // Files API 上传后的图片是文件引用，Responses 必须转换为 input_image。
                            val fileId = part.optString("file_id", "")
                            if (fileId.isNotEmpty()) {
                                convertedParts.put(
                                    JSONObject().apply {
                                        put("type", "input_image")
                                        put("file_id", fileId)
                                    }
                                )
                            }
                        }

                        "image_url" -> {
                            val imageUrl =
                                part.optJSONObject("image_url")?.optString("url", "")
                                    ?: part.optString("image_url", "")
                            if (imageUrl.isNotEmpty()) {
                                convertedParts.put(
                                    JSONObject().apply {
                                        put("type", "input_image")
                                        put("image_url", imageUrl)
                                    }
                                )
                            }
                        }

                        "input_audio" -> {
                            val audioObject = part.optJSONObject("input_audio")
                            if (audioObject != null) {
                                convertedParts.put(
                                    JSONObject().apply {
                                        put("type", "input_audio")
                                        put("input_audio", audioObject)
                                    }
                                )
                            }
                        }

                        "input_file" -> {
                            val fileData = part.optString("file_data", "")
                            val fileName = part.optString("filename", "")
                            if (fileData.isNotEmpty() && fileName.isNotEmpty()) {
                                convertedParts.put(
                                    JSONObject().apply {
                                        put("type", "input_file")
                                        put("filename", fileName)
                                        put("file_data", fileData)
                                    }
                                )
                            }
                        }

                        else -> {
                            val text = sanitizeResponsesMessageText(
                                part.optString("text", ""),
                                removeThinkingContent
                            )
                            if (text.isNotEmpty()) {
                                convertedParts.put(
                                    JSONObject().apply {
                                        put("type", "input_text")
                                        put("text", text)
                                    }
                                )
                            }
                        }
                    }
                }

                convertedParts
            }

            else -> content.toString()
        }
    }

    private fun sanitizeResponsesMessageText(
        content: String,
        removeThinkingContent: Boolean
    ): String {
        val visibleContent =
            if (removeThinkingContent) ChatUtils.removeThinkingContent(content) else content
        return ChatUtils.stripOpenAiResponsesProtocolMarkup(visibleContent)
    }

    private fun extractToolOutputContent(content: Any?): Any {
        return when (content) {
            is JSONArray -> {
                val convertedContent = convertMessageContentForResponses(content)
                if (convertedContent is JSONArray && convertedContent.length() > 0) {
                    convertedContent
                } else {
                    extractToolOutputText(content)
                }
            }

            is String -> ChatUtils.stripOpenAiResponsesProtocolMarkup(content)
            else -> extractToolOutputText(content)
        }
    }

    private fun extractToolOutputText(content: Any?): String {
        return when (content) {
            null -> ""
            is String -> content
            is JSONArray -> {
                val parts = mutableListOf<String>()
                for (i in 0 until content.length()) {
                    val part = content.optJSONObject(i) ?: continue
                    val type = part.optString("type", "")
                    if (type == "text" || type == "output_text" || type == "input_text") {
                        val text = part.optString("text", "")
                        if (text.isNotEmpty()) {
                            parts.add(text)
                        }
                    }
                }
                if (parts.isNotEmpty()) parts.joinToString("\n") else content.toString()
            }

            else -> content.toString()
        }
    }

    private fun appendReasoningItemsFromAssistantMessage(message: JSONObject, input: JSONArray): Boolean {
        val content = message.opt("content")
        val payloads = when (content) {
            is String -> ChatMarkupRegex.extractOpenAiResponsesReasoningPayloads(content)
            is JSONArray -> extractReasoningPayloadsFromContentArray(content)
            else -> emptyList()
        }
        var itemReplayed = false

        payloads.forEach { payloadBase64 ->
            runCatching {
                val decodedPayload = String(Base64.getDecoder().decode(payloadBase64), Charsets.UTF_8)
                if (appendReasoningItemFromMetadata(JSONObject(decodedPayload), input)) {
                    itemReplayed = true
                }
            }.onFailure { e ->
                AppLogger.w("DeepseekProvider", "DeepSeek Responses reasoning metadata decode failed", e)
            }
        }

        return itemReplayed
    }

    private fun appendOutputItemsFromAssistantMessage(message: JSONObject, input: JSONArray): Boolean {
        val content = message.opt("content")
        val payloads = when (content) {
            is String -> ChatMarkupRegex.extractOpenAiResponsesOutputItemPayloads(content)
            is JSONArray -> extractOutputItemPayloadsFromContentArray(content)
            else -> emptyList()
        }
        var commentaryMessageReplayed = false

        payloads.forEach { payloadBase64 ->
            runCatching {
                val decodedPayload = String(Base64.getDecoder().decode(payloadBase64), Charsets.UTF_8)
                if (appendOutputItemFromMetadata(JSONObject(decodedPayload), input)) {
                    commentaryMessageReplayed = true
                }
            }.onFailure { e ->
                AppLogger.w("DeepseekProvider", "DeepSeek Responses output item metadata decode failed", e)
            }
        }

        return commentaryMessageReplayed
    }

    private fun extractReasoningPayloadsFromContentArray(content: JSONArray): List<String> {
        val payloads = mutableListOf<String>()
        for (i in 0 until content.length()) {
            val part = content.optJSONObject(i) ?: continue
            val text = part.optString("text", "")
            if (text.isNotEmpty()) {
                payloads.addAll(ChatMarkupRegex.extractOpenAiResponsesReasoningPayloads(text))
            }
        }
        return payloads
    }

    private fun extractOutputItemPayloadsFromContentArray(content: JSONArray): List<String> {
        val payloads = mutableListOf<String>()
        for (i in 0 until content.length()) {
            val part = content.optJSONObject(i) ?: continue
            val text = part.optString("text", "")
            if (text.isNotEmpty()) {
                payloads.addAll(ChatMarkupRegex.extractOpenAiResponsesOutputItemPayloads(text))
            }
        }
        return payloads
    }

    private fun appendReasoningItemFromMetadata(metadata: JSONObject, input: JSONArray): Boolean {
        val reasoningId = metadata.optString("reasoning_id", "").trim()
        val content = metadata.optJSONArray("content") ?: return false
        if (reasoningId.isEmpty() || !containsReasoningText(content)) {
            return false
        }

        input.put(
            JSONObject().apply {
                put("type", "reasoning")
                put("id", reasoningId)
                put("content", JSONArray(content.toString()))
            }
        )
        return true
    }

    private fun appendOutputItemFromMetadata(metadata: JSONObject, input: JSONArray): Boolean {
        when (metadata.optString("type", "")) {
            "web_search_call" -> {
                if (metadata.optString("id", "").trim().isEmpty()) {
                    return false
                }
                input.put(JSONObject(metadata.toString()))
            }

            "message" -> {
                if (metadata.optString("role", "") != "assistant") {
                    return false
                }
                val content = metadata.optJSONArray("content") ?: return false
                val reasoningContent = convertCommentaryContentToReasoningContent(content)
                if (reasoningContent.length() == 0) {
                    return false
                }
                // 思考模式下的工具调用需要先回放思考分片；commentary message 中的思考内容也要按思考类型回放，避免被当作正文导致 400。
                val reasoningItem = JSONObject().apply {
                    put("type", "reasoning")
                    val id = metadata.optString("id", "").trim()
                    if (id.isNotEmpty()) {
                        put("id", id)
                    }
                    put("content", reasoningContent)
                }
                input.put(reasoningItem)
                return true
            }

            else -> return false
        }

        return false
    }

    private fun containsReasoningText(content: JSONArray): Boolean {
        return (0 until content.length()).any { index ->
            val part = content.optJSONObject(index) ?: return@any false
            isReasoningContentPart(part)
        }
    }

    private fun isReasoningContentPart(part: JSONObject): Boolean {
        return part.optString("type", "") in reasoningContentPartTypes &&
            part.optString("text", "").isNotEmpty()
    }

    private fun containsCommentaryText(content: JSONArray): Boolean {
        return convertCommentaryContentToReasoningContent(content).length() > 0
    }

    private fun convertCommentaryContentToReasoningContent(content: JSONArray): JSONArray {
        val reasoningContent = JSONArray()
        for (index in 0 until content.length()) {
            val part = content.optJSONObject(index) ?: continue
            val partType = part.optString("type", "")
            if (partType !in setOf("output_text", "text") && !isReasoningContentPart(part)) {
                continue
            }
            val text = part.optString("text", "")
            if (text.isEmpty()) {
                continue
            }
            reasoningContent.put(
                JSONObject()
                    .put(
                        "type",
                        if (partType in reasoningContentPartTypes) partType else "reasoning_text"
                    )
                    .put("text", text)
            )
        }
        return reasoningContent
    }

    private fun convertFunctionCallItemToChatToolCall(item: JSONObject): JSONObject? {
        val name = item.optString("name", "")
        if (name.isEmpty()) return null

        val arguments = item.optString("arguments", "{}").ifBlank { "{}" }
        val callId = item.optString("call_id", item.optString("id", ""))

        return JSONObject().apply {
            if (callId.isNotEmpty()) {
                put("id", callId)
            }
            put("type", "function")
            put(
                "function",
                JSONObject().apply {
                    put("name", name)
                    put("arguments", arguments)
                }
            )
        }
    }
}
