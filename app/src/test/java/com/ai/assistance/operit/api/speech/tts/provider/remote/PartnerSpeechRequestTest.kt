package com.ai.assistance.operit.api.speech.tts.provider.remote

import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory.VoiceServiceType
import com.ai.assistance.operit.api.speech.tts.prefetch.TtsHttpResponse
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.TtsHttpConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class PartnerSpeechRequestTest {
    private val config = TtsHttpConfig("eastus", "demo", emptyMap(), modelName = "en-US", voiceId = "A/B")
    private val text = "甲 & <乙> \"\n丙"
    private fun Request.content() = Buffer().also { checkNotNull(body).writeTo(it) }.readUtf8()

    @Test fun elevenUsesEscapedVoiceAndDedicatedHeader() {
        val r = PartnerSpeechRequest.build(VoiceServiceType.ELEVENLABS_TTS, config, text, 1f)
        assertEquals("POST", r.method)
        assertEquals("/v1/text-to-speech/A%2FB", r.url.encodedPath)
        assertEquals("mp3_44100_128", r.url.queryParameter("output_format"))
        assertEquals("demo", r.header("xi-api-key"))
        assertNull(r.header("Authorization"))
        assertEquals(text, Json.parseToJsonElement(r.content()).jsonObject.getValue("text").jsonPrimitive.content)
    }

    @Test fun deepgramUsesTheModelAsTheVoice() {
        val r = PartnerSpeechRequest.build(VoiceServiceType.DEEPGRAM_TTS, config.copy(voiceId = "", modelName = "aura-2-thalia-en"), text, 1f)
        assertEquals("Token demo", r.header("Authorization"))
        assertEquals("aura-2-thalia-en", r.url.queryParameter("model"))
        assertEquals("mp3", r.url.queryParameter("encoding"))
        assertEquals(setOf("text"), Json.parseToJsonElement(r.content()).jsonObject.keys)
    }

    @Test fun azureEscapesSsmlAndRejectsFullUrlsInsteadOfRegions() {
        val r = PartnerSpeechRequest.build(VoiceServiceType.AZURE_TTS, config, text, 1f)
        assertEquals("eastus.tts.speech.microsoft.com", r.url.host)
        assertEquals("demo", r.header("Ocp-Apim-Subscription-Key"))
        assertTrue(r.content().contains("&amp; &lt;乙&gt; &quot;"))
        assertTrue(runCatching { PartnerSpeechRequest.build(VoiceServiceType.AZURE_TTS, config.copy(urlTemplate = "https://example.org"), text, 1f) }.isFailure)
    }

    @Test fun inworldUsesBase64CredentialAsIsAndDecodesAudio() {
        val type = VoiceServiceType.INWORLD_TTS
        val r = PartnerSpeechRequest.build(type, config.copy(apiKey = "YWJj"), text, 2f)
        assertEquals("Basic YWJj", r.header("Authorization"))
        val options = Json.parseToJsonElement(r.content()).jsonObject.getValue("audioConfig").jsonObject
        assertEquals("1.5", options.getValue("speakingRate").jsonPrimitive.content)
        val response = TtsHttpResponse(200, null, """{"audioContent":"SUQz"}""".toByteArray())
        assertArrayEquals("ID3".toByteArray(), PartnerSpeechRequest.audio(type, response))
        assertTrue(runCatching { PartnerSpeechRequest.audio(type, response.copy(code = 502)) }.isFailure)
        assertTrue(runCatching { PartnerSpeechRequest.audio(type, response.copy(bytes = "{}".toByteArray())) }.isFailure)
    }
}
