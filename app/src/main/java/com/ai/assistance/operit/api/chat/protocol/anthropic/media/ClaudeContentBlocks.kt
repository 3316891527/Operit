package com.ai.assistance.operit.api.chat.protocol.anthropic.media

import com.ai.assistance.operit.core.chat.media.MediaLinkParser
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONArray
import org.json.JSONObject

internal object ClaudeContentBlocks {
    private val EMPTY_MESSAGE_TEXT = "[Empty]"

    /**
     * 构建包含文本和图片的content数组
     */
    private fun appendTextContentBlock(target: JSONArray, text: String): Boolean {
        if (text.isBlank()) {
            return false
        }
        target.put(JSONObject().apply {
            put("type", "text")
            put("text", text)
        })
        return true
    }

    fun nonEmptyContentText(text: String): String {
        return if (text.isBlank()) EMPTY_MESSAGE_TEXT else text
    }

    fun buildContentArray(
        text: String,
        allowEmptyArray: Boolean = false,
        imageNotice: (() -> String)? = null,
    ): JSONArray {
        val contentArray = JSONArray()

        val imageInput = if (MediaLinkParser.hasImageLinks(text)) MediaLinkParser.imageInput(text, imageNotice) else null
        val remaining = imageInput?.text ?: text
        val textWithoutLinks = if (MediaLinkParser.hasMediaLinks(remaining)) {
            AppLogger.w("AIService", "检测到音视频链接，但Claude格式当前仅支持图片，多媒体链接将被移除")
            MediaLinkParser.removeMediaLinks(remaining).trim()
        } else if (imageInput != null) remaining.trim() else remaining
        imageInput?.images?.forEach { link ->
            contentArray.put(JSONObject().apply {
                put("type", "image")
                put("source", JSONObject().apply {
                    put("type", "base64")
                    put("media_type", link.mimeType)
                    put("data", link.base64Data)
                })
            })
        }


        appendTextContentBlock(contentArray, textWithoutLinks)
        if (!allowEmptyArray && contentArray.length() == 0) {
            AppLogger.d("AIService", "发现空的Claude消息，填充为[空消息]")
            appendTextContentBlock(contentArray, EMPTY_MESSAGE_TEXT)
        }

        return contentArray
    }

    fun appendContentBlocks(target: JSONArray, blocks: JSONArray) {
        for (index in 0 until blocks.length()) {
            target.put(blocks.get(index))
        }
    }

}
