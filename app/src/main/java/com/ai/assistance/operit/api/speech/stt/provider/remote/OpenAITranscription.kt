package com.ai.assistance.operit.api.speech.stt.provider.remote

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.stt.SttService
import java.io.File
import java.io.IOException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject

class OpenAISttProvider(
    context: Context,
    endpointUrl: String,
    apiKey: String,
    model: String,
) : SttService by WavSttProvider(context, OpenAITranscription(endpointUrl, apiKey, model))

internal class OpenAITranscription(
    private val endpointUrl: String,
    private val apiKey: String,
    private val model: String,
) : WavTranscription {
    override val requestError = R.string.openai_stt_error_request_failed
    override val languages = listOf("zh", "en")
    override val followRedirects = true

    override fun validate(context: Context) {
        if (endpointUrl.isBlank()) {
            throw IOException(context.getString(R.string.openai_stt_error_url_not_set))
        }
        if (!endpointUrl.startsWith("http://") && !endpointUrl.startsWith("https://")) {
            throw IOException(context.getString(R.string.openai_stt_error_url_invalid_scheme))
        }
        if (!endpointUrl.contains("/audio/transcriptions")) {
            throw IOException(context.getString(R.string.openai_stt_error_url_invalid_path))
        }
        if (apiKey.isBlank()) {
            throw IOException(context.getString(R.string.openai_stt_error_api_key_not_set))
        }
        if (model.isBlank()) {
            throw IOException(context.getString(R.string.openai_stt_error_model_not_set))
        }

    }

    override fun validateSize(context: Context, fileBytes: Long) {
        if (fileBytes > 25L * 1024 * 1024) {
            throw IOException(context.getString(R.string.openai_stt_error_file_too_large, 25))
        }
    }

    private fun mapLanguage(languageCode: String?): String? {
        val code = languageCode?.trim()?.lowercase() ?: return null
        if (code.isBlank()) return null
        return when {
            code.startsWith("zh") -> "zh"
            code.startsWith("en") -> "en"
            else -> code
        }
    }


    override fun request(file: File, languageCode: String?): Request {
        val bodyBuilder = MultipartBody.Builder().setType(MultipartBody.FORM)
        bodyBuilder.addFormDataPart("file", file.name, file.asRequestBody("audio/wav".toMediaType()))
        bodyBuilder.addFormDataPart("model", model)
        val lang = mapLanguage(languageCode)
        if (!lang.isNullOrBlank()) {
            bodyBuilder.addFormDataPart("language", lang)
        }
        bodyBuilder.addFormDataPart("response_format", "json")

        return Request.Builder()
            .url(endpointUrl)
            .post(bodyBuilder.build())
            .addHeader("Authorization", "Bearer $apiKey")
            .build()

    }

    override fun parse(body: String): String {
        val trimmed = body.trim()
        if (trimmed.startsWith("{")) {
            val json = JSONObject(trimmed)
            return json.optString("text", "")
        }
        return trimmed
    }
}
