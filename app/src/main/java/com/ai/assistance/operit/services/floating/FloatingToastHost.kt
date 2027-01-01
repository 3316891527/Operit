package com.ai.assistance.operit.services.floating

import com.ai.assistance.operit.core.navigation.FloatingMode

/** 同一悬浮视图复用多个模式，只在能承载提示的窗口中保留一次登记。 */
internal class FloatingToastHost(private val register: () -> (() -> Unit)) {
    private var unregister: (() -> Unit)? = null

    fun update(mode: FloatingMode, visible: Boolean, width: Int, height: Int, ballSizePx: Int) {
        val expanded = when (mode) {
            FloatingMode.WINDOW, FloatingMode.FULLSCREEN, FloatingMode.SCREEN_OCR -> true
            FloatingMode.BALL, FloatingMode.VOICE_BALL, FloatingMode.RESULT_DISPLAY -> false
        }
        // 模式先于实际窗口尺寸改变。旧球形布局和首次测量前的零尺寸都不能接管队列。
        if (!expanded || !visible || width <= ballSizePx || height <= ballSizePx) {
            clear()
        } else if (unregister == null) {
            unregister = register()
        }
    }

    fun clear() {
        val remove = unregister ?: return
        unregister = null
        remove()
    }
}
