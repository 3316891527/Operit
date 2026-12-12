package com.ai.assistance.operit.ui.common.markdown

import androidx.collection.LruCache
import com.ai.assistance.operit.util.markdown.MarkdownNodeStable

internal class NestedInlineNodeCache(
    private val parse: (String) -> List<MarkdownNodeStable>,
) {
    private data class Entry(val nodes: List<MarkdownNodeStable>, val weight: Int)

    private val cache = object : LruCache<String, Entry>(MAX_ESTIMATED_BYTES) {
        override fun sizeOf(key: String, value: Entry): Int = value.weight
    }

    fun clear() = cache.evictAll()

    fun getOrParse(content: String): List<MarkdownNodeStable> {
        if (content.isEmpty()) return emptyList()
        cache.get(content)?.let { return it.nodes }

        val nodes = parse(content)
        // 内联解析返回平铺节点。估算缓存键和各节点文本一起持有的空间。
        val estimatedBytes = 64L + 2L * content.length + nodes.sumOf { 64L + 2L * it.content.length }
        if (estimatedBytes <= MAX_ESTIMATED_BYTES) {
            val weight = estimatedBytes.toInt().coerceAtLeast(MIN_ENTRY_WEIGHT)
            cache.put(content, Entry(nodes, weight))
        }
        return nodes
    }

    private companion object {
        const val MAX_ESTIMATED_BYTES = 1024 * 1024
        // 短文本仍沿用至多 256 个缓存项的上限。
        const val MIN_ENTRY_WEIGHT = MAX_ESTIMATED_BYTES / 256
    }
}
