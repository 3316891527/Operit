package com.ai.assistance.operit.core.tools.packTool.business

import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteProgram
import org.json.JSONArray
import org.json.JSONObject

/** SQL 操作仅作用于当前容器的独立数据库；对象库只接受读取。 */
internal object ToolPkgBusinessSql {
    private fun identifier(name: String): String {
        require(name.matches(Regex("[a-zA-Z_][a-zA-Z0-9_]{0,95}"))) { "Invalid SQL identifier" }
        return "\"$name\""
    }

    private fun sql(statement: JSONObject, query: Boolean): String {
        val sql = statement.getString("sql").trim().removeSuffix(";").trim()
        require(sql.length in 1..65536 && ';' !in sql && '\u0000' !in sql) { "Expected one SQL statement" }
        val first = sql.takeWhile { it.isLetter() }.uppercase()
        require(if (query) first == "SELECT" else first in setOf("INSERT", "UPDATE", "DELETE", "REPLACE", "CREATE")) {
            "Unsupported storage SQL operation"
        }
        if (first == "CREATE") require(Regex("(?i)^CREATE\\s+(?:TABLE|(?:UNIQUE\\s+)?INDEX)\\s+").containsMatchIn(sql))
        return sql
    }

    private fun bind(program: SQLiteProgram, params: JSONArray) {
        require(params.length() <= 999)
        for (index in 0 until params.length()) {
            val value = params.getJSONObject(index)
            val key = index + 1
            when (value.getString("kind")) {
                "null" -> program.bindNull(key)
                "text" -> program.bindString(key, value.getString("value"))
                "integer" -> program.bindLong(key, value.getString("value").toLong())
                "real" -> program.bindDouble(key, value.getDouble("value").also { require(it.isFinite()) })
                "blob" -> {
                    val bytes = value.getJSONArray("value")
                    program.bindBlob(key, ByteArray(bytes.length()) { bytes.getInt(it).also { b -> require(b in 0..255) }.toByte() })
                }
                else -> error("Unsupported storage parameter")
            }
        }
    }

    private fun cell(cursor: Cursor, column: Int): JSONObject {
        val value = JSONObject()
        return when (cursor.getType(column)) {
            Cursor.FIELD_TYPE_NULL -> value.put("kind", "null")
            Cursor.FIELD_TYPE_INTEGER -> value.put("kind", "integer").put("value", cursor.getLong(column).toString())
            Cursor.FIELD_TYPE_FLOAT -> value.put("kind", "real").put("value", cursor.getDouble(column))
            Cursor.FIELD_TYPE_STRING -> value.put("kind", "text").put("value", cursor.getString(column))
            Cursor.FIELD_TYPE_BLOB -> value.put("kind", "blob").put("value", JSONArray(cursor.getBlob(column).map { it.toInt() and 255 }))
            else -> error("Unknown SQLite column type")
        }
    }

    fun query(db: SQLiteDatabase, statement: JSONObject): JSONArray {
        val result = JSONArray()
        val factory = SQLiteDatabase.CursorFactory { _, driver, table, query ->
            bind(query, statement.getJSONArray("params"))
            SQLiteCursor(driver, table, query)
        }
        db.rawQueryWithFactory(factory, sql(statement, true), emptyArray(), "").use { cursor ->
            val names = JSONArray(cursor.columnNames.toList())
            while (cursor.moveToNext()) {
                require(result.length() < 10000) { "Page the query result" }
                val values = JSONArray()
                for (column in 0 until cursor.columnCount) values.put(cell(cursor, column))
                result.put(JSONObject().put("columns", names).put("values", values))
            }
        }
        return result
    }

    fun execute(db: SQLiteDatabase, statement: JSONObject): JSONObject {
        val text = sql(statement, false)
        db.compileStatement(text).use {
            bind(it, statement.getJSONArray("params"))
            it.execute()
        }
        val count = if (text.startsWith("CREATE", true)) 0L else DatabaseUtils.longForQuery(db, "SELECT changes()", null)
        if (!statement.isNull("expectedAffectedRows")) require(statement.getLong("expectedAffectedRows") == count) { "Write count mismatch" }
        val id = DatabaseUtils.longForQuery(db, "SELECT last_insert_rowid()", null)
        return JSONObject().put("affected_rows", count).put("last_insert_id", id.toString())
    }

    /** 只用 defineTable 登记的主键判断，读取与批量写入共用同一事务。 */
    fun contains(db: SQLiteDatabase, guard: JSONObject): Boolean {
        val name = guard.getString("collection")
        val key = db.rawQuery("SELECT primary_key FROM kong_tables WHERE name=?", arrayOf(name)).use {
            require(it.moveToFirst()) { "Undeclared transaction guard table" }
            it.getString(0)
        }
        val select = "SELECT 1 FROM ${identifier(name)} WHERE ${identifier(key)}=?"
        return db.rawQuery(select, arrayOf(guard.getString("key"))).use { it.moveToFirst() }
    }
    fun define(db: SQLiteDatabase, definition: JSONObject): Boolean {
        val name = definition.getString("name")
        val primary = definition.getString("primaryKey")
        val columns = definition.getJSONArray("columns")
        require(columns.length() in 1..100)
        val declarations = linkedMapOf<String, String>()
        for (index in 0 until columns.length()) {
            val column = columns.getJSONObject(index)
            val key = column.getString("name")
            val affinity = column.getString("affinity").uppercase()
            require(affinity in setOf("INTEGER", "TEXT", "REAL", "BLOB") && key !in declarations)
            if (key == primary) require(affinity == "TEXT" && !column.getBoolean("nullable"))
            declarations[key] = affinity + (if (column.getBoolean("nullable")) "" else " NOT NULL") +
                (if (key == primary) " PRIMARY KEY" else "")
        }
        require(primary in declarations)
        val fields = declarations.entries.joinToString(", ") { identifier(it.key) + " " + it.value }
        val sql = "CREATE TABLE ${identifier(name)} ($fields)"
        db.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name)).use {
            if (it.moveToFirst()) {
                require(it.getString(0) == sql) { "Table definition mismatch" }
                return false
            }
        }
        db.execSQL(sql)
        db.execSQL("INSERT INTO kong_tables(name,primary_key) VALUES(?,?)", arrayOf(name, primary))
        return true
    }
}
