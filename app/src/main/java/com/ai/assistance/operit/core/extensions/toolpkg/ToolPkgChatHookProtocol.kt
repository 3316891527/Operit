package com.ai.assistance.operit.core.extensions.toolpkg

import kotlinx.coroutines.channels.Channel
import org.json.JSONObject
import org.json.JSONTokener

internal fun lifecycleExtension(raw: Any?, truncate: Boolean): JSONObject? {
    val result = JSONObject(requireNotNull(raw).toString())
    require(result.length() == 1 && result.has("extension")) { "Expected exactly one extension field" }
    val value = result.get("extension")
    if (value === JSONObject.NULL) return null
    require(!truncate && value is JSONObject) { "Invalid lifecycle extension" }
    return value
}

/** 空字符串表示有意清空，不能与不参与转换的 null、undefined 混淆。 */
internal fun transformReplacement(raw: Any?): String? {
    val json = raw?.toString()?.trim().orEmpty()
    if (json.isEmpty() || json == "null") return null
    require(json.startsWith('"') && json.endsWith('"')) { "Expected text or null from message transform" }
    return JSONTokener(json).nextValue() as String
}

internal fun responseChoice(raw: Any?): Boolean {
    val json = raw?.toString()?.trim().orEmpty()
    if (json.isEmpty() || json == "false" || json == "null") return false
    // true 要求宿主接管气泡投影；不能将它误当作只读观察者。
    if (json == "true") throw UnsupportedOperationException("Response presentation is unavailable")
    val value = JSONObject(json)
    require(value.length() == 1 && value.opt("observe") == true)
    return true
}

/** 慢观察者只保留最新的完整快照，最终值与终止信号不依赖模型输出速度。 */
internal class ResponseMailbox {
    private class Snapshot(val text: String, val final: Boolean)
    private val frames = Channel<Snapshot>(Channel.CONFLATED)
    private var ended = false

    @Synchronized
    fun offer(text: String) {
        if (!ended) frames.trySend(Snapshot(text, false))
    }

    @Synchronized
    fun end(completed: String?) {
        if (ended) return
        ended = true
        if (completed != null) frames.trySend(Snapshot(completed, true))
        frames.close()
    }

    suspend fun run(invoke: suspend (String, String) -> Any?) {
        val raw = invoke("started", "")
        try {
            if (!responseChoice(raw)) return
            for (frame in frames) invoke(if (frame.final) "finished" else "snapshot", frame.text)
        } finally {
            end(null)
            if (raw?.toString()?.trim() !in listOf(null, "null", "false", "")) invoke("closed", "")
        }
    }
}
