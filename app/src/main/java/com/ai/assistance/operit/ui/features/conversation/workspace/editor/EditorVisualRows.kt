package com.ai.assistance.operit.ui.features.conversation.workspace.editor

internal data class EditorWrapSettings(val columns: Int, val words: Boolean, val tabWidth: Int)
/** 每个软换行只存一个相对断点，单行不分配区间列表。 */
internal class EditorWrappedLine(val settings: EditorWrapSettings, val breaks: IntArray) {
    val count: Int get() = breaks.size + 1
}
private val noWrapBreaks = IntArray(0)
internal class EditorVisualNode(
    val source: EditorLineNode,
    val settings: EditorWrapSettings,
    val line: EditorWrappedLine,
    val left: EditorVisualNode?,
    val right: EditorVisualNode?,
) {
    val count: Int = line.count + (left?.count ?: 0) + (right?.count ?: 0)
}

/** 显示行通过累计长度定位，后续行偏移变化不会触发整份列表重建。 */
internal class EditorVisualRows(
    private val source: EditorLineIndex,
    settings: EditorWrapSettings,
) : AbstractList<EditorVisualRow>() {
    var computedLines: Int = 0
        private set
    // 关闭软换行时，逻辑行树已经包含行数和原文偏移。
    private val visualRoot = if (settings.columns == Int.MAX_VALUE) null else build(source.root, settings)
    override val size: Int get() = visualRoot?.count ?: source.size

    private fun build(source: EditorLineNode, settings: EditorWrapSettings): EditorVisualNode {
        source.visualCache?.let { if (it.settings == settings) return it }
        val left = source.left?.let { build(it, settings) }
        val right = source.right?.let { build(it, settings) }
        val existing = source.line.wrapCache
        val wrapped = if (existing != null && existing.settings == settings) existing else {
            computedLines++
            wrap(source.line, settings).also { source.line.wrapCache = it }
        }
        return EditorVisualNode(source, settings, wrapped, left, right).also { source.visualCache = it }
    }

    override fun get(index: Int): EditorVisualRow {
        require(index in indices)
        val root = visualRoot
        if (root == null) return source.withLinePosition(index) { line, start ->
            EditorVisualRow(start, start + line.text.length, index, first = true)
        }
        var node: EditorVisualNode = root
        var remaining = index
        var offset = 0
        var logicalLine = 0
        while (true) {
            val leftRows = node.left?.count ?: 0
            when {
                remaining < leftRows -> node = checkNotNull(node.left)
                remaining < leftRows + node.line.count -> {
                    val local = remaining - leftRows
                    val breaks = node.line.breaks
                    val from = if (local == 0) 0 else breaks[local - 1]
                    val to = if (local == breaks.size) node.source.line.text.length else breaks[local]
                    val start = offset + (node.source.left?.span ?: 0)
                    return EditorVisualRow(start + from, start + to,
                        logicalLine + (node.source.left?.count ?: 0), local == 0)
                }
                else -> {
                    remaining -= leftRows + node.line.count
                    offset += (node.source.left?.span ?: 0) + node.source.line.text.length + 1
                    logicalLine += (node.source.left?.count ?: 0) + 1
                    node = checkNotNull(node.right)
                }
            }
        }
    }

    private fun wrap(line: EditorTextLine, settings: EditorWrapSettings): EditorWrappedLine {
        val text = line.text
        // 行索引已按相同的字符和制表宽度计算单元格数，能放下的行无需再次遍历文本。
        if (line.cells(settings.tabWidth) <= settings.columns) {
            return EditorWrappedLine(settings, noWrapBreaks)
        }
        var breaks = IntArray(4)
        var count = 0
        var start = 0
        var offset = 0
        var cells = 0
        var lastBreak = -1
        while (offset < text.length) {
            val han = simpleHanAt(text, offset)
            val advance = when {
                han -> 2
                text[offset] == '\t' -> settings.tabWidth
                else -> editorCellWidth(text, offset)
            }
            if (offset > start && cells.toLong() + advance > settings.columns.toLong()) {
                val boundary = if (settings.words && lastBreak > start) lastBreak else offset
                if (count == breaks.size) breaks = breaks.copyOf(count * 2)
                breaks[count++] = boundary
                start = boundary
                offset = boundary
                cells = 0
                lastBreak = -1
                continue
            }
            cells += advance
            val previous = offset
            offset = if (han) offset + 1 else editorNextSymbolOffset(text, offset)
            if (settings.words && !han && (text[previous].isWhitespace() || text[previous] in ",.;:()[]{}")) lastBreak = offset
        }
        return EditorWrappedLine(settings, if (count == 0) noWrapBreaks else breaks.copyOf(count))
    }
}
