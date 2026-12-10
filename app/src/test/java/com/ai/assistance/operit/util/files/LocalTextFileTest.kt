package com.ai.assistance.operit.util.files

import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalTextFileTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun emptyFileIsTextWithZeroBytes() {
        assertEquals(LocalTextFile("", 0L), readLocalTextFile(temporary.newFile()) {})
    }

    @Test
    fun binarySampleIsRejectedBeforeDecoding() {
        val file = temporary.newFile().apply { writeBytes(ByteArray(64 * 1024)) }
        assertNull(readLocalTextFile(file) {})
    }

    @Test
    fun longReadPreservesUtf8AcrossSamplingAndChunkBoundaries() {
        val text = "a".repeat(511) + "𠮷" + "b".repeat(8 * 1024 - 514) +
            "🙂" + "中文\r\nASCII\n".repeat(6_000)
        val bytes = text.toByteArray(Charsets.UTF_8)
        val file = temporary.newFile().apply { writeBytes(bytes) }
        assertEquals(LocalTextFile(text, bytes.size.toLong()), readLocalTextFile(file) {})
    }

    @Test
    fun exactChunkKeepsItsLastCharacter() {
        val text = "a".repeat(8 * 1024 - 1) + "\n"
        val file = temporary.newFile().apply { writeText(text) }
        assertEquals(LocalTextFile(text, text.length.toLong()), readLocalTextFile(file) {})
    }

    @Test
    fun malformedUtf8AfterSampleUsesStandardReplacement() {
        val bytes = "prefix\n".repeat(90).toByteArray() + byteArrayOf(0xe2.toByte(), 0x82.toByte())
        val file = temporary.newFile().apply { writeBytes(bytes) }
        assertEquals(LocalTextFile(file.readText(), bytes.size.toLong()), readLocalTextFile(file) {})
    }

    @Test
    fun cancellationDuringDecodeCanBeRetried() {
        val text = "text\n".repeat(10_000)
        val file = temporary.newFile().apply { writeText(text) }
        var checks = 0
        assertThrows(CancellationException::class.java) {
            readLocalTextFile(file) { if (++checks == 4) throw CancellationException() }
        }
        assertEquals(LocalTextFile(text, text.length.toLong()), readLocalTextFile(file) {})
    }
    @Test
    fun smallFileBoundaryAndMalformedShortUtf8MatchStandardDecoder() {
        val file = temporary.newFile()
        for (length in listOf(1, 511, 512, 513, 514)) {
            val bytes = ByteArray(length) { 'x'.code.toByte() }
            if (length > 1) bytes[bytes.lastIndex] = 0xe2.toByte()
            file.writeBytes(bytes)
            assertEquals(LocalTextFile(String(bytes, Charsets.UTF_8), length.toLong()), readLocalTextFile(file) {})
        }
    }
}
