package com.ai.assistance.operit.api.chat.llmprovider

import java.io.IOException
import java.security.MessageDigest
import okhttp3.MediaType.Companion.toMediaType
import okio.Buffer
import okio.ForwardingSink
import okio.HashingSink
import okio.blackholeSink
import okio.buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingJsonRequestBodyTest {
    private val jsonType = "application/json".toMediaType()

    @Test
    fun writesAndroidEscapesAndNestedJsonWithExactLength() {
        val input = "\u0000\u001f\b\t\n\u000c\r\"/\\中文😀\u2028\u2029"
        val values = JSONArray().put(input).put(JSONObject.NULL).put(true).put(false)
            .put(0).put(-13.25).put(JSONObject()).put(JSONArray())
        val body = StreamingJsonRequestBody(JSONObject().put("a/\n", values), jsonType)
        val expected = "{\"a\\/\\n\":[\"\\u0000\\u001f\\b\\t\\n\\f\\r\\\"\\/\\\\中文😀\u2028\u2029\",null,true,false,0,-13.25,{},[]]}"
        val buffer = Buffer().also(body::writeTo)
        assertEquals(expected.toByteArray().size.toLong(), body.contentLength())
        assertEquals(expected, buffer.readUtf8())
        assertEquals(jsonType, body.contentType())
        assertFalse(body.isOneShot())
    }

    @Test
    fun writesSurrogatePairsAtChunkEdgesAndHandlesIsolatedSurrogatesLikeUtf8() {
        for (prefixLength in 2046..2049) {
            val value = "界".repeat(prefixLength) + "😀\ud800!\udc00"
            val body = StreamingJsonRequestBody(JSONObject().put("s", value), jsonType)
            val expected = "{\"s\":\"$value\"}".toByteArray(Charsets.UTF_8)
            val buffer = Buffer().also(body::writeTo)
            assertEquals(expected.size.toLong(), body.contentLength())
            assertArrayEquals(expected, buffer.readByteArray())
        }
    }

    @Test
    fun streamsAMultiMegabyteFieldAndReplaysAfterAnInterruptedWrite() {
        val piece = "a".repeat(2047) + "😀中"
        val repetitions = 3072
        val value = piece.repeat(repetitions)
        val root = JSONObject().put("input", JSONArray().put(JSONObject().put("text", value)))
        val body = StreamingJsonRequestBody(root, jsonType)
        val prefix = "{\"input\":[{\"text\":\"".toByteArray()
        val suffix = "\"}]}".toByteArray()
        val bytes = piece.toByteArray()
        val expectedDigest = MessageDigest.getInstance("SHA-256").apply {
            update(prefix)
            repeat(repetitions) { update(bytes) }
            update(suffix)
        }.digest()
        assertEquals(prefix.size + bytes.size.toLong() * repetitions + suffix.size, body.contentLength())

        val interrupted = object : ForwardingSink(blackholeSink()) {
            override fun write(source: Buffer, byteCount: Long) { throw IOException("中断写入") }
        }
        assertThrows(IOException::class.java) { body.writeTo(interrupted.buffer()) }
        repeat(2) {
            var total = 0L
            val receiver = object : ForwardingSink(blackholeSink()) {
                override fun write(source: Buffer, byteCount: Long) {
                    // 在真实的下游检查待写缓冲，避免把整个长字段积存在 Okio 后再分块取出。
                    assertTrue("待写缓冲为 ${source.size} 字节", source.size <= 16 * 1024L)
                    total += byteCount
                    super.write(source, byteCount)
                }
            }
            val hashing = HashingSink.sha256(receiver)
            hashing.buffer().use(body::writeTo)
            assertEquals(body.contentLength(), total)
            assertArrayEquals(expectedDigest, hashing.hash.toByteArray())
        }
    }
}