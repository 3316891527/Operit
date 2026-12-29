package com.ai.assistance.operit.core.tools.packTool.floating

import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslRenderResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** 每个窗口只挂载一次。主线程动作和后台重绘可能乱序完成，判定与发布必须是同一次操作。 */
internal class ToolPkgFloatingWindowFrames(
    private val owner: ToolPkgRuntimeOwner,
    private val isV2: Boolean,
    first: ToolPkgComposeDslRenderResult,
) {
    data class Display(val result: ToolPkgComposeDslRenderResult, val error: String? = null)

    private val current = MutableStateFlow(Display(first))
    val display = current.asStateFlow()
    @Volatile private var closed = false
    val active: Boolean get() = owner.active && !closed

    companion object {
        fun initialOptions(state: JSONObject): Map<String, Any?> =
            mapOf("state" to state, "memo" to emptyMap<String, Any?>())
    }

    fun updateOptions(state: JSONObject, patch: JSONObject): Map<String, Any?> {
        if (!isV2) return initialOptions(state)
        // 不能对渲染结果做差分：未指定的字段保留本地写入，显式重复值和 null 仍是有效指令。
        return if (patch.length() == 0) emptyMap() else mapOf("__operit_host_state" to patch)
    }

    fun actionOptions(result: ToolPkgComposeDslRenderResult): Map<String, Any?> =
        if (isV2) emptyMap() else initialOptions(JSONObject(result.state.mapValues { it.value ?: JSONObject.NULL }))

    @Synchronized
    fun publish(result: ToolPkgComposeDslRenderResult): Boolean {
        if (!active || !result.canReplace(current.value.result)) return false
        current.value = Display(result)
        return true
    }

    /** 错误没有脚本帧号，只能覆盖发起调用时的帧或该动作刚提交的中间帧。 */
    @Synchronized
    fun fail(expected: ToolPkgComposeDslRenderResult, message: String) {
        if (active && current.value.result === expected) current.value = Display(expected, message)
    }

    @Synchronized
    fun close(): Boolean {
        if (closed) return false
        closed = true
        return true
    }
}
