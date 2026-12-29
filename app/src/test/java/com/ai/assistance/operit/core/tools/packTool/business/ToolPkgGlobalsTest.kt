package com.ai.assistance.operit.core.tools.packTool.business

import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ToolPkgGlobalsTest {
    @Test fun configIsolationAndMalformedWrite() {
        val root = Files.createTempDirectory("config").toFile()
        try {
            fun store(name: String) = ToolPkgConfigFiles(ToolPkgBusinessPaths(name, root, root, root, root))
            val a = store("one")
            val query = JSONObject().put("file", "a.json")
            a.request("config.write", query.put("value", "{\"x\":1}"))
            assertTrue(runCatching { a.request("config.write", query.put("value", "[1]")) }.isFailure)
            assertEquals(1, (a.request("config.read", query) as JSONObject).getJSONObject("value").getInt("x"))
            assertTrue((store("other").request("config.read", query) as JSONObject).isNull("value"))
            assertTrue(runCatching { a.request("config.read", query.put("file", "../x.json")) }.isFailure)
        } finally { root.deleteRecursively() }
    }

    @Test fun wavPreservesSlice() {
        val wav = encodeToolPkgWav(shortArrayOf(11, 0, 16384, -32768, 7), 1, 4)
        assertArrayEquals(floatArrayOf(0f, 0.5f, -1f), toolPkgPcm16(wav), 0f)
    }

    @Test fun binaryRoundTrip() {
        val key = ToolPkgBinary.execute("randomHex", "16", "")
        assertEquals(32, key.length)
        assertEquals("5d41402abc4b2a76b9719d911017c592", ToolPkgBinary.execute("md5", "aGVsbG8=", ""))
        for (input in listOf("", "AP/+AQ==")) {
            val output = ToolPkgBinary.execute("encryptAesEcb", input, key)
            assertEquals(input, ToolPkgBinary.execute("decryptAesEcb", output, key))
        }
        assertTrue(runCatching { ToolPkgBinary.execute("randomHex", "65", "") }.isFailure)
        assertTrue(runCatching { ToolPkgBinary.execute("encryptAesEcb", "", "bad") }.isFailure)
    }
}
