package com.ai.assistance.operit.api.speech.stt.provider.remote

import android.content.Context
import com.ai.assistance.operit.R
import java.io.File
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody

/** DeepSeek 只接收完整音频，语言由服务端检测，不发送模型和语言参数。 */
internal class DeepSeekAsr(private val apiKey: String) : WavTranscription {
    companion object {
        const val ENDPOINT = "https://api.deepseek.com/v1/tools/asr"
        const val MAX_FILE_BYTES = 8L * 1024 * 1024
        // 共享录音器固定写入 44 字节头、16 kHz 单声道、每个采样 2 字节。
        const val MAX_WAV_BYTES = 44L + 120 * 16_000 * 2
    }

    override val requestError = R.string.sv_deepseek_asr_error
    override val languages = emptyList<String>()
    override val followRedirects = false

    override fun validate(context: Context) {
        if (apiKey.isBlank()) throw IOException(context.getString(R.string.sv_deepseek_key_required))
    }

    override fun validateSize(context: Context, fileBytes: Long) {
        if (fileBytes > MAX_FILE_BYTES || fileBytes > MAX_WAV_BYTES) {
            throw IOException(context.getString(R.string.sv_deepseek_asr_limit))
        }
    }

    override fun request(file: File, languageCode: String?): Request {
        val size = file.length()
        require(apiKey.isNotBlank() && size in 46L..MAX_WAV_BYTES && size % 2L == 0L)
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asRequestBody("audio/wav".toMediaType())).build()
        return Request.Builder().url(ENDPOINT).header("Authorization", "Bearer ${apiKey.trim()}")
            .post(body).build()
    }

    override fun parse(body: String): String {
        val text = Json.parseToJsonElement(body).jsonObject.getValue("text").jsonPrimitive
        require(text.isString)
        return text.content
    }
}
