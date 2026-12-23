package com.ai.assistance.operit.api.speech.tts.provider.remote

import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory.VoiceServiceType
import com.ai.assistance.operit.api.speech.tts.prefetch.TtsHttpResponse
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.TtsHttpConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.decodeBase64

/** 只允许合成请求发往对应的官方主机。音色、模型、正文分别按协议编码，不拼接模板。 */
internal object PartnerSpeechRequest {
    private val json = "application/json".toMediaType()
    private val region = Regex("[a-z][a-z0-9-]{1,62}")
    private val locale = Regex("[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})+")
    private fun xml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")

    fun build(type: VoiceServiceType, config: TtsHttpConfig, text: String, rate: Float): Request {
        val token = config.apiKey.trim()
        val model = config.modelName.trim()
        val voice = config.voiceId.trim()
        require(token.isNotEmpty() && model.isNotEmpty() && text.isNotBlank())
        require(type == VoiceServiceType.DEEPGRAM_TTS || voice.isNotEmpty())
        val builder = Request.Builder()
        when (type) {
            VoiceServiceType.ELEVENLABS_TTS -> {
                require(voice != "." && voice != "..")
                val url = "https://api.elevenlabs.io/v1/text-to-speech".toHttpUrl().newBuilder()
                    .addPathSegment(voice).addQueryParameter("output_format", "mp3_44100_128").build()
                val body = buildJsonObject { put("text", text); put("model_id", model) }
                builder.url(url).header("xi-api-key", token).post(body.toString().toRequestBody(json))
            }
            VoiceServiceType.DEEPGRAM_TTS -> {
                val url = "https://api.deepgram.com/v1/speak".toHttpUrl().newBuilder()
                    .addQueryParameter("model", model).addQueryParameter("encoding", "mp3").build()
                val body = buildJsonObject { put("text", text) }
                builder.url(url).header("Authorization", "Token $token").post(body.toString().toRequestBody(json))
            }
            VoiceServiceType.AZURE_TTS -> {
                val location = config.urlTemplate.trim().lowercase()
                require(region.matches(location) && locale.matches(model))
                val ssml = """<speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" xml:lang="$model"><voice name="${xml(voice)}">${xml(text)}</voice></speak>"""
                builder.url("https://$location.tts.speech.microsoft.com/cognitiveservices/v1")
                    .header("Ocp-Apim-Subscription-Key", token)
                    .header("X-Microsoft-OutputFormat", "audio-24khz-48kbitrate-mono-mp3")
                    .header("User-Agent", "Operit").post(ssml.toRequestBody("application/ssml+xml".toMediaType()))
            }
            VoiceServiceType.INWORLD_TTS -> {
                require(rate.isFinite() && text.length <= 2000)
                val body = buildJsonObject {
                    put("text", text); put("voiceId", voice); put("modelId", model)
                    putJsonObject("audioConfig") {
                        put("audioEncoding", "MP3")
                        put("speakingRate", rate.coerceIn(.5f, 1.5f))
                    }
                }
                builder.url("https://api.inworld.ai/tts/v1/voice").header("Authorization", "Basic $token")
                    .post(body.toString().toRequestBody(json))
            }
            else -> error("非专用合成服务：$type")
        }
        return builder.build()
    }

    fun audio(type: VoiceServiceType, response: TtsHttpResponse): ByteArray {
        require(response.isSuccessful)
        val bytes = if (type == VoiceServiceType.INWORLD_TTS) {
            val encoded = Json.parseToJsonElement(response.text()).jsonObject.getValue("audioContent").jsonPrimitive
            require(encoded.isString)
            val audio = encoded.content
            requireNotNull(audio.decodeBase64()).toByteArray()
        } else {
            require(response.contentType?.subtype != "json" && response.contentType?.type != "text")
            response.bytes
        }
        require(bytes.isNotEmpty())
        return bytes
    }
}
