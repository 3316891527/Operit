package com.ai.assistance.operit.api.chat.protocol.openai.media

import com.ai.assistance.operit.api.chat.runtime.writeOutputImage
import android.net.Uri
import android.util.Base64
import com.ai.assistance.operit.api.chat.protocol.openai.stream.ImageBufferState
import com.ai.assistance.operit.api.chat.protocol.openai.stream.OpenAIStreamProcessor
import com.ai.assistance.operit.api.chat.protocol.openai.stream.StreamEmitter
import com.ai.assistance.operit.api.chat.protocol.openai.stream.StreamingState
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

internal fun OpenAIStreamProcessor.outputMimeTypeFromFormat(format: String?): String {
    return when (format?.lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> "image/png"
    }
}

internal suspend fun OpenAIStreamProcessor.downloadBytes(url: String): ByteArray? {
    return try {
        val request = Request.Builder().url(url).get().build()
        val response = withContext(Dispatchers.IO) { client.newCall(request).execute() }
        response.use {
            if (!it.isSuccessful) return null
            val body = it.body ?: return null
            body.bytes()
        }
    } catch (_: Exception) {
        null
    }
}

internal suspend fun OpenAIStreamProcessor.emitImageMarkdown(emitter: StreamEmitter, imageUri: Uri, alt: String) {
    val safeAlt = alt.ifBlank { "image" }
    emitter.emitContent("\n![${safeAlt}](${imageUri})\n")
}

internal suspend fun OpenAIStreamProcessor.flushImageBuffers(state: StreamingState, emitter: StreamEmitter) {
    if (state.imageBuffers.isEmpty()) return
    val pending = state.imageBuffers.toMap()
    state.imageBuffers.clear()
    pending.forEach { (index, bufferState) ->
        val bytes = bufferState.bytes.toByteArray()
        if (bytes.isNotEmpty()) {
            val uri = writeOutputImage(bytes, bufferState.mimeType, "openai_image_$index")
            if (uri != null) {
                emitImageMarkdown(emitter, uri, "openai_image_$index")
            }
        }
    }
}

internal suspend fun OpenAIStreamProcessor.tryHandleOpenAiImageResponse(
    json: JSONObject,
    emitter: StreamEmitter,
    state: StreamingState?
): Boolean {
    val dataArr = json.optJSONArray("data")
    if (dataArr != null && dataArr.length() > 0) {
        for (i in 0 until dataArr.length()) {
            val obj = dataArr.optJSONObject(i) ?: continue
            val b64 = obj.optString("b64_json", "")
            val url = obj.optString("url", "")
            val mimeType = outputMimeTypeFromFormat(obj.optString("output_format", "").ifBlank { null })
            if (b64.isNotEmpty()) {
                val bytes = try {
                    Base64.decode(b64, Base64.DEFAULT)
                } catch (_: Exception) {
                    null
                }
                if (bytes != null && bytes.isNotEmpty()) {
                    val uri = writeOutputImage(bytes, mimeType, "openai_image_$i")
                    if (uri != null) {
                        emitImageMarkdown(emitter, uri, "openai_image_$i")
                    }
                }
            } else if (url.isNotEmpty()) {
                val bytes = downloadBytes(url)
                if (bytes != null && bytes.isNotEmpty()) {
                    val uri = writeOutputImage(bytes, mimeType, "openai_image_$i")
                    if (uri != null) {
                        emitImageMarkdown(emitter, uri, "openai_image_$i")
                    }
                }
            }
        }
        return true
    }

    val eventType = json.optString("type", "")
    if (eventType.startsWith("image_generation.")) {
        val b64 = json.optString("b64_json", "")
        val idx = json.optInt("partial_image_index", 0)
        val format = json.optString("output_format", "").ifBlank { null }
        val mimeType = outputMimeTypeFromFormat(format)
        if (state != null && b64.isNotEmpty()) {
            val decoded = try {
                Base64.decode(b64, Base64.DEFAULT)
            } catch (_: Exception) {
                null
            }
            if (decoded != null) {
                val buf = state.imageBuffers.getOrPut(idx) { ImageBufferState() }
                buf.mimeType = mimeType
                buf.bytes.write(decoded)
            }
            if (eventType != "image_generation.partial_image") {
                flushImageBuffers(state, emitter)
            }
        }
        return true
    }

    val outputArr = json.optJSONArray("output")
    if (outputArr != null && outputArr.length() > 0) {
        var handledAny = false
        for (i in 0 until outputArr.length()) {
            val item = outputArr.optJSONObject(i) ?: continue
            val contentArr = item.optJSONArray("content") ?: continue
            for (j in 0 until contentArr.length()) {
                val part = contentArr.optJSONObject(j) ?: continue
                val partType = part.optString("type", "")
                if (partType == "output_text" || partType == "text") {
                    val text = part.optString("text", "")
                    if (text.isNotEmpty()) {
                        emitter.emitContent(text)
                        handledAny = true
                    }
                }
                val mimeType = part.optString("mime_type", part.optString("mimeType", "image/png"))
                val b64 = part.optString("b64_json", part.optString("data", ""))
                val imageUrlObj = part.optJSONObject("image_url")
                val url = part.optString("url", imageUrlObj?.optString("url", "") ?: part.optString("image_url", ""))
                val isImage = partType.contains("image") || mimeType.startsWith("image/")
                if (isImage) {
                    if (b64.isNotEmpty()) {
                        val bytes = try {
                            Base64.decode(b64, Base64.DEFAULT)
                        } catch (_: Exception) {
                            null
                        }
                        if (bytes != null && bytes.isNotEmpty()) {
                            val uri = writeOutputImage(bytes, mimeType, "openai_image_${i}_$j")
                            if (uri != null) {
                                emitImageMarkdown(emitter, uri, "openai_image_${i}_$j")
                                handledAny = true
                            }
                        }
                    } else if (url.isNotEmpty()) {
                        val bytes = downloadBytes(url)
                        if (bytes != null && bytes.isNotEmpty()) {
                            val uri = writeOutputImage(bytes, mimeType, "openai_image_${i}_$j")
                            if (uri != null) {
                                emitImageMarkdown(emitter, uri, "openai_image_${i}_$j")
                                handledAny = true
                            }
                        }
                    }
                }
            }
        }
        return handledAny
    }

    return false
}
