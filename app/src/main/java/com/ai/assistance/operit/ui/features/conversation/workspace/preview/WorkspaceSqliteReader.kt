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
)

internal data class WorkspaceSqliteDefinition(val fields: List<WorkspaceSqliteField>, val sql: String?)

internal data class WorkspaceSqliteShape(val target: WorkspaceSqliteObject, val columns: List<String>, val orderBy: List<String>)

internal data class WorkspaceSqliteCell(val text: String? = null, val blobBytes: Long? = null, val hasMore: Boolean = false)

internal data class WorkspaceSqlitePage(val rows: List<List<WorkspaceSqliteCell>>, val hasNext: Boolean)

/** 查询范围限定在 main。仅查询内部构造的语句，所有来自库中的标识符都按 SQLite 规则引用。 */
internal class WorkspaceSqliteReader(private val database: SQLiteDatabase) {
    private val connection = Mutex()

    suspend fun close() = connection.withLock { database.close() }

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

    suspend fun shape(target: WorkspaceSqliteObject): WorkspaceSqliteShape = query { signal ->
        require(target.kind.hasData)
        val columns = database.rawQuery("SELECT * FROM ${target.source} LIMIT 0", null, signal).use { it.columnNames.toList() }
        val fields = if (target.kind == WorkspaceSqliteKind.TABLE) fields(target, signal) else emptyList()
        val orderBy = fields.filter { it.primaryKeyPosition > 0 }.sortedBy { it.primaryKeyPosition }.map { it.name }
        WorkspaceSqliteShape(target, columns, orderBy)
    }

    suspend fun definition(target: WorkspaceSqliteObject): WorkspaceSqliteDefinition = query { signal ->
        val fields = if (target.kind == WorkspaceSqliteKind.TABLE) fields(target, signal) else emptyList()
        val sql = database.rawQuery(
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
        WorkspaceSqliteDefinition(fields, sql)
    }

    suspend fun page(shape: WorkspaceSqliteShape, rowOffset: Long, columnStart: Int): WorkspaceSqlitePage = query { signal ->
        require(rowOffset >= 0 && columnStart in shape.columns.indices)
        val names = shape.columns.subList(columnStart, minOf(columnStart + WORKSPACE_GRID_COLUMNS, shape.columns.size))
        val projections = names.joinToString(", ") { projectedCell(it, 1, WORKSPACE_GRID_TEXT_LIMIT) }
        val sql = "SELECT $projections ${shape.scanSql} LIMIT ? OFFSET ?"
        database.rawQuery(sql, arrayOf((WORKSPACE_SQLITE_PAGE_SIZE + 1).toString(), rowOffset.toString()), signal).use { cursor ->
            val rows = buildList {
                while (size < WORKSPACE_SQLITE_PAGE_SIZE && cursor.moveToNext()) {
                    add(List(names.size) { index -> cursor.cell(index, WORKSPACE_GRID_TEXT_LIMIT) })
                }
            }
            WorkspaceSqlitePage(rows, rows.size == WORKSPACE_SQLITE_PAGE_SIZE && cursor.moveToNext())
        }
    }

    suspend fun cell(shape: WorkspaceSqliteShape, rowOffset: Long, column: Int, characterOffset: Long): WorkspaceSqliteCell = query { signal ->
        require(rowOffset >= 0 && characterOffset >= 0)
        val projection = projectedCell(shape.columns[column], characterOffset + 1, WORKSPACE_CELL_DETAIL_LIMIT)
        database.rawQuery("SELECT $projection ${shape.scanSql} LIMIT 1 OFFSET ?", arrayOf(rowOffset.toString()), signal).use { cursor ->
            check(cursor.moveToFirst())
            cursor.cell(0, WORKSPACE_CELL_DETAIL_LIMIT)
        }
    }

    private fun fields(target: WorkspaceSqliteObject, signal: CancellationSignal): List<WorkspaceSqliteField> {
        val name = target.name.replace("'", "''")
        return database.rawQuery("PRAGMA main.table_info('$name')", null, signal).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(WorkspaceSqliteField(cursor.getString(1), cursor.getString(2), cursor.getInt(3) != 0, cursor.getString(4), cursor.getInt(5)))
                }
            }
        }
    }

    private suspend fun <T> query(block: (CancellationSignal) -> T): T = coroutineScope {
        val signal = CancellationSignal()
        val cancelQuery = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                signal.cancel()
            }
        }
        try {
            withContext(Dispatchers.IO) { connection.withLock { block(signal) } }
        } finally {
            cancelQuery.cancel()
        }
    }
}

private fun identifier(value: String): String = "\"${value.replace("\"", "\"\"")}\""

private val WorkspaceSqliteObject.source: String get() = "main.${identifier(name)}"

private val WorkspaceSqliteShape.scanSql: String
    get() = "FROM ${target.source} AS entry" + if (orderBy.isEmpty()) "" else {
        " ORDER BY " + orderBy.joinToString(", ") { "entry.${identifier(it)}" }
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
