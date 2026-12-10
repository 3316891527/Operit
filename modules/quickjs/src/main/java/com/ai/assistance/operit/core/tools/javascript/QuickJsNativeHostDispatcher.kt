package com.ai.assistance.operit.core.tools.javascript

import java.io.Closeable
import java.util.concurrent.Executor
import org.json.JSONArray

class QuickJsNativeHostDispatcher internal constructor(
    runtimeExecutor: Executor,
    dispatchTimer: (Int) -> Unit,
    private val forwardCall: (String, String?) -> String?,
) : QuickJsNativeRuntime.HostBridge, Closeable {

    constructor(dispatchTimer: (Int) -> Unit, forwardCall: (String, String?) -> String?) :
        this(Executor { it.run() }, dispatchTimer, forwardCall)

    private val timers = QuickJsTimerScheduler(runtimeExecutor, dispatchTimer)

    override fun onCall(method: String, argsJson: String?): String? {
        return when {
            method.startsWith("console.") -> null
            method == "scheduleTimer" -> {
                schedule(argsJson)
                null
            }
            method == "cancelTimer" -> {
                cancel(argsJson)
                null
            }
            else -> forwardCall(method, argsJson)
        }
    }

    override fun close() = timers.close()

    private fun schedule(argsJson: String?) {
        val args = parseArgs(argsJson)
        val timerId = args.getOrNull(0)?.toIntOrNull() ?: return
        val delayMs = args.getOrNull(1)?.toLongOrNull() ?: 0L
        val repeat = args.getOrNull(2)?.let(::parseBoolean) ?: false
        timers.schedule(timerId, delayMs, repeat)
    }

    private fun cancel(argsJson: String?) {
        val timerId = parseArgs(argsJson).firstOrNull()?.toIntOrNull() ?: return
        timers.cancel(timerId)
    }

    private fun parseArgs(argsJson: String?): List<String> {
        if (argsJson.isNullOrBlank()) {
            return emptyList()
        }
        val array = JSONArray(argsJson)
        return buildList(array.length()) {
            for (index in 0 until array.length()) {
                add(array.optString(index))
            }
        }
    }

    private fun parseBoolean(value: String): Boolean {
        return value.toBooleanStrictOrNull() ?: (value.toIntOrNull() ?: 0) != 0
    }
}
