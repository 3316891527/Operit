package com.ai.assistance.operit.services

/** 仅窗口服务持有本次绑定；旧服务的迟到销毁不能清除新窗口。 */
internal object DebugWindowVisibility {
    private data class Binding(val owner: Any, val apply: suspend (Boolean) -> Unit)
    @Volatile private var binding: Binding? = null
    @Synchronized fun bind(owner: Any, apply: suspend (Boolean) -> Unit) {
        binding = Binding(owner, apply)
    }
    @Synchronized fun unbind(owner: Any) {
        if (binding?.owner === owner) binding = null
    }
    suspend fun setVisible(visible: Boolean) {
        binding?.apply?.invoke(visible)
    }
}
