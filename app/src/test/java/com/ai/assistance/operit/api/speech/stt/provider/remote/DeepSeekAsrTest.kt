package com.ai.assistance.operit.api.speech.stt.provider.remote

import java.io.RandomAccessFile
import okhttp3.MultipartBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DeepSeekAsrTest {
    @get:Rule val folder = TemporaryFolder()
    private val asr = DeepSeekAsr("demo")

    @Test fun uploadsOnlyTheWavFileAndDoesNotSendLanguageOrModel() {
        val file = folder.newFile("clip.wav").apply { writeBytes(ByteArray(46)) }
        val request = asr.request(file, "zh-CN")
        assertEquals("POST", request.method)
        assertEquals("https://api.deepseek.com/v1/tools/asr", request.url.toString())
        assertEquals("Bearer demo", request.header("Authorization"))
        val part = (request.body as MultipartBody).parts.single()
        assertEquals("audio/wav", part.body.contentType().toString())
        assertTrue(part.headers?.get("Content-Disposition").orEmpty().contains("name=\"file\""))
        assertArrayEquals(file.readBytes(), Buffer().also { part.body.writeTo(it) }.readByteArray())
        assertTrue(asr.languages.isEmpty())
        assertFalse(asr.followRedirects)
    }

    @Test fun onlyAcceptsStringTranscriptsIncludingSilence() {
        assertEquals("你好", asr.parse("""{"request_id":"a","text":"你好","duration_ms":3200}"""))
        assertEquals("", asr.parse("""{"text":""}"""))
        for (body in listOf("{}", """{"text":null}""", """{"text":42}""", "error")) {
            assertTrue(runCatching { asr.parse(body) }.isFailure)
        }
    }

    @Test fun rejectsOneSampleOverTwoMinutesBeforeUpload() {
        val file = folder.newFile()
        RandomAccessFile(file, "rw").use { audio ->
            audio.setLength(44L + 120 * 16_000 * 2)
            asr.request(file, null)
            audio.setLength(file.length() + 2)
            assertThrows(IllegalArgumentException::class.java) { asr.request(file, null) }
            audio.setLength(8L * 1024 * 1024 + 2)
            assertThrows(IllegalArgumentException::class.java) { asr.request(file, null) }
        }
    }

    @Test fun sharedRecorderKeepsOpenAiFields() {
        val file = folder.newFile("clip.wav")
        val protocol = OpenAITranscription("https://example.org/v1/audio/transcriptions", "test", "whisper-1")
        val request = protocol.request(file, "zh-CN")
        val parts = (request.body as MultipartBody).parts
        assertEquals(4, parts.size)
        val fields = parts.drop(1).map { part -> Buffer().also { part.body.writeTo(it) }.readUtf8() }
        assertEquals(listOf("whisper-1", "zh", "json"), fields)
        assertEquals("example.org", request.url.host)
    }
}
