package com.ai.assistance.operit.core.chat.a2ui

import java.security.MessageDigest

/** 文件名和状态长度是持久化契约，界面校验和文件读写共用同一实现。 */
internal object CardStateKey {
    const val MAX_STATE = 32_768

    fun fingerprint(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
