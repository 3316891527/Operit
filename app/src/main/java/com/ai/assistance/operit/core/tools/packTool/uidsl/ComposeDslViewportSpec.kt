package com.ai.assistance.operit.core.tools.packTool.uidsl

/** 末端为开区间。静态前缀不占动态数据索引，防止滚动后表头参与行号计算。 */
internal data class ComposeDslViewportSpec(
    val count: Int,
    val first: Int,
    val prefix: Int,
    val loaded: Int,
    val extent: Float,
    val variable: Boolean,
    val action: String
) {
    val size: Int get() = prefix + count

    fun childIndex(index: Int): Int? {
        if (index !in 0 until size) return null
        if (index < prefix) return index
        val local = index - prefix - first
        return if (local in 0 until loaded) prefix + local else null
    }

    fun request(start: Int, endExclusive: Int): Map<String, Int>? {
        if (start < 0 || endExclusive <= start || count == 0 || start >= size) return null
        val from = (start - prefix).coerceAtLeast(0)
        val end = (endExclusive.coerceAtMost(size) - prefix).coerceAtLeast(0)
        if (end <= from) return null
        // Android 的可见项不包含预取缓存。两端各剩两行时补充，向前后各预取八行。
        val neededFirst = (from - 2).coerceAtLeast(0)
        val neededLast = end + minOf(2, count - end)
        if (neededFirst >= first && neededLast <= first + loaded) return null
        val left = (from - 8).coerceAtLeast(0)
        val right = end + minOf(8, count - end)
        return mapOf("firstIndex" to left, "lastIndex" to right)
    }

    companion object {
        fun parse(value: Any?, children: Int): ComposeDslViewportSpec? {
            val props = value as? Map<*, *> ?: return null
            fun index(key: String): Int? {
                val number = (props[key] as? Number)?.toDouble() ?: return null
                if (!number.isFinite() || number < 0 || number > Int.MAX_VALUE || number % 1.0 != 0.0) return null
                return number.toInt()
            }
            val count = index("itemCount") ?: return null
            val first = index("firstIndex") ?: return null
            val prefix = if (props.containsKey("staticItemCount")) index("staticItemCount") ?: return null else 0
            val extent = (props["itemExtent"] as? Number)?.toFloat() ?: return null
            val action = ToolPkgComposeDslParser.extractActionId(props["onRangeChanged"]) ?: return null
            if (!extent.isFinite() || extent <= 0 || prefix > children || count > Int.MAX_VALUE - prefix ||
                first > count || children - prefix > count - first) return null
            return ComposeDslViewportSpec(count, first, prefix, children - prefix, extent, props["variableExtent"] == true, action)
        }
    }
}

/** 数据来自 JSON。排除列表优先于允许列表；数值比较不依赖 JSON 解码后的整数宽度。 */
internal fun acceptsComposeDrop(props: Map<String, Any?>, type: String, data: Any?): Boolean {
    if (props["enabled"] == false) return false
    fun matches(left: Any?, right: Any?): Boolean = when {
        left is Number && right is Number -> left.toDouble() == right.toDouble()
        left is List<*> && right is List<*> -> left.size == right.size && left.indices.all { matches(left[it], right[it]) }
        left is Map<*, *> && right is Map<*, *> -> left.keys == right.keys && left.all { matches(it.value, right[it.key]) }
        else -> left == right
    }
    val types = props["acceptedTypes"] as? List<*>
    if (types != null && type !in types) return false
    val excluded = props["excludedData"] as? List<*>
    if (excluded != null && excluded.any { matches(it, data) }) return false
    val included = props["acceptedData"] as? List<*>
    return included == null || included.any { matches(it, data) }
}
