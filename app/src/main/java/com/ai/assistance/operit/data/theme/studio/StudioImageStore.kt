package com.ai.assistance.operit.data.theme.studio

import android.graphics.Bitmap
import com.ai.assistance.operit.core.theme.studio.StudioMediaTurn
import com.ai.assistance.operit.core.theme.studio.reject
import com.ai.assistance.operit.util.media.ImagePoolManager
import com.ai.assistance.operit.util.media.ImageOutputFormat
import com.ai.assistance.operit.util.media.ImageRegistrationOptions
import java.io.File
import java.util.UUID

/** 聊天专用图不注册进模型图片池。聊天地址是当前进程随机签发的引用，不接受任意文件名或路径。 */
internal object StudioImageStore {
    private data class Preview(val chat: String, val file: File, val owned: Boolean, val ratio: Float, val card: String)
    internal data class CardInfo(val reference: String, val ratio: Float)
    private val previews = linkedMapOf<String, Preview>()

    internal sealed interface Lookup {
        data class Available(val file: File) : Lookup
        data object Expired : Lookup
        data object OtherChat : Lookup
        data object MissingFile : Lookup
    }

    // 宽高来自生成时已有的位图。这里只读内存，首次测量无需等待磁盘或图片解码。
    @Synchronized fun aspectRatio(chat: String, reference: String): Float? =
        previews[reference]?.takeIf { it.chat == chat }?.ratio

    // 上限为 48 张。匹配完整签发内容，不根据任意消息里的 URL 推断可见范围。
    @Synchronized fun cardInfo(chat: String, source: String): CardInfo? {
        val item = previews.entries.firstOrNull { it.value.chat == chat && it.value.card == source } ?: return null
        return CardInfo(item.key, item.value.ratio)
    }

    @Synchronized fun lookup(chat: String, reference: String): Lookup {
        val preview = previews[reference] ?: return Lookup.Expired
        if (preview.chat != chat) return Lookup.OtherChat
        if (!preview.file.isFile) return Lookup.MissingFile
        return Lookup.Available(preview.file)
    }

    fun preview(chat: String, reference: String): File? = (lookup(chat, reference) as? Lookup.Available)?.file

    @Synchronized private fun remove(reference: String) {
        previews.remove(reference)?.takeIf { it.owned }?.file?.delete()
    }

    @Synchronized private fun remember(reference: String, preview: Preview) {
        while (previews.size >= 48) remove(previews.keys.first())
        previews[reference] = preview
    }

    fun register(
        cache: File, turn: StudioMediaTurn, project: String, revision: String,
        delivery: String, bitmaps: List<Bitmap>,
    ): List<String> {
        turn.authorize(delivery)
        if (delivery != "chat" && bitmaps.size > ImagePoolManager.maxPoolSize) {
            reject("RESOURCE_LIMIT", "Too many images for the current image pool")
        }
        val binding = StudioMediaTurn.Binding(project, revision, turn.chatId, turn.cardId)
        val images = mutableListOf<StudioMediaTurn.Image>()
        try {
            for (bitmap in bitmaps) {
                val token = UUID.randomUUID().toString()
                val ratio = bitmap.width.toFloat() / bitmap.height
                val pool = if (delivery == "chat") null else {
                    ImagePoolManager.addImageFromBitmap(bitmap, "image/png", ImageRegistrationOptions(outputFormat = ImageOutputFormat.PNG, maxLongEdge = 1440))
                        .takeUnless { it == "error" } ?: reject("IMAGE_DELIVERY_FAILED", "Failed to register bitmap")
                }
                val image = StudioMediaTurn.Image(binding, token, pool, delivery != "model") {
                    remove(token)
                    if (pool != null) ImagePoolManager.removeImage(pool)
                }
                images.add(image)
                if (delivery == "both") {
                    val file = ImagePoolManager.getPreviewFile(checkNotNull(pool))
                        ?: reject("IMAGE_DELIVERY_FAILED", "Missing image preview")
                    remember(token, Preview(turn.chatId, file, false, ratio, checkNotNull(image.card)))
                } else if (delivery == "chat") {
                    val file = File(cache, "theme-studio-images/$token.png")
                    file.parentFile?.mkdirs()
                    remember(token, Preview(turn.chatId, file, true, ratio, checkNotNull(image.card)))
                    if (!file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }) {
                        reject("IMAGE_DELIVERY_FAILED", "Failed to encode chat preview")
                    }
                }
            }
            turn.stage(binding, delivery, images)
            return images.map { it.reference }
        } catch (e: Exception) {
            images.forEach { it.discard() }
            if (e is java.io.IOException) reject("IMAGE_DELIVERY_FAILED", "Failed to store preview")
            throw e
        }
    }
}
