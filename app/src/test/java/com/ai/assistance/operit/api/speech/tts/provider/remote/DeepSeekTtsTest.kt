package com.ai.assistance.operit.api.speech.tts.provider.remote

import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.TtsHttpConfig
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DeepSeekTtsTest {
    @get:Rule val folder = TemporaryFolder()
    private val config = TtsHttpConfig("https://example.org", "demo", emptyMap(), voiceId = "stella")

    @Test fun bothVoicesUseTheDedicatedPcmContract() {
        val text = "一段\n\"试听\" 🎧"
        for (voice in listOf("stella", "tide")) {
            val request = DeepSeekTts.request(config.copy(voiceId = voice, modelName = "unused"), text)
            assertEquals("POST", request.method)
            assertEquals("https://api.deepseek.com/v1/tools/tts", request.url.toString())
            assertEquals("Bearer demo", request.header("Authorization"))
            val encoded = Buffer().also { checkNotNull(request.body).writeTo(it) }.readUtf8()
            val data = Json.parseToJsonElement(encoded).jsonObject
            assertEquals(setOf("voice_id", "text", "format", "filter_markdown"), data.keys)
            assertEquals(voice, data.getValue("voice_id").jsonPrimitive.content)
            assertEquals(text, data.getValue("text").jsonPrimitive.content)
            assertEquals("pcm", data.getValue("format").jsonPrimitive.content)
            assertEquals("true", data.getValue("filter_markdown").toString())
        }
    }

    @Test fun validatesVoiceAndBillableCharactersBeforeSending() {
        val full = "汉".repeat(4999) + "a🎧"
        DeepSeekTts.request(config, full)
        assertThrows(IllegalArgumentException::class.java) { DeepSeekTts.request(config, full + "a") }
        assertThrows(IllegalArgumentException::class.java) { DeepSeekTts.request(config.copy(voiceId = "alloy"), "a") }
        assertThrows(IllegalArgumentException::class.java) { DeepSeekTts.request(config.copy(apiKey = " "), "a") }
        assertThrows(IllegalArgumentException::class.java) { DeepSeekTts.request(config, " ") }
    }

    @Test fun unknownLengthPcmProducesASeekableMonoWave() {
        val pcm = ByteArray(40_000) { it.toByte() }
        val file = folder.newFile()
        RandomAccessFile(file, "rw").use { DeepSeekTts.writeWave(pcm.inputStream(), -1L, it) }
        val wave = file.readBytes()
        val data = ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wave, 0, 4, Charsets.US_ASCII))
        assertEquals(wave.size - 8, data.getInt(4))
        assertEquals("WAVEfmt ", String(wave, 8, 8, Charsets.US_ASCII))
        assertEquals(1, data.getShort(22).toInt())
        assertEquals(24_000, data.getInt(24))
        assertEquals(16, data.getShort(34).toInt())
        assertEquals(pcm.size, data.getInt(40))
        assertArrayEquals(pcm, wave.copyOfRange(44, wave.size))
    }

    @Test fun rejectsEmptyPartialAndTruncatedAudio() {
        for ((size, declared) in listOf(0 to -1L, 3 to -1L, 2 to 4L, 4 to 86_400_001L)) {
            RandomAccessFile(folder.newFile(), "rw").use { out ->
                assertThrows(IllegalArgumentException::class.java) {
                    DeepSeekTts.writeWave(ByteArray(size).inputStream(), declared, out)
                }
            }
        }
    }
}
