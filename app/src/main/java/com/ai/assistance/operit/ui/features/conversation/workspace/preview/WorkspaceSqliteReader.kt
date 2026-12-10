package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.CancellationSignal
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val WORKSPACE_SQLITE_PAGE_SIZE = 100
internal const val WORKSPACE_SQLITE_QUERY_COLUMNS = 16
private const val SQL_DEFINITION_LIMIT = 65_536

internal enum class WorkspaceSqliteKind(val sqlName: String) {
    TABLE("table"), VIEW("view"), INDEX("index"), TRIGGER("trigger");

    val hasData: Boolean get() = this == TABLE || this == VIEW
}

internal data class WorkspaceSqliteObject(val name: String, val kind: WorkspaceSqliteKind, val owner: String)

internal data class WorkspaceSqliteField(
    val name: String,
    val type: String,
    val notNull: Boolean,
    val defaultValue: String?,
    val primaryKeyPosition: Int,
    val uniqueKeys: List<List<String>> = emptyList(),
    val references: List<String> = emptyList(),
)

internal data class WorkspaceSqliteDefinition(val fields: List<WorkspaceSqliteField>, val sql: String?)
internal data class WorkspaceSqliteIndex(
    val origin: String,
    val unique: Boolean,
    val partial: Boolean,
    val columns: List<WorkspaceSqliteIndexColumn>,
)
internal data class WorkspaceSqliteIndexColumn(val name: String?, val kind: Int, val descending: Boolean, val collation: String?)
internal data class WorkspaceSqliteShape(val target: WorkspaceSqliteObject, val columns: List<String>, val orderBy: List<String>)
internal data class WorkspaceSqliteSort(val column: Int, val descending: Boolean)
internal data class WorkspaceSqliteCell(val text: String? = null, val blobBytes: Long? = null, val hasMore: Boolean = false)
internal data class WorkspaceSqlitePage(val rows: List<List<WorkspaceSqliteCell>>, val hasNext: Boolean, val version: Long)

