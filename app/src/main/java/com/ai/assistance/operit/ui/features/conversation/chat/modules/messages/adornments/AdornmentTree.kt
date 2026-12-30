package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments

import com.ai.assistance.operit.data.theme.script.AdornmentGraphic
import com.ai.assistance.operit.data.theme.script.AdornmentGroup
import com.ai.assistance.operit.data.theme.script.AdornmentItem
import com.ai.assistance.operit.data.theme.script.AdornmentPart
import com.ai.assistance.operit.data.theme.script.AdornmentSpace
import com.ai.assistance.operit.data.theme.script.AdornmentTemplate
import com.ai.assistance.operit.data.theme.script.AdornmentText

/** 先收拢未选中的分支，再计算间距。占位和依赖交叉轴的图形本身不能撑起空容器。 */
internal fun <T : Any> AdornmentTemplate.bindVisible(
    bind: (AdornmentText<List<AdornmentPart>>) -> T?,
): AdornmentItem<T>? = when (this) {
    is AdornmentText -> bind(this)?.let { AdornmentText(id, style, it) }
    is AdornmentSpace -> this
    is AdornmentGraphic -> this
    is AdornmentGroup -> {
        val visible = children.mapNotNull { it.bindVisible(bind) }
        if (visible.none { it !is AdornmentSpace && !(it is AdornmentGraphic && it.matchesParent) }) null
        else AdornmentGroup(id, row, spacing, alignItems, padding, paint, visible)
    }
}

/** 主轴取排列方向，交叉轴取另一方向。每个子项只调用一次测量，位置仍按声明顺序确定。 */
internal data class GroupSize(val main: Int, val cross: Int)
internal data class GroupPlacement(val size: GroupSize, val mainOffsets: IntArray, val crossOffsets: IntArray)

internal fun AdornmentGroup<*>.measureGroup(
    limit: Int,
    gap: Int,
    pixels: (Float) -> Int,
    measure: (index: Int, mainLimit: Int, exactCross: Int?) -> GroupSize,
): GroupPlacement {
    val count = children.size
    val spacing = if (count < 2) 0 else minOf(gap, limit / (count - 1))
    // 聊天列表的纵轴一般无界；不能把 Infinity 减成 Compose 无法编码的巨大有限约束。
    val unbounded = limit == Int.MAX_VALUE
    var available = if (unbounded) limit else limit - spacing * (count - 1)
    val lengths = IntArray(count)
    val extents = IntArray(count)
    var cross = 0

    // 先为定长组件预留空间，防止较长文字挤掉行尾的图标或分隔线。
    for ((i, item) in children.withIndex()) {
        val wanted = when (item) {
            is AdornmentSpace -> pixels(item.size)
            is AdornmentGraphic -> pixels(requireNotNull(if (row) item.width else item.height)).coerceAtLeast(1)
            else -> continue
        }
        lengths[i] = minOf(wanted, available)
        if (!unbounded) available -= lengths[i]
    }
    for ((i, item) in children.withIndex()) {
        if (item is AdornmentGraphic && item.matchesParent) continue
        val fixed = item is AdornmentSpace || item is AdornmentGraphic
        val child = measure(i, if (fixed) lengths[i] else available, null)
        if (!unbounded) available += (if (fixed) lengths[i] else 0) - child.main
        lengths[i] = child.main
        extents[i] = child.cross
        cross = maxOf(cross, child.cross)
    }
    for ((i, item) in children.withIndex()) {
        if (item !is AdornmentGraphic || !item.matchesParent) continue
        val child = measure(i, lengths[i], cross)
        lengths[i] = child.main
        extents[i] = child.cross
    }
    var main = 0
    for (i in children.indices) {
        if (i > 0) main += spacing
        val length = lengths[i]
        lengths[i] = main
        main += length
        val room = cross - extents[i]
        extents[i] = when (alignItems) {
            "start", "top" -> 0
            "end", "bottom" -> room
            else -> room / 2
        }
    }
    return GroupPlacement(GroupSize(main, cross), lengths, extents)
}
