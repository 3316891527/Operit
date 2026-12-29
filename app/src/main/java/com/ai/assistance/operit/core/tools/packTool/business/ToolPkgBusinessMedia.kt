package com.ai.assistance.operit.core.tools.packTool.business

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.ai.assistance.operit.core.tools.builtin.ToolGetter
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.util.media.ImagePoolManager
import com.ai.assistance.operit.util.media.MediaPoolManager
import org.json.JSONArray
import org.json.JSONObject

internal object ToolPkgBusinessMedia {
    private fun link(type: String, id: String): String = "<link type=\"$type\" id=\"$id\"></link>"

    fun register(args: JSONObject): JSONObject {
        val input = args.getString("base64")
        val type = args.getString("type")
        require(type in setOf("image", "audio", "video") && input.isNotBlank() && input.length <= 28_000_000)
        val mime = when {
            !args.isNull("mimeType") -> args.getString("mimeType")
            input.startsWith("iVBORw0KGgo") -> "image/png"
            input.startsWith("/9j/") -> "image/jpeg"
            input.startsWith("R0lGOD") -> "image/gif"
            input.startsWith("UklGR") && type == "image" -> "image/webp"
            input.startsWith("UklGR") && type == "audio" -> "audio/wav"
            input.startsWith("SUQz") -> "audio/mpeg"
            else -> throw UnsupportedOperationException("Unknown media type: specify mimeType")
        }
        require(mime.startsWith("$type/") && mime.length <= 96)
        val id = if (type == "image") ImagePoolManager.addImageFromBase64(input, mime)
            else MediaPoolManager.addMediaFromBase64(input, mime)
        check(id.isNotBlank() && id != "error") { "Media registration failed" }
        val result = JSONObject().put("id", id).put("link", link(type, id))
        if (type == "image") {
            val image = requireNotNull(ImagePoolManager.getImage(id))
            result.put("mimeType", image.mimeType).put("width", image.width).put("height", image.height)
        } else result.put("mimeType", requireNotNull(MediaPoolManager.getMedia(id)).mimeType)
        return result
    }

    /** 仅采样时不向媒体池登记，也不把全屏画面当成某个指定窗口。 */
    suspend fun frame(context: Context, includeImage: Boolean): JSONObject {
        val (bitmap, original) = ToolGetter.getUITools(context).captureScreenshotBitmap(AITool(name = "capture_screenshot"))
        checkNotNull(bitmap) { "Screen capture unavailable" }
        try {
            val small = Bitmap.createScaledBitmap(bitmap, 32, 24, true)
            val luma = JSONArray()
            try {
                for (y in 0 until 24) for (x in 0 until 32) {
                    val pixel = small.getPixel(x, y)
                    luma.put((Color.red(pixel) * 77 + Color.green(pixel) * 150 + Color.blue(pixel) * 29 + 128) shr 8)
                }
            } finally {
                if (small !== bitmap) small.recycle()
            }
            val result = JSONObject().put("width", bitmap.width).put("height", bitmap.height)
                .put("sourceWidth", original?.first ?: bitmap.width).put("sourceHeight", original?.second ?: bitmap.height)
                .put("luma", luma)
            if (includeImage) {
                val id = ImagePoolManager.addImageFromBitmap(bitmap, "image/png")
                check(id.isNotEmpty() && id != "error") { "Frame registration failed" }
                val image = requireNotNull(ImagePoolManager.getImage(id))
                result.put("width", image.width).put("height", image.height).put("imageLink", link("image", id))
            }
            return result
        } finally {
            bitmap.recycle()
        }
    }
}
