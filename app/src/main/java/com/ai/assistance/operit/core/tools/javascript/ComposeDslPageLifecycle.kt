package com.ai.assistance.operit.core.tools.javascript

import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiVersion
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 一个引擎只服务一个页面上下文；通知仅携带实例标识，不跨线程传递页面树或 JS 引用。 */
internal class ComposeDslPageLifecycle {
    private enum class Phase { INITIAL, ACTIVE, CLOSING, CLOSED }

    private val phase = AtomicReference(Phase.INITIAL)
    private val pending = lazy { Channel<String>(Channel.CONFLATED) }
    val frames: ReceiveChannel<String>
        get() = pending.value.also { if (closing) it.cancel() }
    val closing: Boolean get() = phase.get().let { it == Phase.CLOSING || it == Phase.CLOSED }

    // 调用方已校验执行许可。不能用页面传入的参数或版本号开启二代能力。
    fun mount(version: ToolPkgApiVersion?): Boolean {
        if (version == null || ToolPkgApiContract.find(version)?.isV2 != true) return false
        phase.compareAndSet(Phase.INITIAL, Phase.ACTIVE)
        return phase.get() == Phase.ACTIVE
    }

    fun requestFrame(contextId: String) {
        if (phase.get() != Phase.ACTIVE || contextId.isBlank()) return
        val target = pending.value
        if (!closing) target.trySend(contextId)
    }

    fun close() {
        phase.set(Phase.CLOSED)
        if (pending.isInitialized()) pending.value.cancel()
    }

    /** 仅在最后一个正常租约结束时执行。独立调度超时，不能让插件清理阻塞界面或引擎销毁。 */
    fun release(
        scope: CoroutineScope,
        dispose: () -> Unit,
        destroy: () -> Unit,
        timeoutMillis: Long = 500L
    ): Boolean {
        if (!phase.compareAndSet(Phase.ACTIVE, Phase.CLOSING)) return false
        if (pending.isInitialized()) pending.value.cancel()
        val cleanup = scope.launch { dispose() }
        scope.launch(Dispatchers.IO) {
            try {
                withTimeoutOrNull(timeoutMillis) { cleanup.join() }
            } finally {
                destroy()
            }
        }
        return true
    }
}
