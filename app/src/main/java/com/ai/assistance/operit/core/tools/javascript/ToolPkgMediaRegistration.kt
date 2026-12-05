package com.ai.assistance.operit.core.tools.javascript

import android.content.Context
import com.ai.assistance.operit.core.chat.media.MediaLinkBuilder
import com.ai.assistance.operit.util.media.ImagePoolManager
import com.ai.assistance.operit.util.media.MediaPoolManager
import org.json.JSONObject

internal fun registerToolPkgMedia(
    context: Context,
    source: String,
    type: String,
    input: String,
    mimeType: String,
): String {
    val kind = ToolPkgMediaKind.parse(type)
    val payload = when (source) {
        "base64" -> ToolPkgMediaInput.fromBase64(kind, input, mimeType)
        "path" -> ToolPkgMediaInput.fromPath(kind, input)
        else -> throw IllegalArgumentException("Media source must be base64 or path")
    }
    if (kind == ToolPkgMediaKind.IMAGE) {
        val id = ImagePoolManager.addToolPkgImageBytes(payload.bytes, payload.mimeType)
        val image = checkNotNull(ImagePoolManager.getImage(id)) { "Image registration failed" }
        return JSONObject()
            .put("id", id)
            .put("mimeType", image.mimeType)
            .put("link", MediaLinkBuilder.image(context, id))
            .put("width", image.width)
            .put("height", image.height)
            .toString()
    }

    val mime = checkNotNull(payload.mimeType) { "Media MIME type is required" }
    val id = MediaPoolManager.addMediaBytes(payload.bytes, mime)
    val link = when (kind) {
        ToolPkgMediaKind.AUDIO -> MediaLinkBuilder.audio(context, id)
        ToolPkgMediaKind.VIDEO -> MediaLinkBuilder.video(context, id)
        ToolPkgMediaKind.IMAGE -> error("Image registration already handled")
    }
    return JSONObject()
        .put("id", id)
        .put("mimeType", mime)
        .put("link", link)
        .toString()
}
