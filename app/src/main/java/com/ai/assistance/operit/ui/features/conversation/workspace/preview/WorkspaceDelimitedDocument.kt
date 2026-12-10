package com.ai.assistance.operit.ui.features.conversation.workspace.preview

internal const val WORKSPACE_GRID_COLUMNS = 16
internal const val WORKSPACE_GRID_TEXT_LIMIT = 256
private const val DELIMITED_PAGE_SIZE = 100
internal const val WORKSPACE_CELL_DETAIL_LIMIT = 16_384

internal class WorkspaceDelimitedSyntaxException(val record: Int) : IllegalArgumentException()

internal data class WorkspaceDelimitedField(val start: Int, val end: Int, val quoted: Boolean) {
    fun display(source: String, limit: Int): String {
        // 引号转义最多占用两个源字符，单元格预览只解码需要的前缀。
        val scanLength = if (quoted) limit * 2 + 2 else limit + 1
        val raw = source.substring(start, minOf(end, start + scanLength))
        val value = if (quoted) raw.replace("\"\"", "\"") else raw
        if (value.length <= limit) return value
        val length = if (value[limit - 1].isHighSurrogate()) limit - 1 else limit
        return value.substring(0, length) + "…"
    }
}

internal data class WorkspaceDelimitedPage(
    val headers: List<WorkspaceDelimitedField?>,
    val rows: List<List<WorkspaceDelimitedField?>>,
    val firstRow: Int,
    val hasNext: Boolean,
)

internal class WorkspaceDelimitedDocument private constructor(
    val source: String,
    private val separator: Char,
    private val pageStarts: List<Int>,
    val recordCount: Int,
    val columnCount: Int,
) {
    fun page(page: Int, columnStart: Int, header: Boolean, checkActive: () -> Unit): WorkspaceDelimitedPage {
        require(page >= 0 && columnStart in 0..columnCount)
        val firstRow = page * DELIMITED_PAGE_SIZE
        val firstRecord = firstRow + if (header) 1 else 0
        val count = (recordCount - firstRecord).coerceIn(0, DELIMITED_PAGE_SIZE)
        val columnEnd = minOf(columnStart + WORKSPACE_GRID_COLUMNS, columnCount)
        val width = columnEnd - columnStart
        val reader = WorkspaceDelimitedReader(source, separator, checkActive)
        fun read(offset: Int, record: Int): Pair<Int, List<WorkspaceDelimitedField?>> {
            val fields = MutableList<WorkspaceDelimitedField?>(width) { null }
            val end = reader.scanRecord(offset, record) { column, start, finish, quoted ->
                if (column in columnStart until columnEnd) fields[column - columnStart] = WorkspaceDelimitedField(start, finish, quoted)
            }
            return end to fields
        }
        val headers = if (header && recordCount > 0) read(pageStarts.first(), 1).second else List(width) { null }
        val rows = buildList {
            if (count == 0) return@buildList
            val checkpoint = firstRecord / DELIMITED_PAGE_SIZE
            val checkpointRecord = checkpoint * DELIMITED_PAGE_SIZE
            var offset = pageStarts[checkpoint]
            for (record in checkpointRecord until firstRecord) {
                offset = reader.scanRecord(offset, record + 1) { _, _, _, _ -> }
            }
            repeat(count) { index ->
                val (end, fields) = read(offset, firstRecord + index + 1)
                add(fields)
                offset = end
            }
        }
        return WorkspaceDelimitedPage(headers, rows, firstRow, firstRecord + count < recordCount)
    }

    companion object {
        fun parse(source: String, separator: Char, checkActive: () -> Unit): WorkspaceDelimitedDocument {
            val reader = WorkspaceDelimitedReader(source, separator, checkActive)
            val starts = mutableListOf<Int>()
            var offset = if (source.startsWith('\uFEFF')) 1 else 0
            var records = 0
            var columns = 0
            while (offset < source.length) {
                // 每页仅保留一个偏移。预览大文件时无需保存每条记录或每个字段。
                if (records % DELIMITED_PAGE_SIZE == 0) starts.add(offset)
                offset = reader.scanRecord(offset, records + 1) { column, _, _, _ ->
                    columns = maxOf(columns, column + 1)
                }
                records++
            }
            return WorkspaceDelimitedDocument(source, separator, starts, records, columns)
        }
    }
}

private class WorkspaceDelimitedReader(
    private val source: String,
    private val separator: Char,
    private val checkActive: () -> Unit,
) {
    private var checksRemaining = 0

    fun scanRecord(offset: Int, record: Int, field: (Int, Int, Int, Boolean) -> Unit): Int {
        var position = offset
        var column = 0
        while (true) {
            checkPeriodically()
            val quoted = position < source.length && source[position] == '"'
            if (quoted) position++
            val start = position
            if (quoted) {
                while (position < source.length) {
                    checkPeriodically()
                    if (source[position] == '"') {
                        if (position + 1 == source.length || source[position + 1] != '"') break
                        position++
                    }
                    position++
                }
                if (position == source.length) throw WorkspaceDelimitedSyntaxException(record)
                field(column, start, position, true)
                position++
            } else {
                while (position < source.length && !source[position].endsField()) {
                    checkPeriodically()
                    position++
                }
                field(column, start, position, false)
            }
            if (position == source.length) return position
            when (source[position]) {
                separator -> { position++; column++ }
                '\n' -> return position + 1
                '\r' -> return if (position + 1 < source.length && source[position + 1] == '\n') position + 2 else position + 1
                else -> throw WorkspaceDelimitedSyntaxException(record)
            }
        }
    }

    private fun Char.endsField(): Boolean = this == separator || this == '\r' || this == '\n'

    private fun checkPeriodically() {
        if (checksRemaining-- <= 0) {
            checkActive()
            checksRemaining = 4096
        }
    }
}
