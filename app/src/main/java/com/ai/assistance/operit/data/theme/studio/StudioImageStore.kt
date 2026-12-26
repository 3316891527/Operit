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
    private data class Preview(val chat: String, val file: File, val owned: Boolean)
    private val previews = linkedMapOf<String, Preview>()

    @Synchronized fun preview(chat: String, reference: String): File? = previews[reference]?.takeIf {
        it.chat == chat && it.file.isFile
    }?.file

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
                val pool = if (delivery == "chat") null else {
                    ImagePoolManager.addImageFromBitmap(bitmap, "image/png", ImageRegistrationOptions(outputFormat = ImageOutputFormat.PNG, maxLongEdge = 1440))
                        .takeUnless { it == "error" } ?: reject("IMAGE_DELIVERY_FAILED", "Failed to register bitmap")
                }
                images.add(StudioMediaTurn.Image(binding, token, pool, delivery != "model") {
                    remove(token)
                    if (pool != null) ImagePoolManager.removeImage(pool)
                })
                if (delivery == "both") {
                    val file = ImagePoolManager.getPreviewFile(checkNotNull(pool))
                        ?: reject("IMAGE_DELIVERY_FAILED", "Missing image preview")
                    remember(token, Preview(turn.chatId, file, false))
                } else if (delivery == "chat") {
                    val file = File(cache, "theme-studio-images/$token.png")
                    file.parentFile?.mkdirs()
                    remember(token, Preview(turn.chatId, file, true))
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
