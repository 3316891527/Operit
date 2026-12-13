package com.ai.assistance.operit.api.chat.protocol.gemini.media

import com.ai.assistance.operit.core.chat.media.MediaLinkParser
import org.json.JSONArray
import org.json.JSONObject

/**
 * 构建包含文本和图片的parts数组
 */
internal fun buildPartsArray(text: String): JSONArray {
    val partsArray = JSONArray()

    val hasImages = MediaLinkParser.hasImageLinks(text)
    val hasMedia = MediaLinkParser.hasMediaLinks(text)

    if (hasImages || hasMedia) {
        val imageLinks = if (hasImages) MediaLinkParser.extractImageLinks(text) else emptyList()
        val mediaLinks = if (hasMedia) MediaLinkParser.extractMediaLinks(text) else emptyList()

        var textWithoutLinks = text
        if (hasImages) {
            textWithoutLinks = MediaLinkParser.removeImageLinks(textWithoutLinks)
        }
        if (hasMedia) {
            textWithoutLinks = MediaLinkParser.removeMediaLinks(textWithoutLinks)
        }
        textWithoutLinks = textWithoutLinks.trim()

        // 添加媒体（音频/视频）
        mediaLinks.forEach { link ->
            partsArray.put(JSONObject().apply {
                put("inline_data", JSONObject().apply {
                    put("mime_type", link.mimeType)
                    put("data", link.base64Data)
                })
            })
        }

        // 添加图片
        imageLinks.forEach { link ->
            partsArray.put(JSONObject().apply {
                put("inline_data", JSONObject().apply {
                    put("mime_type", link.mimeType)
                    put("data", link.base64Data)
                })
            })
        }

        // 添加文本（如果有）
        if (textWithoutLinks.isNotEmpty()) {
            partsArray.put(JSONObject().apply {
                put("text", textWithoutLinks)
            })
        }
    } else if (text.isNotBlank()) {
        // 空文本不能初始化 Part 的 data 成员，会使整份请求被端点以 400 拒绝。
        // 此处只写入非空白正文，其余 Part 的有效性由消息写入入口统一判断。
        partsArray.put(JSONObject().apply {
            put("text", text)
        })
    }

    return partsArray
}
