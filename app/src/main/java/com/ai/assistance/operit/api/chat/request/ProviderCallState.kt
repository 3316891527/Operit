package com.ai.assistance.operit.api.chat.request

import okhttp3.Call
import okhttp3.Response

/** 统一管理当前传输的中断信号；关闭响应与中止调用相互独立。 */
internal class ProviderCallState {
    @Volatile var activeCall: Call? = null
    @Volatile var activeResponse: Response? = null
    @Volatile var isManuallyCancelled = false
    @Volatile var outputStoppedByLimit = false

    fun cancel() {
        isManuallyCancelled = true
        val response = activeResponse
        val call = activeCall
        activeResponse = null
        activeCall = null
        runCatching { response?.close() }
        if (call != null && !call.isCanceled()) runCatching { call.cancel() }
    }
}
