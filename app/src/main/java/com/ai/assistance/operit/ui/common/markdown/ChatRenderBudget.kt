package com.ai.assistance.operit.ui.common.markdown

/** 只限制可重建的缓存，不截断正在显示的内容。 */
internal object ChatRenderBudget {
    const val layoutBytes = 4 * 1024 * 1024

    // 文本按 UTF-16 估算，另计每行布局数据；短文本也最多保留 100 项。
    fun layoutWeight(characters: Int, lines: Int): Int =
        (512L + 2L * characters + 64L * lines)
            .coerceIn(layoutBytes / 100L, Int.MAX_VALUE.toLong()).toInt()

    fun formulaKiB(heapBytes: Long): Int =
        (heapBytes / 64 / 1024).coerceIn(512L, 8192L).toInt()

    fun bitmapKiB(bytes: Int): Int = ((bytes + 1023L) / 1024).coerceAtLeast(1).toInt()
}
