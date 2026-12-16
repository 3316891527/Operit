package com.ai.assistance.operit.core.tools.javascript

import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.StringReader
import java.nio.CharBuffer
import java.nio.channels.Channels
import java.util.Scanner
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class JsBridgeScannerTest {
    private val registry = ConcurrentHashMap<String, Any>()
    private val reserve = 8L * 1024 * 1024

    private fun handle(id: String, value: Any): JSONObject {
        registry[id] = value
        return JSONObject().put("__javaHandle", id).put("__javaClass", value.javaClass.name)
    }

    private fun create(vararg args: Any): String {
        val response = JSONObject(JsJavaBridgeDelegates.newInstance(
            "java.util.Scanner", JSONArray(args.toList()).toString(), registry
        ))
        assertTrue(response.toString(), response.getBoolean("success"))
        val data = response.getJSONObject("data")
        assertEquals("java.util.Scanner", data.getString("__javaClass"))
        return data.getString("__javaHandle")
    }

    private fun call(id: String, name: String, vararg args: Any): JSONObject = JSONObject(
        JsJavaBridgeDelegates.callInstance(id, name, JSONArray(args.toList()).toString(), registry)
    )

    @Test
    fun bridgePreservesDelimiterChainingNumericTokensAndClose() {
        val id = create("甲|42|乙")
        val alias = call(id, "useDelimiter", "\\|").getJSONObject("data").getString("__javaHandle")
        assertSame(registry[id], registry[alias])
        assertEquals("甲", call(alias, "next").getString("data"))
        assertTrue(call(id, "hasNextInt").getBoolean("data"))
        assertEquals(42, call(id, "nextInt").getInt("data"))
        assertEquals("乙", call(id, "next").getString("data"))
        assertFalse(call(id, "hasNext").getBoolean("data"))
        assertTrue(call(alias, "close").getBoolean("success"))
        assertThrows(IllegalStateException::class.java) { (registry[id] as Scanner).next() }
    }

    @Test
    fun ordinaryLargeTokenIsNotTruncated() {
        val input = "x".repeat(262144)
        val id = create(input)
        val response = call(id, "next")
        assertTrue(response.optString("message"), response.getBoolean("success"))
        assertEquals(input, response.getString("data"))
        assertTrue(call(id, "close").getBoolean("success"))
    }

    @Test
    fun streamDecodesNamedCharsetAndClosesExactlyOnce() {
        val input = object : ByteArrayInputStream("早安\r\n世界".toByteArray(Charsets.UTF_16LE)) {
            var closes = 0
            override fun close() { closes++ }
        }
        val id = create(handle("stream", input), "UTF-16LE")
        assertEquals("早安", call(id, "nextLine").getString("data"))
        assertEquals("世界", call(id, "nextLine").getString("data"))
        repeat(2) { assertTrue(call(id, "close").getBoolean("success")) }
        assertEquals(1, input.closes)
    }

    @Test
    fun filesPathsChannelsAndReadersKeepTheirInputSemantics() {
        val file = File.createTempFile("scanner-source", ".txt")
        try {
            file.writeText("雪夜", Charsets.UTF_16BE)
            val channel = Channels.newChannel(file.inputStream())
            for (input in listOf(file, file.toPath(), channel)) {
                val id = create(handle("source", input), handle("charset", Charsets.UTF_16BE))
                assertEquals("雪夜", call(id, "next").getString("data"))
                assertTrue(call(id, "close").getBoolean("success"))
            }
            assertFalse(channel.isOpen)
            val reader = StringReader("12 34")
            val id = create(handle("reader", reader))
            assertEquals(12, call(id, "nextInt").getInt("data"))
            assertTrue(call(id, "close").getBoolean("success"))
            assertThrows(java.io.IOException::class.java) { reader.read() }
        } finally {
            file.delete()
        }
    }

    @Test
    fun budgetFollowsBufferedWindowRatherThanTotalInputLength() {
        val input = StringReader("xyz ".repeat(20000))
        val source = JsBridgeScanner.WindowedSource(input) { reserve + 4096 * 8 }
        Scanner(source).use { scanner ->
            repeat(20000) { assertEquals("xyz", scanner.next()) }
            assertFalse(scanner.hasNext())
        }
    }

    @Test
    fun fullWindowCanCompactConsumedTokensAfterGrowth() {
        val first = "a".repeat(1500)
        for (target in listOf(1600, 2000, 2048, 2100, 3100, 4096)) {
            val input = StringReader(first + " " + "q ".repeat(5000))
            val source = JsBridgeScanner.WindowedSource(input) { reserve + target * 8 }
            Scanner(source).use { scanner ->
                assertEquals(first, scanner.next())
                repeat(5000) { assertEquals("q", scanner.next()) }
                assertFalse(scanner.hasNext())
            }
        }
    }

    @Test
    fun exactLimitAllowsEofProbeButNotOneExtraCharacter() {
        fun scanner(size: Int): Scanner {
            val source = StringReader("x".repeat(size))
            return Scanner(JsBridgeScanner.WindowedSource(source) { reserve + 2048 * 8 })
        }
        scanner(2048).use {
            assertEquals(2048, it.next().length)
            assertFalse(it.hasNext())
        }
        scanner(2049).use { value ->
            assertThrows(ScannerWindowExceeded::class.java) { value.next() }
        }
    }

    @Test
    fun reserveRejectsReadsButStillAllowsCleanup() {
        assertEquals(0, JsBridgeScanner.windowLimit(1253720))
        assertEquals(0, JsBridgeScanner.windowLimit(reserve))
        assertEquals(0, JsBridgeScanner.windowLimit(reserve + 1023 * 8))
        assertEquals(1024, JsBridgeScanner.windowLimit(reserve + 1024 * 8))
        assertEquals(2048, JsBridgeScanner.windowLimit(reserve + 1600 * 8))
        assertEquals(524288, JsBridgeScanner.windowLimit(16L * 1024 * 1024))
        assertEquals(4096, JsBridgeScanner.windowLimit(reserve + 4096 * 8))
        assertEquals(4 * 1024 * 1024, JsBridgeScanner.windowLimit(Long.MAX_VALUE))
        for (name in listOf("next", "nextLine", "hasNextInt", "findWithinHorizon", "skip")) {
            assertFalse(JsBridgeScanner.canInvoke(name, 1253720))
        }
        assertTrue(JsBridgeScanner.canInvoke("close", 0))
        assertTrue(JsBridgeScanner.canInvoke("delimiter", 0))
        assertTrue(JsBridgeScanner.canInvoke("next", reserve * 3))
    }

    @Test
    fun readerUsesProvidedArraySliceWithoutOverwritingNeighbors() {
        val input = StringReader("abcd")
        val buffer = CharBuffer.wrap("........".toCharArray())
        buffer.position(1)
        val slice = buffer.slice()
        slice.position(1)
        slice.limit(5)
        val source = JsBridgeScanner.WindowedSource(input) { reserve * 2 }
        assertEquals(4, source.read(slice))
        assertEquals(5, slice.position())
        assertEquals("..abcd..", String(buffer.array()))
    }

    @Test
    fun completeTokensAreVisibleBeforeAnOversizedRecord() {
        val input = StringReader("ok " + "x".repeat(2000))
        val source = JsBridgeScanner.WindowedSource(input) { reserve + 1024 * 8 }
        Scanner(source).use { scanner ->
            assertEquals("ok", scanner.next())
            assertThrows(ScannerWindowExceeded::class.java) { scanner.next() }
        }
    }

    @Test
    fun shrinkingBudgetStopsBeforeTheNextBufferGrowth() {
        var available = reserve * 4
        val source = JsBridgeScanner.WindowedSource(Readable { buffer ->
            available = 1253720
            buffer.put("word")
            4
        }) { available }
        assertThrows(ScannerWindowExceeded::class.java) { source.read(CharBuffer.allocate(4)) }
    }

    private class ContinuousInput : Readable, Closeable {
        var readChars = 0
        var maxCapacity = 0
        var closes = 0
        override fun read(cb: CharBuffer): Int {
            check(readChars <= 4 * 1024 * 1024) { "未在超大窗口前终止" }
            maxCapacity = maxOf(maxCapacity, cb.capacity())
            val n = cb.remaining()
            repeat(n) { cb.put('a') }
            readChars += n
            return n
        }
        override fun close() { closes++ }
    }

    @Test
    fun bridgeRejectsContinuousInputWithoutReturningPartialData() {
        val input = ContinuousInput()
        val id = create(handle("continuous", input))
        val failure = call(id, "next")
        assertFalse(failure.getBoolean("success"))
        assertTrue(failure.getString("message").contains("memory budget"))
        assertFalse(failure.has("data"))
        assertTrue(input.readChars in 1..(4 * 1024 * 1024 + 1))
        assertTrue(input.maxCapacity <= 8 * 1024 * 1024)
        assertEquals(1, input.closes)
        assertTrue(call(id, "close").getBoolean("success"))
        assertEquals(1, input.closes)
    }

    @Test
    fun lookaheadAndLineReadsAlsoFailRatherThanReturningEof() {
        for (method in listOf("hasNextLine", "nextLine", "next")) {
            val input = ContinuousInput()
            val scanner = Scanner(JsBridgeScanner.WindowedSource(input) { reserve + 2048 * 8 })
            registry[method] = scanner
            val result = call(method, method)
            assertFalse(result.getBoolean("success"))
            assertFalse(result.has("data"))
            assertEquals(2049, input.readChars)
            assertEquals(4096, input.maxCapacity)
            assertEquals(1, input.closes)
        }
    }
}
