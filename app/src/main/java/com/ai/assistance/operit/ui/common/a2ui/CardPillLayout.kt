package com.ai.assistance.operit.ui.common.a2ui

/** 位置从阅读方向的起点计算，滚动和指示器共用同一份像素边界。 */
internal data class CardPillSlot(val start: Int, val width: Int) {
    val end: Int get() = start + width

    fun revealOffset(scroll: Int, viewport: Int): Int = when {
        start < scroll -> start
        end > scroll + viewport -> end - viewport
        else -> scroll
    }
}

/** 短标题等分；长短混排按实际所需宽度分配，装不下时整行横滑。 */
internal fun cardPillSlots(widths: List<Int>, viewport: Int, gap: Int): List<CardPillSlot> {
    if (widths.isEmpty() || viewport <= 0) return emptyList()
    val available = (viewport - gap * (widths.size - 1)).coerceAtLeast(0)
    val equal = widths.all { it <= available / widths.size }
    val natural = widths.map { if (equal) 0 else it.coerceAtMost(viewport) }
    val extra = (available - natural.sum()).coerceAtLeast(0)
    var start = 0
    return natural.mapIndexed { index, width ->
        val share = extra / widths.size + if (index < extra % widths.size) 1 else 0
        CardPillSlot(start, width + share).also { start = it.end + gap }
    }
}