/** 所有查询限定在 main，库内的名称均作为标识符或参数处理。 */
internal class WorkspaceSqliteReader(
    private val database: SQLiteDatabase,
    private val openStatistics: () -> SQLiteDatabase,
) {
    private val connection = Mutex()
    private val statisticsConnection = Mutex()
    private var statistics: SQLiteDatabase? = null
    @Volatile private var closed = false

    suspend fun close() {
        closed = true
        try {
            statisticsConnection.withLock { statistics?.close() }
        } finally {
            connection.withLock { database.close() }
        }
    }

    suspend fun objects(): List<WorkspaceSqliteObject> = query { signal ->
        database.rawQuery(
            "SELECT type, name, tbl_name FROM main.sqlite_master ORDER BY name COLLATE NOCASE, name",
            null, signal,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val type = WorkspaceSqliteKind.entries.first { it.sqlName == cursor.getString(0) }
                    add(WorkspaceSqliteObject(cursor.getString(1), type, cursor.getString(2)))
                }
            }
        }
    }

    suspend fun fieldCount(target: WorkspaceSqliteObject): Int = query { signal -> columns(target, signal).size }

    // 统计走独立只读连接，让大表 COUNT 与分页、结构读取各自响应取消。
    suspend fun rowCount(target: WorkspaceSqliteObject): Long = withSignal(statisticsConnection) { signal ->
        require(target.kind.hasData)
        val active = statistics ?: openStatistics().also { statistics = it }
        active.rawQuery("SELECT COUNT(*) FROM ${target.source}", null, signal).use { cursor ->
            check(cursor.moveToFirst())
            cursor.getLong(0)
        }
    }

    suspend fun shape(target: WorkspaceSqliteObject): WorkspaceSqliteShape = query { signal ->
        require(target.kind.hasData)
        val columns = columns(target, signal)
        val keys = fields(target, signal).filter { it.primaryKeyPosition > 0 }.sortedBy { it.primaryKeyPosition }.map { it.name }
        val definition = if (target.kind == WorkspaceSqliteKind.TABLE) schemaSql(target, signal) else null
        val rowId = if (definition != null && workspaceSqliteHasRowId(definition)) {
            listOf("rowid", "_rowid_", "oid").firstOrNull { alias -> columns.none { it.equals(alias, ignoreCase = true) } }
        } else null
        WorkspaceSqliteShape(target, columns, keys + listOfNotNull(rowId))
    }

    suspend fun definition(target: WorkspaceSqliteObject): WorkspaceSqliteDefinition = query { signal ->
        val fields = if (target.kind.hasData) fields(target, signal) else emptyList()
        val uniqueKeys = if (target.kind == WorkspaceSqliteKind.TABLE) {
            indexList(target.name, signal).filter { it.unique && !it.partial }.mapNotNull { index ->
                val keys = indexColumns(index.name, signal).map { it.name }
                if (keys.any { it == null }) null else keys.filterNotNull()
            }
        } else emptyList()
        val references = if (target.kind == WorkspaceSqliteKind.TABLE) foreignKeys(target, signal) else emptyMap()
        WorkspaceSqliteDefinition(
            fields.map { field -> field.copy(uniqueKeys = uniqueKeys.filter { field.name in it }, references = references[field.name].orEmpty()) },
            schemaSql(target, signal),
        )
    }

    suspend fun index(target: WorkspaceSqliteObject): WorkspaceSqliteIndex = query { signal ->
        require(target.kind == WorkspaceSqliteKind.INDEX)
        val properties = indexList(target.owner, signal).single { it.name == target.name }
        WorkspaceSqliteIndex(properties.origin, properties.unique, properties.partial, indexColumns(target.name, signal))
    }

    suspend fun page(
        shape: WorkspaceSqliteShape,
        rowOffset: Long,
        columnStart: Int,
        sort: WorkspaceSqliteSort? = null,
        expectedVersion: Long? = null,
    ): WorkspaceSqlitePage = query { signal ->
        require(rowOffset >= 0 && columnStart in shape.columns.indices)
        val version = dataVersion(signal)
        if (expectedVersion != null && version != expectedVersion) throw WorkspaceSqliteSourceChanged()
        val columns = shape.columns.subList(columnStart, minOf(columnStart + WORKSPACE_SQLITE_QUERY_COLUMNS, shape.columns.size))
        val projections = columns.joinToString(", ") { projectedCell(it, 1, WORKSPACE_GRID_TEXT_LIMIT) }
        val sql = "SELECT $projections ${shape.scanSql(sort)} LIMIT ? OFFSET ?"
        val page = database.rawQuery(sql, arrayOf((WORKSPACE_SQLITE_PAGE_SIZE + 1).toString(), rowOffset.toString()), signal).use { cursor ->
            val rows = buildList {
                while (size < WORKSPACE_SQLITE_PAGE_SIZE && cursor.moveToNext()) {
                    add(List(columns.size) { index -> cursor.cell(index, WORKSPACE_GRID_TEXT_LIMIT) })
                }
            }
            WorkspaceSqlitePage(rows, rows.size == WORKSPACE_SQLITE_PAGE_SIZE && cursor.moveToNext(), version)
        }
        if (version != dataVersion(signal)) throw WorkspaceSqliteSourceChanged()
        page
    }

    suspend fun cell(
        shape: WorkspaceSqliteShape, rowOffset: Long, column: Int, characterOffset: Long,
        sort: WorkspaceSqliteSort? = null, expectedVersion: Long? = null,
    ): WorkspaceSqliteCell = query { signal ->
        require(rowOffset >= 0 && characterOffset >= 0)
        val version = dataVersion(signal)
        if (expectedVersion != null && version != expectedVersion) throw WorkspaceSqliteSourceChanged()
        val projection = projectedCell(shape.columns[column], characterOffset + 1, WORKSPACE_CELL_DETAIL_LIMIT)
        val cell = database.rawQuery("SELECT $projection ${shape.scanSql(sort)} LIMIT 1 OFFSET ?", arrayOf(rowOffset.toString()), signal).use { cursor ->
            check(cursor.moveToFirst())
            cursor.cell(0, WORKSPACE_CELL_DETAIL_LIMIT)
        }
        if (version != dataVersion(signal)) throw WorkspaceSqliteSourceChanged()
        cell
    }

    private fun columns(target: WorkspaceSqliteObject, signal: CancellationSignal): List<String> =
        database.rawQuery("SELECT * FROM ${target.source} LIMIT 0", null, signal).use { it.columnNames.toList() }

    private fun schemaSql(target: WorkspaceSqliteObject, signal: CancellationSignal): String? = database.rawQuery(
        "SELECT substr(sql, 1, ${SQL_DEFINITION_LIMIT + 1}) FROM main.sqlite_master WHERE type = ? AND name = ?",
        arrayOf(target.kind.sqlName, target.name), signal,
    ).use { cursor ->
        check(cursor.moveToFirst())
        cursor.getString(0)?.let { text ->
            val codePoints = text.codePointCount(0, text.length)
            if (codePoints <= SQL_DEFINITION_LIMIT) text
            else text.substring(0, text.offsetByCodePoints(0, SQL_DEFINITION_LIMIT)) + "…"
        }
    }

    private fun fields(target: WorkspaceSqliteObject, signal: CancellationSignal): List<WorkspaceSqliteField> =
        database.rawQuery("PRAGMA main.table_info(${sqlLiteral(target.name)})", null, signal).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(WorkspaceSqliteField(cursor.getString(1), cursor.getString(2), cursor.getInt(3) != 0, cursor.getString(4), cursor.getInt(5)))
                }
            }
        }

    private fun foreignKeys(target: WorkspaceSqliteObject, signal: CancellationSignal): Map<String, List<String>> =
        database.rawQuery("PRAGMA main.foreign_key_list(${sqlLiteral(target.name)})", null, signal).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val table = cursor.getString(2)
                    val key = cursor.getString(4)?.let { "$table($it)" } ?: table
                    add(cursor.getString(3) to key)
                }
            }.groupBy({ it.first }, { it.second })
        }

    private data class IndexProperties(val name: String, val unique: Boolean, val origin: String, val partial: Boolean)

    private fun indexList(table: String, signal: CancellationSignal): List<IndexProperties> =
        database.rawQuery("PRAGMA main.index_list(${sqlLiteral(table)})", null, signal).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(IndexProperties(cursor.getString(1), cursor.getInt(2) != 0, cursor.getString(3), cursor.getInt(4) != 0))
                }
            }
        }

    private fun indexColumns(index: String, signal: CancellationSignal): List<WorkspaceSqliteIndexColumn> =
        database.rawQuery("PRAGMA main.index_xinfo(${sqlLiteral(index)})", null, signal).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    if (cursor.getInt(5) != 0) {
                        add(WorkspaceSqliteIndexColumn(cursor.getString(2), cursor.getInt(1), cursor.getInt(3) != 0, cursor.getString(4)))
                    }
                }
            }
        }

    private fun dataVersion(signal: CancellationSignal): Long = database.rawQuery("PRAGMA main.data_version", null, signal).use {
        check(it.moveToFirst())
        it.getLong(0)
    }

    private suspend fun <T> query(block: (CancellationSignal) -> T): T = withSignal(connection, block)

    private suspend fun <T> withSignal(lock: Mutex, block: (CancellationSignal) -> T): T = coroutineScope {
        val signal = CancellationSignal()
        val cancelQuery = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                signal.cancel()
            }
        }
        try {
            withContext(Dispatchers.IO) {
                lock.withLock {
                    check(!closed)
                    block(signal)
                }
            }
        } finally {
            cancelQuery.cancel()
        }
    }
}

