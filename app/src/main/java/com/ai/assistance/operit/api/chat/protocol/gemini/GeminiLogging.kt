package com.ai.assistance.operit.api.chat.protocol.gemini

import com.ai.assistance.operit.util.logging.AppLogger

internal const val GEMINI_TAG = "GeminiProvider"
private const val DEBUG = true

// 工具函数：分块打印大型文本日志
internal fun logLargeString(tag: String, message: String, prefix: String = "") {
    // 设置单次日志输出的最大长度（Android日志上限约为4000字符）
    val maxLogSize = 3000

    // 如果消息长度超过限制，分块打印
    if (message.length > maxLogSize) {
        // 计算需要分多少块打印
        val chunkCount = message.length / maxLogSize + 1

        for (i in 0 until chunkCount) {
            val start = i * maxLogSize
            val end = minOf((i + 1) * maxLogSize, message.length)
            val chunkMessage = message.substring(start, end)

            // 打印带有编号的日志
            AppLogger.d(tag, "$prefix Part ${i+1}/$chunkCount: $chunkMessage")
        }
    } else {
        // 消息长度在限制之内，直接打印
        AppLogger.d(tag, "$prefix$message")
    }
}

internal fun logFinalOutput(content: CharSequence, prefix: String = "Gemini final output: ") {
    val finalOutput = content.toString()
    if (finalOutput.isBlank()) {
        AppLogger.d(GEMINI_TAG, "${prefix.trimEnd()}[empty]")
        return
    }
    logLargeString(GEMINI_TAG, finalOutput, prefix)
}

// 日志辅助方法
internal fun logDebug(message: String) {
    if (DEBUG) {
        AppLogger.d(GEMINI_TAG, message)
    }
}

internal fun logError(message: String, throwable: Throwable? = null) {
    if (throwable != null) {
        AppLogger.e(GEMINI_TAG, message, throwable)
    } else {
        AppLogger.e(GEMINI_TAG, message)
    }
}
