package com.ai.assistance.operit.ui.common.markdown

import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType

internal enum class PhotoSource { Markdown, WebCard, Studio }
internal data class MessagePhoto(val source: PhotoSource, val url: String, val title: String)
internal data class PhotoSequence(val pages: List<MessagePhoto>, val initial: Int)

/** 只跨过空行；非图片内容、隐藏行和未授权的媒体都是边界。 */
internal fun adjacentPhotos(
    nodes: List<MarkdownNodeStable>,
    visible: Set<Int>?,
    index: Int,
    selected: MessagePhoto,
    photosAt: (Int) -> List<MessagePhoto>,
): PhotoSequence {
    fun side(step: Int): List<MessagePhoto> = buildList {
        var cursor = index + step
        while (cursor in nodes.indices) {
            val node = nodes[cursor]
            val blank = node.type == MarkdownProcessorType.HTML_BREAK ||
                (node.type == MarkdownProcessorType.PLAIN_TEXT && node.content.isBlank() && node.children.isEmpty())
            if (!blank) {
                if (visible != null && cursor !in visible) break
                val found = photosAt(cursor)
                if (found.isEmpty()) break
                addAll(if (step < 0) found.asReversed() else found)
            }
            cursor += step
        }
    }
    val before = side(-1).asReversed()
    val same = photosAt(index)
    val ordinal = same.indexOfFirst { it === selected }
    val middle = if (ordinal >= 0) same else listOf(selected)
    return PhotoSequence(before + middle + side(1), before.size + ordinal.coerceAtLeast(0))
}
