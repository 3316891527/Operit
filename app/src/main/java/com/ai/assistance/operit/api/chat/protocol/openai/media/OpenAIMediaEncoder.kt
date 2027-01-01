package com.ai.assistance.operit.api.chat.protocol.openai.media

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.chat.context.ChatUtils
import com.ai.assistance.operit.core.chat.media.ImageLink
import com.ai.assistance.operit.core.chat.media.MediaLink
import com.ai.assistance.operit.core.chat.media.MediaLinkParser
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONArray
import org.json.JSONObject

internal class OpenAIMediaEncoder(
    private val supportsVision: Boolean,
    private val supportsAudio: Boolean,
    private val supportsVideo: Boolean,
    private val supportsFiles: Boolean,
    private val useResponsesApi: Boolean,
    private val buildAudioContentPartOverride: (MediaLink) -> JSONObject,
    private val buildInputAudioPayloadOverride: (MediaLink) -> JSONObject,
    private val buildImageContentPartOverride: (ImageLink) -> JSONObject,
) {
    fun audioFormatFromMime(mimeType: String): String {
        return when (mimeType.lowercase()) {
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/ogg" -> "ogg"
            "audio/webm" -> "webm"
            else -> mimeType.substringAfter("/", "wav")
        }
    }

    /** 音频内容类型由服务商协议决定，兼容接口不一定接受 OpenAI 的 input_audio。 */
    fun buildAudioContentPart(link: MediaLink): JSONObject {
        return JSONObject().apply {
            put("type", "input_audio")
            put("input_audio", buildInputAudioPayloadOverride(link))
        }
    }

    fun buildInputAudioPayload(link: MediaLink): JSONObject {
        return JSONObject().apply {
            put("data", link.base64Data)
            put("format", audioFormatFromMime(link.mimeType))
        }
    }

    private fun inputContentText(text: String): String {
        return if (useResponsesApi) {
            text
        } else {
            ChatUtils.stripOpenAiResponsesProtocolMarkup(text)
        }
    }

    private fun canCarryUserRichContent(role: String): Boolean {
        return role.equals("user", ignoreCase = true) ||
            role.equals("summary", ignoreCase = true)
    }

    private fun canCarryResponsesToolImages(role: String): Boolean {
        return useResponsesApi && role.equals("tool", ignoreCase = true)
    }

    fun appendReadableImageMessageIfNeeded(
        messagesArray: JSONArray,
        sourceContent: String,
        sourceLabel: String
    ) {
        appendReadableImageMessageIfNeeded(messagesArray, listOf(sourceContent), sourceLabel)
    }

    fun appendReadableImageMessageIfNeeded(
        messagesArray: JSONArray,
        sourceContents: List<String>,
        sourceLabel: String
    ) {
        if (!supportsVision) return

        val imageLinks = mutableListOf<ImageLink>()
        val seenIds = mutableSetOf<String>()
        sourceContents.forEach { sourceContent ->
            val contentText = inputContentText(sourceContent)
            if (!MediaLinkParser.hasImageLinks(contentText)) return@forEach
            MediaLinkParser.extractImageLinks(contentText).forEach { link ->
                if (seenIds.add(link.id)) {
                    imageLinks.add(link)
                }
            }
        }

        if (imageLinks.isEmpty()) return

        val contentArray = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("type", "text")
                    put(
                        "text",
                        if (imageLinks.size == 1) {
                            "The previous $sourceLabel included this image."
                        } else {
                            "The previous $sourceLabel included these images."
                        }
                    )
                }
            )
        }
        imageLinks.forEach { link ->
            contentArray.put(
                JSONObject().apply {
                    put("type", "image_url")
                    put(
                        "image_url",
                        JSONObject().apply {
                            put("url", "data:${link.mimeType};base64,${link.base64Data}")
                        }
                    )
                }
            )
        }

        messagesArray.put(
            JSONObject().apply {
                put("role", "user")
                put("content", contentArray)
            }
        )
    }

    /**
     * 构建content字段（可能是字符串或数组）
     * @param text 要处理的文本内容
     * @param role API消息角色；user/summary允许注入多媒体内容，Responses的tool输出可携带结构化图片
     * @return 纯文本字符串或包含图片和文本的JSONArray
     */
    fun buildContentField(context: Context, text: String, role: String = "user"): Any {
        val contentText = inputContentText(text)
        val allowUserRichContent = canCarryUserRichContent(role)
        val allowResponsesToolImages = canCarryResponsesToolImages(role)
        val hasImages = MediaLinkParser.hasImageLinks(contentText)
        val hasMedia = MediaLinkParser.hasMediaLinks(contentText)

        val mediaLinks = if (hasMedia) MediaLinkParser.extractMediaLinks(contentText) else emptyList()
        val imageLinks = if (hasImages) MediaLinkParser.extractImageLinks(contentText) else emptyList()

        val audioLinks = mediaLinks.filter { it.type == "audio" }
        val videoLinks = mediaLinks.filter { it.type == "video" }
        val fileLinks = mediaLinks.filter { it.type == "file" }

        val hasSupportedMedia =
            (supportsAudio && audioLinks.isNotEmpty()) ||
                (supportsVideo && videoLinks.isNotEmpty()) ||
                (supportsFiles && fileLinks.isNotEmpty())

        // 仅调整发往 Responses 的副本，原消息继续为预览和原件绑定提供路径。
        var textWithoutLinks = if (useResponsesApi && allowUserRichContent && supportsVision && imageLinks.isNotEmpty()) {
            MediaLinkParser.withoutDirectImageMetadata(
                contentText,
                imageLinks.mapTo(mutableSetOf()) { it.id },
                context.getString(R.string.ai_message_image_attached_multimodal_notice),
            )
        } else {
            contentText
        }
        if (hasMedia) {
            textWithoutLinks = MediaLinkParser.removeMediaLinks(textWithoutLinks)
        }
        if (hasImages) {
            textWithoutLinks = MediaLinkParser.removeImageLinks(textWithoutLinks)
        }
        textWithoutLinks = textWithoutLinks.trim()

        if (audioLinks.isNotEmpty() && !supportsAudio) {
            AppLogger.w("AIService", "检测到音频链接，但当前Provider不支持音频多模态输入，已移除音频。原始文本长度: ${contentText.length}, 处理后: ${textWithoutLinks.length}")
        }
        if (videoLinks.isNotEmpty() && !supportsVideo) {
            AppLogger.w("AIService", "检测到视频链接，但当前Provider不支持视频多模态输入，已移除视频。原始文本长度: ${contentText.length}, 处理后: ${textWithoutLinks.length}")
        }
        if (imageLinks.isNotEmpty() && !supportsVision) {
            AppLogger.w("AIService", "检测到图片链接，但当前Provider不支持图片处理，已移除图片。原始文本长度: ${contentText.length}, 处理后: ${textWithoutLinks.length}")
        }

        val hasAnySupportedRichContent =
            (allowUserRichContent && hasSupportedMedia) ||
                ((allowUserRichContent || allowResponsesToolImages) &&
                    supportsVision &&
                    imageLinks.isNotEmpty())
        if (!hasAnySupportedRichContent) {
            if (textWithoutLinks.isNotEmpty()) return textWithoutLinks

            return when {
                audioLinks.isNotEmpty() || videoLinks.isNotEmpty() -> context.getString(R.string.openai_audio_video_omitted)
                imageLinks.isNotEmpty() -> context.getString(R.string.openai_image_omitted)
                fileLinks.isNotEmpty() -> context.getString(R.string.openai_file_omitted)
                else -> "[Empty]"
            }
        }

        val contentArray = JSONArray()

        if (allowUserRichContent && supportsAudio) {
            audioLinks.forEach { link ->
                contentArray.put(buildAudioContentPartOverride(link))
            }
        }

        if (allowUserRichContent && supportsVideo) {
            videoLinks.forEach { link ->
                contentArray.put(JSONObject().apply {
                    put("type", "video_url")
                    put(
                        "video_url",
                        JSONObject().apply {
                            put("url", "data:${link.mimeType};base64,${link.base64Data}")
                        }
                    )
                })
            }
        }

        if (allowUserRichContent && supportsFiles) {
            fileLinks.forEach { link ->
                val fileName = requireNotNull(link.fileName?.takeIf { it.isNotBlank() })
                contentArray.put(JSONObject().apply {
                    put("type", "input_file")
                    put("filename", fileName)
                    put("file_data", "data:${link.mimeType};base64,${link.base64Data}")
                })
            }
        }

        if ((allowUserRichContent || allowResponsesToolImages) && supportsVision) {
            imageLinks.forEach { link ->
                contentArray.put(buildImageContentPartOverride(link))
            }
        }

        if (textWithoutLinks.isNotEmpty()) {
            contentArray.put(JSONObject().apply {
                put("type", "text")
                put("text", textWithoutLinks)
            })
        }
        return contentArray
    }

    /**
     * 构建单张图片的内容块（OpenAI兼容格式：image_url + base64 data URL）。
     * 子类可覆写以改用其他传输方式（例如 DeepSeek Files API 的 file_id 引用）。
     * @param link 图片链接
     * @return 图片内容块 JSONObject
     */
    fun buildImageContentPart(link: ImageLink): JSONObject {
        return JSONObject().apply {
            put("type", "image_url")
            put("image_url", JSONObject().apply {
                put("url", "data:${link.mimeType};base64,${link.base64Data}")
            })
        }
    }
}
