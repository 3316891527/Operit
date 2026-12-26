package com.ai.assistance.operit.core.theme.studio

import java.util.UUID

/** 每次最外层工具调用独占；只接受宿主注册的图片，脚本返回的 JSON 不能自行指定图片池引用。 */
internal class StudioMediaTurn(
    val chatId: String,
    val cardId: String?,
    val modelImages: Boolean,
    val chatImages: Boolean,
) {
    data class Binding(val project: String, val revision: String, val chat: String, val card: String?)
    data class Image(
        val binding: Binding,
        val reference: String,
        val poolId: String?,
        val display: Boolean,
        val discard: () -> Unit,
    ) {
        // 预览登记和发送共用同一张卡片，未授权展示的模型图片没有卡片。
        val card: String? = if (!display) null else run {
            val surface = "studio-" + UUID.randomUUID()
            """{"version":"v0.9","createSurface":{"surfaceId":"$surface","catalogId":"https://operit.ai/a2ui/catalog/v1"}}
{"version":"v0.9","updateComponents":{"surfaceId":"$surface","components":[{"id":"root","component":"Image","url":"$SCHEME${reference}","label":"Theme Studio"}]}}"""
        }
    }

    data class Output(val payload: String, val cards: List<String>)

    private val pending = mutableListOf<Image>()
    private var closed = false

    fun authorize(delivery: String) {
        if (delivery !in setOf("model", "chat", "both")) reject("INVALID_ARGUMENT", "Unknown delivery")
        if (delivery != "chat" && !modelImages) reject("IMAGE_INPUT_UNAVAILABLE", "Direct image input disabled") {
            if (chatImages) put("available", listOf("chat").strings())
        }
        if (delivery != "model" && !chatImages) reject("IMAGE_DELIVERY_FAILED", "Chat presentation unavailable")
    }

    @Synchronized fun stage(binding: Binding, delivery: String, images: List<Image>) {
        authorize(delivery)
        if (closed || chatId != binding.chat || cardId != binding.card || images.isEmpty() || images.any {
                it.binding != binding || it.display != (delivery != "model") ||
                    (it.poolId != null) != (delivery != "chat") || !id.matches(it.reference) ||
                    it.poolId?.let { value -> !id.matches(value) } == true
            }) reject("IMAGE_DELIVERY_FAILED", "Invalid image scope")
        if (pending.size + images.size > 12) reject("RESOURCE_LIMIT", "Too many images in one invocation")
        pending.addAll(images)
    }

    @Synchronized fun hasImages(): Boolean = pending.isNotEmpty()

    @Synchronized fun finish(raw: String, maxChars: Int, available: (String) -> Boolean): Output? {
        if (closed || pending.isEmpty()) return null
        val ids = pending.mapNotNull { it.poolId }
        if (ids.any { !available(it) }) reject("IMAGE_EXPIRED", "Image no longer available")
        // 工具结果文本不携带可执行媒体标记。仅把本次明确授权的模型图片交给原媒体解析器。
        val payload = buildString {
            append(raw.replace("<", "\\u003c"))
            ids.forEach { append("\n<link type=\"image\" id=\"$it\"></link>") }
        }
        if (payload.length + 512 > maxChars) reject("IMAGE_DELIVERY_FAILED", "Result cannot fit all images")
        val cards = pending.mapNotNull { it.card }
        closed = true
        pending.clear()
        return Output(payload, cards)
    }

    @Synchronized fun close() {
        closed = true
        pending.forEach { it.discard() }
        pending.clear()
    }

    companion object {
        const val SCHEME = "operit-studio:"
        private val id = Regex("[a-zA-Z0-9_-]{1,80}")
    }
}
