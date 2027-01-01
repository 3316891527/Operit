package com.ai.assistance.operit.api.chat.provider.local

import android.content.Context
import com.ai.assistance.operit.R
import android.util.Base64
import com.ai.assistance.operit.core.chat.media.MediaLinkParser
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.media.FFmpegUtil
import com.ai.assistance.operit.util.media.ImagePoolManager
import com.ai.assistance.operit.util.media.MediaPoolManager
import java.io.File
import java.io.FileOutputStream
import org.json.JSONObject

internal class MnnMediaPreprocessor(
    private val context: Context,
    private val supportsVision: Boolean,
    private val supportsAudio: Boolean,
    private val supportsVideo: Boolean,
) {
    private val TAG = "MNNProvider"
    private var cachedModelIsVisual: Boolean? = null

    private var cachedModelIsAudio: Boolean? = null

    private data class ModelCapabilities(
        val isVisual: Boolean,
        val isAudio: Boolean
    )

    private fun readModelCapabilities(modelDir: String): ModelCapabilities {
        val cachedVisual = cachedModelIsVisual
        val cachedAudio = cachedModelIsAudio
        if (cachedVisual != null && cachedAudio != null) {
            return ModelCapabilities(isVisual = cachedVisual, isAudio = cachedAudio)
        }

        val caps = try {
            val configFile = File(modelDir, "llm_config.json")
            if (!configFile.exists()) {
                ModelCapabilities(isVisual = false, isAudio = false)
            } else {
                val json = JSONObject(configFile.readText())
                ModelCapabilities(
                    isVisual = json.optBoolean("is_visual", false),
                    isAudio = json.optBoolean("is_audio", false)
                )
            }
        } catch (_: Exception) {
            ModelCapabilities(isVisual = false, isAudio = false)
        }

        cachedModelIsVisual = caps.isVisual
        cachedModelIsAudio = caps.isAudio
        return caps
    }

    data class MultimodalPreprocessResult(
        val text: String,
        val tempFiles: List<File>
    )

    private fun ensureMultimodalWorkDir(): File {
        val dir = File(context.cacheDir, "mnn_multimodal")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun extForMimeType(mimeType: String): String {
        val mt = mimeType.lowercase().substringBefore(';')
        return when (mt) {
            "image/png" -> "png"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/ogg", "audio/opus" -> "ogg"
            "audio/webm" -> "webm"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/ogg" -> "ogv"
            else -> mt.substringAfter('/', "bin").ifBlank { "bin" }
        }
    }

    private fun writeBase64ToTempFile(base64: String, mimeType: String, prefix: String): File? {
        if (base64.isBlank()) return null
        val dir = ensureMultimodalWorkDir()
        val ext = extForMimeType(mimeType)
        val out = File(dir, "${prefix}_${System.currentTimeMillis()}_${kotlin.random.Random.nextInt(0, Int.MAX_VALUE)}.$ext")
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            FileOutputStream(out).use { it.write(bytes) }
            out
        } catch (e: Exception) {
            AppLogger.e(TAG, "写入多模态临时文件失败: mimeType=$mimeType", e)
            runCatching { out.delete() }
            null
        }
    }

    private fun transcodeToWav16kMono(input: File): File? {
        val dir = ensureMultimodalWorkDir()
        val out = File(dir, "audio_${System.currentTimeMillis()}_${kotlin.random.Random.nextInt(0, Int.MAX_VALUE)}.wav")
        val inPath = "\"" + input.absolutePath.replace("\"", "\\\"") + "\""
        val outPath = "\"" + out.absolutePath.replace("\"", "\\\"") + "\""
        val ok = FFmpegUtil.executeCommand("-y -i $inPath -vn -ac 1 -ar 16000 -f wav $outPath")
        if (!ok || !out.exists() || out.length() <= 0) {
            runCatching { out.delete() }
            return null
        }
        return out
    }

    private fun extractVideoFrame(input: File): File? {
        val dir = ensureMultimodalWorkDir()
        val out = File(dir, "frame_${System.currentTimeMillis()}_${kotlin.random.Random.nextInt(0, Int.MAX_VALUE)}.jpg")
        val inPath = "\"" + input.absolutePath.replace("\"", "\\\"") + "\""
        val outPath = "\"" + out.absolutePath.replace("\"", "\\\"") + "\""
        val ok = FFmpegUtil.executeCommand(
            "-y -i $inPath -frames:v 1 -vf ${FFmpegUtil.scaleFilterMaxWidth(640)} $outPath"
        )
        if (!ok || !out.exists() || out.length() <= 0) {
            runCatching { out.delete() }
            return null
        }
        return out
    }

    fun preprocessMultimodalText(
        raw: String,
        modelDir: String,
        userAttachments: Boolean,
    ): MultimodalPreprocessResult {
        if (raw.isBlank()) return MultimodalPreprocessResult(raw, emptyList())

        val caps = readModelCapabilities(modelDir)
        val allowVision = supportsVision && caps.isVisual
        val allowAudio = supportsAudio && caps.isAudio
        val allowVideo = supportsVideo && (caps.isAudio || caps.isVisual)

        val tempFiles = mutableListOf<File>()
        val imageCache = mutableMapOf<String, String>()
        val mediaCache = mutableMapOf<String, String>()

        fun imagePathFor(id: String): String? {
            if (id == "error") return null
            imageCache[id]?.let { return it }
            val data = ImagePoolManager.getImage(id) ?: return null
            val file = writeBase64ToTempFile(data.base64, data.mimeType, "img") ?: return null
            tempFiles.add(file)
            val path = file.absolutePath
            imageCache[id] = path
            return path
        }

        fun mediaPathFor(id: String): Pair<String, String>? {
            if (id == "error") return null
            mediaCache[id]?.let { return it to "" }
            val data = MediaPoolManager.getMedia(id) ?: return null
            val file = writeBase64ToTempFile(data.base64, data.mimeType, "media") ?: return null
            tempFiles.add(file)
            mediaCache[id] = file.absolutePath
            return file.absolutePath to data.mimeType
        }

        val notice = if (allowVision && userAttachments && raw.contains("<attachment ")) {
            context.getString(R.string.ai_message_image_attached_multimodal_notice)
        } else null
        var text = if (MediaLinkParser.hasImageLinks(raw)) {
            MediaLinkParser.renderImageInput(raw, notice) { id ->
                if (allowVision) imagePathFor(id)?.let { "<img>$it</img>" } else null
            }
        } else raw
        text = MediaLinkParser.replaceMediaLinks(text) { type, id ->
            if (type == "audio") {
                if (!allowAudio) return@replaceMediaLinks ""
                val (path, _) = mediaPathFor(id) ?: return@replaceMediaLinks ""
                val file = File(path)
                val wav = transcodeToWav16kMono(file)
                if (wav != null) {
                    tempFiles.add(wav)
                    "<audio>${wav.absolutePath}</audio>"
                } else {
                    "<audio>$path</audio>"
                }
            } else {
                if (!allowVideo) return@replaceMediaLinks ""
                val (path, _) = mediaPathFor(id) ?: return@replaceMediaLinks ""
                val file = File(path)
                val parts = mutableListOf<String>()
                if (caps.isVisual && allowVision) {
                    val frame = extractVideoFrame(file)
                    if (frame != null) {
                        tempFiles.add(frame)
                        parts.add("<img>${frame.absolutePath}</img>")
                    }
                }
                if (caps.isAudio && allowAudio) {
                    val wav = transcodeToWav16kMono(file)
                    if (wav != null) {
                        tempFiles.add(wav)
                        parts.add("<audio>${wav.absolutePath}</audio>")
                    }
                }
                parts.joinToString("")
            }
        }

        return MultimodalPreprocessResult(text = text, tempFiles = tempFiles)
    }
}
