package com.ai.assistance.operit.api.speech.tts.provider.remote

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.tts.TtsException
import com.ai.assistance.operit.api.speech.tts.prefetch.readTtsResponse
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.TtsHttpConfig
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal enum class DeepSeekVoice(val id: String, val label: Int, val gender: String) {
    STELLA("stella", R.string.sv_deepseek_stella, "female"),
    TIDE("tide", R.string.sv_deepseek_tide, "male");

    companion object {
        fun accepts(id: String) = values().any { it.id == id }
    }
}

/** HTTP 接口返回连续的单声道 PCM。写完文件再交给播放队列，不把响应当成 MP3 或 JSON。 */
internal object DeepSeekTts {
    private const val SAMPLE_RATE = 24_000
    private const val BYTE_RATE = SAMPLE_RATE * 2
    private const val MAX_BYTES = BYTE_RATE * 60 * 30
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .readTimeout(60, TimeUnit.SECONDS).callTimeout(31, TimeUnit.MINUTES).build()
    }

    fun request(config: TtsHttpConfig, text: String): Request {
        require(config.apiKey.isNotBlank() && DeepSeekVoice.accepts(config.voiceId) && text.isNotBlank())
        // 按码点计数，避免把补充平面字符的两个代理项分别计费。
        var units = 0
        var index = 0
        while (index < text.length) {
            val cp = Character.codePointAt(text, index)
            units += if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) 2 else 1
            require(units <= 10_000) { "DeepSeek TTS: > 10,000" }
            index += Character.charCount(cp)
        }
        val body = buildJsonObject {
            put("text", text)
            put("voice_id", config.voiceId)
            put("format", "pcm")
            put("filter_markdown", true)
        }.toString().toByteArray()
        require(body.size <= 64 * 1024) { "DeepSeek TTS: > 64 KiB" }
        return Request.Builder().url("https://api.deepseek.com/v1/tools/tts")
            .header("Authorization", "Bearer ${config.apiKey.trim()}")
            .post(body.toRequestBody("application/json".toMediaType())).build()
    }

    suspend fun synthesize(context: Context, config: TtsHttpConfig, text: String): File {
        val request = request(config, text)
        val file = File.createTempFile("deepseek-tts-", ".wav", context.cacheDir)
        try {
            RandomAccessFile(file, "rw").use { output ->
                client.readTtsResponse(request) { response ->
                    if (!response.isSuccessful) throw TtsException(
                        context.getString(R.string.partner_tts_http_error, response.code), httpStatusCode = response.code,
                    )
                    val body = requireNotNull(response.body)
                    val media = body.contentType()
                    require(media?.type == "audio" && media.subtype == "pcm")
                    writeWave(body.byteStream(), body.contentLength(), output)
                }
            }
            return file
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
    }

    /** 长度未知时只在正常读到流末尾后回填 WAV 头；拒绝空流、半个采样及长度不符的响应。 */
    internal fun writeWave(input: InputStream, expectedBytes: Long, output: RandomAccessFile) {
        require(expectedBytes in -1L..MAX_BYTES.toLong())
        output.seek(44)
        val buffer = ByteArray(16 * 1024)
        var size = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            size += count
            require(size <= MAX_BYTES)
            output.write(buffer, 0, count)
        }
        require(size > 0 && size % 2 == 0 && (expectedBytes == -1L || expectedBytes == size.toLong()))
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(size + 36)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(SAMPLE_RATE)
            putInt(BYTE_RATE)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(size)
        }
        output.seek(0)
        output.write(header.array())
    }
}
