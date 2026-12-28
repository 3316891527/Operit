package com.ai.assistance.operit.core.tools.packTool.business

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** 仅用于二代既有二进制互操作协议，不能用作新数据的存储格式。 */
internal object ToolPkgBinary {
    private val random = SecureRandom()
    private val keyPattern = Regex("[a-fA-F0-9]{32}")
    private const val DIGITS = "0123456789abcdef"
    private fun ByteArray.hex() = buildString(size * 2) {
        for (byte in this@hex) {
            append(DIGITS[(byte.toInt() ushr 4) and 15])
            append(DIGITS[byte.toInt() and 15])
        }
    }

    fun execute(operation: String, data: String, keyHex: String): String {
        if (operation == "randomHex") {
            val size = data.toInt()
            require(size in 1..64)
            return ByteArray(size).also(random::nextBytes).hex()
        }
        require(data.length % 4 == 0)
        val bytes = Base64.getDecoder().decode(data)
        if (operation == "md5") return MessageDigest.getInstance("MD5").digest(bytes).hex()
        val mode = when (operation) {
            "encryptAesEcb" -> Cipher.ENCRYPT_MODE
            "decryptAesEcb" -> Cipher.DECRYPT_MODE
            else -> throw IllegalArgumentException("Unknown binary operation")
        }
        require(keyPattern.matches(keyHex))
        if (mode == Cipher.DECRYPT_MODE) require(bytes.isNotEmpty() && bytes.size % 16 == 0)
        val key = ByteArray(16) { keyHex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(mode, SecretKeySpec(key, "AES"))
        return Base64.getEncoder().encodeToString(cipher.doFinal(bytes))
    }
}
