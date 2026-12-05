package com.ai.assistance.operit.core.tools.javascript

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** 兼容上游插件使用的字节协议。 */
internal object ToolPkgBinaryCrypto {
    private const val HEX = "0123456789abcdef"
    private val random = SecureRandom()

    fun execute(operation: String, input: String, keyHex: String): String = when (operation) {
        "randomHex" -> randomHex(input)
        "md5" -> MessageDigest.getInstance("MD5").digest(decodeBase64(input)).toLowerHex()
        "encryptAesEcb" -> aesEcb(Cipher.ENCRYPT_MODE, input, keyHex)
        "decryptAesEcb" -> aesEcb(Cipher.DECRYPT_MODE, input, keyHex)
        else -> throw IllegalArgumentException("Unknown binary crypto operation: $operation")
    }

    private fun randomHex(input: String): String {
        val count = input.toInt()
        require(count in 1..64) { "Random byte count must be between 1 and 64" }
        return ByteArray(count).also(random::nextBytes).toLowerHex()
    }

    private fun aesEcb(mode: Int, base64: String, keyHex: String): String {
        require(keyHex.length == 32 && keyHex.all { it in HEX || it in 'A'..'F' }) {
            "AES-128 key must contain exactly 32 hexadecimal characters"
        }
        val key = ByteArray(16) { index -> keyHex.substring(index * 2, index * 2 + 2).toInt(16).toByte() }
        // AES 块大小为 16 字节，JCA 的 PKCS5Padding 在此使用 PKCS#7 的填充规则。
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        val data = decodeBase64(base64)
        if (mode == Cipher.DECRYPT_MODE) {
            require(data.isNotEmpty() && data.size % 16 == 0) { "Invalid padded AES ciphertext length" }
        }
        cipher.init(mode, SecretKeySpec(key, "AES"))
        return Base64.getEncoder().encodeToString(cipher.doFinal(data))
    }

    private fun decodeBase64(value: String): ByteArray {
        require(value.length % 4 == 0) { "Expected standard padded Base64" }
        val decoded = Base64.getDecoder().decode(value)
        val tailLength = decoded.size % 3
        if (tailLength != 0) {
            // 完整块只有一种编码，仅检查最后一组的填充位。
            val canonicalTail = Base64.getEncoder().encodeToString(decoded.copyOfRange(decoded.size - tailLength, decoded.size))
            require(value.endsWith(canonicalTail)) { "Invalid Base64 padding bits" }
        }
        return decoded
    }

    private fun ByteArray.toLowerHex(): String = buildString(size * 2) {
        for (byte in this@toLowerHex) {
            val value = byte.toInt() and 0xff
            append(HEX[value ushr 4])
            append(HEX[value and 15])
        }
    }
}
