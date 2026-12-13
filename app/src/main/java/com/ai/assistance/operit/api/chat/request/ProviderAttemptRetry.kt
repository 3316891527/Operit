package com.ai.assistance.operit.api.chat.request

import android.content.Context
import com.ai.assistance.operit.api.chat.keypool.FirstTokenWatchdog
import com.ai.assistance.operit.api.chat.keypool.handleKeyAwareRetry
import com.ai.assistance.operit.api.chat.keypool.reportKeyAwareFailure

/** 厂商完成取消和不可重试错误判定后，统一报告本次失败，再由密钥池决定重试。 */
internal suspend fun reportFailedAttemptAndRetry(
    context: Context,
    exception: Exception,
    modelName: String,
    stream: Boolean,
    attemptNumber: Int,
    watchdog: FirstTokenWatchdog?,
    enableRetry: Boolean,
    onNonFatalError: suspend (String) -> Unit,
    onRetryAccepted: suspend () -> Unit,
    buildRetryMessage: (String, Int, Long) -> String,
    logTag: String,
) {
    watchdog?.cancel()
    reportRequestAttemptFailed(attemptNumber, exception)
    reportKeyAwareFailure(
        exception = exception,
        model = modelName,
        stream = stream,
        attemptNumber = attemptNumber,
    )
    handleKeyAwareRetry(
        context = context,
        exception = exception,
        enableRetry = enableRetry,
        onNonFatalError = onNonFatalError,
        onRetryAccepted = onRetryAccepted,
        buildRetryMessage = buildRetryMessage,
        logTag = logTag,
        attemptNumber = attemptNumber,
    )
}
