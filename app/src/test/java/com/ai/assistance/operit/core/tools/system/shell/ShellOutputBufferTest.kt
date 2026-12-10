package com.ai.assistance.operit.core.tools.system.shell

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellOutputBufferTest {
    @Test
    fun exactLimitPreservesUnicodeAndTrailingWhitespace() {
        val expected = "测试 🚀\r\n \n"
        val bytes = expected.toByteArray()
        val output = ShellOutputBuffer(bytes.size)
        bytes.forEach { output.append(byteArrayOf(it), 1) }
        assertFalse(output.truncated)
        assertEquals(expected, output.takeText(trimEnd = false))
        assertEquals("", output.takeText())
    }

    @Test
    fun keepsOrderedTailAcrossGrowthAndWritesLargerThanTheLimit() {
        val output = ShellOutputBuffer(7)
        for (value in listOf("ab", "cd", "efg", "hi", "jklmnopqrst", "u")) {
            val bytes = value.toByteArray()
            output.append(bytes, bytes.size)
        }
        assertTrue(output.truncated)
        assertEquals("[Shell output truncated; showing last 7 bytes]\nopqrstu", output.takeText())
    }

    @Test
    fun retainsByteOrderAcrossAFullChunkAndAShortFinalChunk() {
        val limit = 8 * 1024 + 7
        val expected = "0123456789abcdefghijklmnopqrstuvwxyz\n".repeat(700)
        val output = ShellOutputBuffer(limit)
        output.drain(ByteArrayInputStream(expected.toByteArray())) {}
        assertTrue(output.truncated)
        assertEquals(expected.takeLast(limit), output.takeText(trimEnd = false).substringAfter('\n'))
    }

    @Test
    fun truncatedTailStartsAtAWholeUtf8Character() {
        val output = ShellOutputBuffer(5)
        val bytes = "前 🚀结\n".toByteArray()
        output.drain(ByteArrayInputStream(bytes)) {}
        assertEquals("[Shell output truncated; showing last 5 bytes]\n结\n", output.takeText(trimEnd = false))
    }

    @Test
    fun decodesUtf8AcrossChunksAndTrimsWhitespaceAcrossDecodedParts() {
        val content = "x".repeat(8 * 1024 - 1) + "🚀结束"
        val bytes = (content + " \r\n".repeat(8 * 1024)).toByteArray()
        val output = ShellOutputBuffer(bytes.size)
        output.drain(ByteArrayInputStream(bytes)) {}
        assertFalse(output.truncated)
        assertEquals(content, output.takeText())
    }

    @Test
    fun drainsToEofAfterDiscardingAnOversizedCompleteResult() {
        val output = ShellOutputBuffer(8 * 1024 + 7, keepTailOnOverflow = false)
        val input = RepeatedInput(32 * 1024)
        output.drain(input) {}
        assertTrue(input.eofReached)
        assertTrue(output.truncated)
        assertEquals("", output.takeText())
    }

    @Test(timeout = 8_000)
    fun drainsBothLargeStreamsToEofWithBoundedRetainedOutput() {
        val limit = DEFAULT_TOOL_SHELL_OUTPUT_LIMIT_BYTES
        val stdout = ShellOutputBuffer(limit)
        val stderr = ShellOutputBuffer(limit)
        for ((output, tail) in listOf(stdout to "stdout completed\n", stderr to "stderr completed\n")) {
            val filler = RepeatedInput(32 * 1024 * 1024)
            SequenceInputStream(filler, ByteArrayInputStream(tail.toByteArray())).use { input ->
                output.drain(input) {}
            }
            assertTrue(filler.eofReached)
            assertTrue(output.truncated)
            val text = output.takeText(trimEnd = false)
            assertEquals(limit, text.substringAfter('\n').length)
            assertTrue(text.endsWith(tail))
        }
    }

    @Test
    fun continuesCheckingCancellationAfterTheBufferIsFull() {
        val output = ShellOutputBuffer(16)
        val input = RepeatedInput(32 * 1024)
        assertThrows(CancellationException::class.java) {
            output.drain(input) {
                if (output.truncated) throw CancellationException()
            }
        }
        assertFalse(input.eofReached)
    }

    private class RepeatedInput(private var remaining: Int) : InputStream() {
        var eofReached = false
            private set

        override fun read(): Int {
            if (remaining == 0) {
                eofReached = true
                return -1
            }
            remaining--
            return 'x'.code
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (remaining == 0) {
                eofReached = true
                return -1
            }
            val count = minOf(length, remaining)
            buffer.fill('x'.code.toByte(), offset, offset + count)
            remaining -= count
            return count
        }
    }
}
