package com.ai.assistance.operit.core.tools.javascript

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPkgBinaryCryptoTest {
    private val key = "000102030405060708090a0b0c0d0e0f"

    @Test
    fun encryptsUpstreamBinaryVectorAndRoundTripsFullPaddingBlock() {
        val input = "ABEiM0RVZneImaq7zN3u/w=="
        val ciphertext = ToolPkgBinaryCrypto.execute("encryptAesEcb", input, key)
        val bytes = Base64.getDecoder().decode(ciphertext)
        assertEquals(32, bytes.size)
        assertEquals("acTg2Gp7BDDYzbeAcLTFWg==", Base64.getEncoder().encodeToString(bytes.copyOf(16)))
        assertEquals(input, ToolPkgBinaryCrypto.execute("decryptAesEcb", ciphertext, key.uppercase()))
        val empty = ToolPkgBinaryCrypto.execute("encryptAesEcb", "", key)
        assertEquals("", ToolPkgBinaryCrypto.execute("decryptAesEcb", empty, key))
    }

    @Test
    fun hashesDecodedBytesAndRejectsNoncanonicalBase64() {
        assertEquals("5d41402abc4b2a76b9719d911017c592", ToolPkgBinaryCrypto.execute("md5", "aGVsbG8=", ""))
        for (input in listOf("aGVsbG8", "aGVsbG9=", "Y!Q=", "!!!!")) {
            assertThrows(input, IllegalArgumentException::class.java) {
                ToolPkgBinaryCrypto.execute("md5", input, "")
            }
        }
    }

    @Test
    fun validatesKeyCiphertextAndRandomByteCount() {
        assertThrows(IllegalArgumentException::class.java) {
            ToolPkgBinaryCrypto.execute("encryptAesEcb", "", "z".repeat(32))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ToolPkgBinaryCrypto.execute("decryptAesEcb", "YQ==", key)
        }
        for (length in listOf(1, 64)) {
            val value = ToolPkgBinaryCrypto.execute("randomHex", length.toString(), "")
            assertTrue(Regex("[0-9a-f]{" + (length * 2) + "}").matches(value))
        }
        for (length in listOf("0", "65")) {
            assertThrows(IllegalArgumentException::class.java) { ToolPkgBinaryCrypto.execute("randomHex", length, "") }
        }
    }
}
