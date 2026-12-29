package com.ai.assistance.operit.core.tools.packTool.business

import android.content.Context
import com.ai.assistance.operit.api.speech.stt.SttServiceFactory
import com.ai.assistance.operit.api.speech.tts.TtsService
import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory
import com.ai.assistance.operit.api.speech.tts.provider.remote.DeepSeekTts
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/** 语音实例和取消标识限定在当前插件引擎内，不共享聊天朗读服务。 */
internal class ToolPkgBusinessSpeech(private val context: Context, private val scope: CoroutineScope) {
    private val profiles by lazy { SpeechServiceProfilesPreferences(context) }
    private val playback = ConcurrentHashMap<String, TtsService>()

    private suspend fun profile(args: JSONObject): SpeechServiceProfilesPreferences.TtsProfile {
        if (args.isNull("configId")) return profiles.getCurrentTtsProfile()
        return profiles.ttsProfilesFlow.first().single { it.id == args.getString("configId") }
    }

    suspend fun execute(op: String, args: JSONObject): Any = when (op) {
        "tts.current" -> JSONObject().put("configId", profiles.getCurrentTtsProfile().id)
        "tts.select" -> {
            val id = args.getString("id")
            require(profiles.ttsProfilesFlow.first().any { it.id == id }) { "Unknown speech profile" }
            profiles.selectTtsProfile(id)
            JSONObject().put("configId", id)
        }
        "tts.list" -> {
            val configs = JSONArray()
            for (item in profiles.ttsProfilesFlow.first()) {
                // 配置只用于选择。绝不把密钥、请求头、请求体模板或端点中的凭据交给插件。
                configs.put(JSONObject().put("id", item.id).put("name", item.name).put("providerType", item.serviceType.name)
                    .put("model", item.httpConfig.modelName).put("voice", item.httpConfig.voiceId).put("speed", item.speechRate.toDouble())
                    .put("createdAt", item.createdAt).put("updatedAt", item.updatedAt))
            }
            JSONObject().put("configs", configs)
        }
        "tts.cancel" -> {
            val service = playback.remove(args.getString("id"))
            if (service == null) false else try { service.stop() } finally { service.shutdown() }
        }
        "tts.speak" -> speak(args)
        "tts.synthesize" -> {
            val selected = profile(args)
            if (selected.serviceType != TtsServiceFactory.VoiceServiceType.DEEPSEEK_TTS) {
                throw UnsupportedOperationException("This profile does not provide synthesized bytes")
            }
            val file = DeepSeekTts.synthesize(context, selected.httpConfig, args.getString("text").also { require(it.isNotBlank()) })
            try {
                require(file.length() in 1L..2_000_000L) { "Audio exceeds bridge limit" }
                val audio = JSONArray()
                for (byte in file.readBytes()) audio.put(byte.toInt() and 255)
                JSONObject().put("segments", JSONArray().put(JSONObject().put("audio", audio).put("contentType", "audio/wav")))
            } finally { file.delete() }
        }
        "stt.transcribe" -> transcribe(args)
        else -> throw UnsupportedOperationException(op)
    }

    private suspend fun transcribe(args: JSONObject): JSONObject {
        val audio = args.getJSONArray("audio")
        require(audio.length() in 1..2_000_000) { "Audio exceeds bridge limit" }
        val samples = toolPkgPcm16(ByteArray(audio.length()) { audio.getInt(it).also { n -> require(n in 0..255) }.toByte() })
        val selected = if (args.isNull("configId")) profiles.getCurrentSttProfile()
            else profiles.sttProfilesFlow.first().single { it.id == args.getString("configId") }
        val service = SttServiceFactory.createSpeechService(context, selected.serviceType, selected.httpConfig)
        try {
            check(service.initialize()) { "Speech recognition unavailable" }
            if (args.isNull("language")) service.recognize(samples) else service.recognize(samples, args.getString("language"))
            val result = service.recognitionResultFlow.value
            check(result.isFinal && service.recognitionErrorFlow.value.code == 0) { "Speech recognition failed" }
            return JSONObject().put("text", result.text)
        } finally { service.shutdown() }
    }

    private suspend fun speak(args: JSONObject): JSONObject {
        val item = profile(args)
        val text = args.getString("text").also { require(it.isNotBlank()) }
        val id = if (args.isNull("playbackId")) UUID.randomUUID().toString() else args.getString("playbackId")
        val interrupt = args.optBoolean("interrupt", true)
        val speed = args.optDouble("speed", item.speechRate.toDouble()).toFloat()
        val pitch = args.optDouble("pitch", item.pitch.toDouble()).toFloat()
        require(speed.isFinite() && pitch.isFinite() && speed > 0 && pitch > 0 && id.isNotBlank())
        if (interrupt) for (key in playback.keys.toList()) execute("tts.cancel", JSONObject().put("id", key))
        val service = TtsServiceFactory.createVoiceService(context, item)
        if (playback.putIfAbsent(id, service) != null) { service.shutdown(); error("Duplicate playback id") }
        fun release() { if (playback.remove(id, service)) service.shutdown() }
        try {
            check(service.initialize() && service.speak(text, interrupt, speed, pitch)) { "TTS did not start" }
            suspend fun finish() {
                try { withTimeout(180000) { service.speakingStateFlow.first { !it } } }
                finally { release() }
            }
            if (args.optBoolean("waitForCompletion", false)) finish()
            else scope.launch(Dispatchers.IO) { finish() }.invokeOnCompletion { release() }
        } catch (failure: Throwable) { release(); throw failure }
        return JSONObject().put("providerType", item.serviceType.name).put("started", true).put("interrupt", interrupt)
            .put("speed", speed.toDouble()).put("pitch", pitch.toDouble())
    }
}
