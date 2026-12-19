package com.ai.assistance.operit.api.chat.provider.openai.astra

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import com.ai.assistance.operit.util.media.FFmpegUtil
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.CancellationException
import okio.buffer
import okio.sink
import org.json.JSONArray
import org.json.JSONObject

/** 只解码本轮已选的内联视频，临时文件不使用外部名称或模型提供的路径。 */
internal class AstraVideoReader(context: Context) : Closeable {
    private val cache = context.cacheDir
    private val files = mutableMapOf<String, File>()
    private var remaining = 16 * 1024 * 1024

    fun read(url: String, call: JSONObject, checkpoint: () -> Unit): Any {
        checkpoint()
        val file = files.getOrPut(url) {
            val body = AstraMedia.DecodedMediaBody(url, url.substringAfter("data:").substringBefore(';'))
            if (body.contentLength() + 32L * 1024 * 1024 > cache.usableSpace) throw IOException("视频解码临时空间不足")
            val copy = File.createTempFile("astra-video-", ".media", cache)
            try {
                copy.sink().buffer().use { body.writeTo(it) }
                copy
            } catch (error: Exception) {
                copy.delete()
                throw error
            }
        }
        checkpoint()
        val decoder = MediaMetadataRetriever()
        val available = remaining
        try {
            decoder.setDataSource(file.path)
            fun field(key: Int) = decoder.extractMetadata(key)
            val duration = checkNotNull(field(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong() / 1000.0
            val rotated = field(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() in listOf(90, 270)
            val width = checkNotNull(field(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)).toInt()
            val height = checkNotNull(field(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)).toInt()
            val hasAudio = field(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            require(duration > 0 && width > 0 && height > 0 && width.toLong() * height <= 10_000_000)
            if (call.getString("type") == "video_metadata_call") {
                return JSONObject().put("duration_seconds", duration).put("has_audio", hasAudio)
                    .put("width", if (rotated) height else width).put("height", if (rotated) width else height)
                    .put("source_fps", frameRate(file))
            }
            val start = call.getDouble("start_seconds")
            val end = minOf(call.getDouble("end_seconds").also { require(it.isFinite()) }, duration)
            val modes = call.getJSONArray("modalities").let { a -> (0 until a.length()).map { a.getString(it) } }
            require(("frames" in modes) == (call.optJSONObject("frames") != null))
            require(start >= 0 && start < end && end - start <= 120 && modes.all { it == "audio" || it == "frames" })
            val out = JSONObject()
            if ("frames" in modes) {
                val options = call.getJSONObject("frames")
                val fps = options.getDouble("fps")
                require(fps > 0 && fps <= 60 && (end - start) * fps <= 64)
                val frames = JSONArray()
                for (index in 0 until 64) {
                    val time = start + index / fps
                    if (time >= end) break
                    checkpoint()
                    val frame = decoder.getFrameAtTime((time * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: error("无可用帧")
                    val data = encodeFrame(frame, options)
                    frames.put(JSONObject().put("timestamp_seconds", time).put("image_url", data))
                }
                out.put("frames", frames)
            }
            if ("audio" in modes && hasAudio) {
                checkpoint()
                val audio = audioClip(file, start, end - start)
                out.put("audio", JSONObject().put("start_seconds", start).put("audio_url", audio))
            }
            return if (out.length() == 0) "No audio track. Request frames instead." else out
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            remaining = available
            if (call.optString("type") == "video_metadata_call") throw IOException("无法读取本地视频元数据")
            return "Cannot decode this interval. Try a shorter range or fewer, smaller frames."
        } finally {
            decoder.release()
        }
    }

    private fun frameRate(file: File): Double {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") != true) continue
                if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    val rate = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }
                        .getOrElse { format.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }
                    if (rate.isFinite() && rate > 0) return rate
                }
                extractor.selectTrack(index)
                val first = extractor.sampleTime
                repeat(12) { step ->
                    if (extractor.advance() && extractor.sampleTime > first) {
                        return (step + 1) * 1e6 / (extractor.sampleTime - first)
                    }
                }
                break
            }
            throw IOException("缺少视频帧率")
        } finally { extractor.release() }
    }

    private fun encodeFrame(source: Bitmap, options: JSONObject): String {
        var frame = source
        fun replace(next: Bitmap) {
            if (next !== frame) frame.recycle()
            frame = next
        }
        try {
            options.optJSONObject("crop")?.let {
                val x = it.getInt("x"); val y = it.getInt("y")
                val w = it.getInt("width"); val h = it.getInt("height")
                require(x >= 0 && y >= 0 && w in 1..(frame.width - x) && h in 1..(frame.height - y))
                replace(Bitmap.createBitmap(frame, x, y, w, h))
            }
            options.optJSONObject("size")?.let {
                val w = it.getInt("width"); val h = it.getInt("height")
                require(w in 1..4096 && h in 1..4096 && w.toLong() * h <= 4_194_304)
                replace(Bitmap.createScaledBitmap(frame, w, h, true))
            }
            val bytes = ByteArrayOutputStream()
            check(frame.compress(Bitmap.CompressFormat.JPEG, 85, bytes))
            return inline("image/jpeg", bytes.toByteArray())
        } finally { frame.recycle() }
    }

    private fun audioClip(file: File, start: Double, duration: Double): String {
        require(duration >= 0.0125)
        val clip = File.createTempFile("astra-audio-", ".wav", cache)
        try {
            val command = "-y -protocol_whitelist file -format_whitelist mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,avi,mpegts,ogg " +
                "-ss $start -i \"${file.path}\" -t $duration -vn -ac 1 -ar 16000 -f wav \"${clip.path}\""
            check(FFmpegUtil.executeCommand(command) && clip.length() in 444L..4_000_000L)
            return inline("audio/wav", clip.readBytes())
        } finally { clip.delete() }
    }

    private fun inline(mime: String, bytes: ByteArray): String {
        val prefix = "data:$mime;base64,"
        val size = prefix.length + (bytes.size + 2) / 3 * 4
        require(size <= remaining)
        remaining -= size
        return prefix + Base64.getEncoder().encodeToString(bytes)
    }

    override fun close() = files.values.forEach { it.delete() }
}
