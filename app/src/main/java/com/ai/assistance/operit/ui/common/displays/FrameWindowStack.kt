package com.ai.assistance.operit.ui.common.displays

/** 主线程内按登记顺序选择最上层窗口。每次登记独立撤销，同一窗口重入时不能误删别的层。 */
internal class FrameWindowStack<W : Any>(private val root: W) {
    private val entries = linkedMapOf<Any, W>()
    val current: W get() = entries.values.lastOrNull() ?: root

    fun register(window: W): () -> Unit {
        val token = Any()
        entries[token] = window
        return { entries.remove(token) }
    }
}
