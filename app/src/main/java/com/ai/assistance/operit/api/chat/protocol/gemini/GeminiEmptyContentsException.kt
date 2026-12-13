package com.ai.assistance.operit.api.chat.protocol.gemini

import java.io.IOException

/** 全空请求必然被端点拒绝，在本地报错并停止重试。 */
    internal class GeminiEmptyContentsException(message: String) : IOException(message)