private fun identifier(value: String): String = "\"${value.replace("\"", "\"\"")}\""
private fun sqlLiteral(value: String): String = "'${value.replace("'", "''")}'"
private val WorkspaceSqliteObject.source: String get() = "main.${identifier(name)}"

private fun WorkspaceSqliteShape.scanSql(sort: WorkspaceSqliteSort?): String {
    val selected = sort?.let { columns[it.column] }
    val order = buildList {
        if (sort != null && selected != null) add("entry.${identifier(selected)} ${if (sort.descending) "DESC" else "ASC"}")
        val tieBreakers = if (target.kind == WorkspaceSqliteKind.VIEW) columns else orderBy
        for (column in tieBreakers) {
            if (column != selected) add("entry.${identifier(column)}")
        }
    }
    return "FROM ${target.source} AS entry" + if (order.isEmpty()) "" else " ORDER BY ${order.joinToString(", ")}"
}

// 在 SQLite 内裁剪长文本，BLOB 仅读取字节数，单个大字段也不会占满 CursorWindow。
private fun projectedCell(name: String, start: Long, limit: Int): String {
    val column = "entry.${identifier(name)}"
    return "CASE typeof($column) WHEN 'null' THEN NULL WHEN 'blob' THEN 'b' || length($column) " +
        "ELSE 't' || substr(CAST($column AS TEXT), $start, ${limit + 1}) END"
}

private fun Cursor.cell(index: Int, limit: Int): WorkspaceSqliteCell {
    val encoded = getString(index) ?: return WorkspaceSqliteCell()
    if (encoded[0] == 'b') return WorkspaceSqliteCell(blobBytes = encoded.substring(1).toLong())
    val text = encoded.substring(1)
    val hasMore = text.codePointCount(0, text.length) > limit
    return WorkspaceSqliteCell(if (hasMore) text.substring(0, text.offsetByCodePoints(0, limit)) else text, hasMore = hasMore)
}
