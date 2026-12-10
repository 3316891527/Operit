package com.ai.assistance.operit.core.diagnostics

import android.content.Context
import android.content.Intent
import com.ai.assistance.operit.ui.error.CrashReportActivity
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

class GlobalExceptionHandler internal constructor(
    private val report: (Throwable) -> Unit,
    private val terminate: () -> Unit,
) : Thread.UncaughtExceptionHandler {
    constructor(context: Context) : this(
        report = { error ->
            CrashRecoveryState.markPendingCrashReportLaunch(context)
            val occurredAt = System.currentTimeMillis()
            val stackTrace = ThrowableTextFormatter.format(error)
            val intent = Intent(context, CrashReportActivity::class.java).apply {
                putExtra(CrashReportActivity.EXTRA_STACK_TRACE, stackTrace)
                putExtra(CrashReportActivity.EXTRA_OCCURRED_AT, occurredAt)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            context.startActivity(intent)
        },
        terminate = { exitProcess(1) },
    )

    private val reporting = AtomicBoolean(false)

    override fun uncaughtException(thread: Thread, ex: Throwable) {
        // 多个线程可能同时耗尽同一进程的堆，只让首个线程构造报告和启动页面。
        if (!reporting.compareAndSet(false, true)) return
        try {
            report(ex)
        } finally {
            // 写入标记、格式化或启动页面都可能再次抛错，当前进程仍需退出。
            terminate()
        }
    }
}
