package com.ai.assistance.operit.core.tools.packTool.business

import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** 逻辑句柄仅属于创建它的引擎和容器。单次请求完成即释放原生连接，不跨 JS 回调持有事务。 */
internal class ToolPkgBusinessStore(private val paths: ToolPkgBusinessPaths) {
    private companion object {
        // 提交后的信号只负责唤醒。每个观察者使用自己的句柄和版本重新读取，不跨容器传值。
        val changes = MutableStateFlow(0L)
    }
    private class Handle(val file: File, val kind: String) {
        var edit: Pair<String, String>? = null
    }
    private val handles = mutableMapOf<String, Handle>()

    @Synchronized
    fun request(input: JSONObject): JSONObject {
        val op = input.getString("op")
        val result = JSONObject().put("op", op)
        if (op == "open" || op == "open_preferences") {
            require(handles.size < 128) { "Too many open plugin databases" }
            val path = input.getString("path")
            val kind = if (op == "open_preferences") "preferences" else input.getString("kind")
            require(kind in setOf("preferences", "objects", "sqlite"))
            if (!input.isNull("merge")) throw UnsupportedOperationException("Storage.merge")
            val file = paths.database(path)
            require(!file.name.endsWith("-wal") && !file.name.endsWith("-journal") && !file.name.endsWith("-shm"))
            val handle = Handle(file, kind)
            transaction(handle) { db ->
                db.execSQL("CREATE TABLE IF NOT EXISTS kong_store(kind TEXT NOT NULL PRIMARY KEY)")
                db.rawQuery("SELECT kind FROM kong_store", null).use { cursor ->
                    if (cursor.moveToFirst()) require(cursor.getString(0) == kind) { "Database kind mismatch" }
                    else db.execSQL("INSERT INTO kong_store VALUES(?)", arrayOf(kind))
                }
                if (kind == "sqlite") {
                    db.execSQL("CREATE TABLE IF NOT EXISTS kong_tables(name TEXT PRIMARY KEY NOT NULL, primary_key TEXT NOT NULL)")
                } else {
                    db.execSQL("CREATE TABLE IF NOT EXISTS plugin_objects(collection TEXT NOT NULL, key TEXT NOT NULL, value TEXT NOT NULL, version TEXT NOT NULL, PRIMARY KEY(collection,key))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS plugin_changes(seq INTEGER PRIMARY KEY AUTOINCREMENT, collection TEXT NOT NULL, key TEXT NOT NULL)")
                }
            }
            val id = UUID.randomUUID().toString()
            handles[id] = handle
            return result.put("handle", id).put("path", path)
        }
        val id = input.getString("handle")
        val handle = requireNotNull(handles[id]) { "Storage handle closed or foreign" }
        if (op == "close") {
            handles.remove(id)
            changes.update { it + 1 }
            return result
        }
        transaction(handle) { db ->
            when {
                handle.kind == "preferences" -> preferences(db, handle, input, result)
                op == "query" -> result.put("rows", ToolPkgBusinessSql.query(db, input.getJSONObject("statement")))
                handle.kind == "objects" -> objects(db, input, result)
                op == "define_table" -> result.put("changed", ToolPkgBusinessSql.define(db, input.getJSONObject("table")))
                op == "execute" || op == "transaction" -> {
                    if (!input.isNull("whenAbsent") && ToolPkgBusinessSql.contains(db, input.getJSONObject("whenAbsent"))) {
                        result.put("results", JSONArray())
                        return@transaction
                    }
                    val statements = if (op == "execute") JSONArray().put(input.getJSONObject("statement")) else input.getJSONArray("statements")
                    val receipts = JSONArray()
                    for (index in 0 until statements.length()) receipts.put(ToolPkgBusinessSql.execute(db, statements.getJSONObject(index)))
                    result.put("results", receipts)
                }
                else -> throw IllegalArgumentException("Invalid operation for ${handle.kind}")
            }
        }
        if (op == "commit" || op == "preferences_finish_edit" || op == "preferences_schema") {
            changes.update { it + 1 }
        }
        return result
    }
    @Synchronized fun releaseObserver(input: JSONObject) {
        if (handles.remove(input.getString("handle")) != null) changes.update { it + 1 }
    }
    suspend fun observe(input: JSONObject): Any {
        val after = input.optJSONObject("after")
        val version = if (after == null || after.isNull("version")) null else after.getString("version")
        while (true) {
            val sequence = changes.value
            val value = observedEntry(input)
            if (after == null || value?.getString("version") != version) return value ?: JSONObject.NULL
            changes.first { it != sequence }
        }
    }
    @Synchronized private fun observedEntry(input: JSONObject): JSONObject? {
        val handle = requireNotNull(handles[input.getString("handle")]) { "Closed storage observer" }
        val collection = input.getString("collection")
        val key = input.getString("key")
        require(handle.kind == "objects" || (handle.kind == "preferences" && collection == "__preferences" && key == "snapshot"))
        var value: JSONObject? = null
        transaction(handle) { value = entry(it, collection, key) }
        return value
    }
    private fun transaction(handle: Handle, run: (SQLiteDatabase) -> Unit) {
        val parent = requireNotNull(handle.file.parentFile)
        require(parent.isDirectory || parent.mkdirs() || parent.isDirectory)
        SQLiteDatabase.openOrCreateDatabase(handle.file, null).use { db ->
            db.beginTransaction()
            try {
                run(db)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun entry(db: SQLiteDatabase, collection: String, key: String): JSONObject? {
        db.rawQuery("SELECT value,version FROM plugin_objects WHERE collection=? AND key=?", arrayOf(collection, key)).use {
            if (!it.moveToFirst()) return null
            return JSONObject().put("value", JSONTokener(it.getString(0)).nextValue()).put("version", it.getString(1))
        }
    }

    private fun checkVersion(db: SQLiteDatabase, guard: JSONObject) {
        val old = entry(db, guard.getString("collection"), guard.getString("key"))
        val expected = if (guard.isNull("expectedVersion")) null else guard.getString("expectedVersion")
        check(old?.getString("version") == expected) { "Storage version conflict" }
    }

    private fun put(db: SQLiteDatabase, collection: String, key: String, value: Any, version: String) {
        val encoded = JSONArray().put(value).toString().let { it.substring(1, it.lastIndex) }
        db.execSQL("INSERT OR REPLACE INTO plugin_objects VALUES(?,?,?,?)", arrayOf(collection, key, encoded, version))
    }

    private fun objects(db: SQLiteDatabase, input: JSONObject, result: JSONObject) {
        val op = input.getString("op")
        when (op) {
            "get" -> result.put("entry", entry(db, input.getString("collection"), input.getString("key")) ?: JSONObject.NULL)
            "get_many" -> {
                val keys = input.getJSONArray("keys")
                require(keys.length() <= 1000)
                val values = JSONArray()
                for (i in 0 until keys.length()) values.put(entry(db, input.getString("collection"), keys.getString(i)) ?: JSONObject.NULL)
                result.put("entries", values)
            }
            "list" -> {
                val collection = input.getString("collection")
                val limit = input.getInt("limit").also { require(it in 1..1000) }
                val args = mutableListOf(collection)
                val after = if (input.isNull("after")) "" else "AND key>?".also { args.add(input.getString("after")) }
                val values = JSONArray()
                db.rawQuery("SELECT key,value,version FROM plugin_objects WHERE collection=? $after ORDER BY key LIMIT $limit", args.toTypedArray()).use {
                    while (it.moveToNext()) values.put(JSONObject().put("key", it.getString(0))
                        .put("value", JSONTokener(it.getString(1)).nextValue()).put("version", it.getString(2)))
                }
                result.put("entries", values)
            }
            "changes" -> {
                val after = if (input.isNull("after")) 0L else input.getString("after").toLong()
                val limit = input.getInt("limit").also { require(it in 1..1000) }
                val changes = JSONArray()
                var cursor = after
                var more = false
                db.rawQuery("SELECT seq,collection,key FROM plugin_changes WHERE seq>? ORDER BY seq LIMIT ${limit + 1}", arrayOf(after.toString())).use {
                    while (it.moveToNext()) {
                        if (changes.length() == limit) { more = true; break }
                        cursor = it.getLong(0)
                        changes.put(JSONObject().put("collection", it.getString(1)).put("key", it.getString(2))
                            .put("entry", entry(db, it.getString(1), it.getString(2)) ?: JSONObject.NULL))
                    }
                }
                result.put("page", JSONObject().put("cursor", cursor.toString()).put("changes", changes).put("hasMore", more).put("reset", false))
            }
            "commit" -> {
                val version = UUID.randomUUID().toString()
                val guards = input.optJSONArray("guards") ?: JSONArray()
                for (i in 0 until guards.length()) checkVersion(db, guards.getJSONObject(i))
                val changes = input.getJSONArray("mutations")
                require(changes.length() in 1..1000)
                for (i in 0 until changes.length()) {
                    val change = changes.getJSONObject(i)
                    val collection = change.getString("collection")
                    val key = change.getString("key")
                    if (change.getBoolean("checkVersion")) checkVersion(db, change)
                    if (change.getBoolean("deleted")) db.execSQL("DELETE FROM plugin_objects WHERE collection=? AND key=?", arrayOf(collection, key))
                    else put(db, collection, key, change.get("value"), version)
                    db.execSQL("INSERT INTO plugin_changes(collection,key) VALUES(?,?)", arrayOf(collection, key))
                }
                result.put("version", version)
            }
            else -> throw IllegalArgumentException("Invalid object operation")
        }
    }

    private fun preferences(db: SQLiteDatabase, handle: Handle, input: JSONObject, result: JSONObject) {
        val row = entry(db, "__preferences", "snapshot")
        val snapshot = row?.getJSONObject("value") ?: JSONObject().put("schemaVersion", 0).put("values", JSONObject())
        val version = row?.getString("version").orEmpty()
        when (input.getString("op")) {
            "preferences_data" -> result.put("snapshot", snapshot)
            "preferences_begin_edit" -> {
                check(handle.edit == null) { "Preference edit in progress" }
                val token = UUID.randomUUID().toString()
                handle.edit = token to version
                result.put("edit", JSONObject().put("token", token).put("snapshot", snapshot))
            }
            "preferences_finish_edit", "preferences_cancel_edit" -> {
                val edit = requireNotNull(handle.edit)
                require(edit.first == input.getString("token"))
                handle.edit = null
                if (input.getString("op") == "preferences_cancel_edit") return
                check(edit.second == version && input.getInt("schemaVersion") == snapshot.getInt("schemaVersion")) { "Preference version conflict" }
                ToolPkgPreferences.edit(snapshot.getJSONObject("values"), input.getJSONArray("edits"))
                put(db, "__preferences", "snapshot", snapshot, UUID.randomUUID().toString())
                result.put("snapshot", snapshot)
            }
            "preferences_schema" -> {
                val old = snapshot.getInt("schemaVersion")
                ToolPkgPreferences.migrate(snapshot, input.getJSONObject("schema"))
                if (old != snapshot.getInt("schemaVersion")) put(db, "__preferences", "snapshot", snapshot, UUID.randomUUID().toString())
                result.put("snapshot", snapshot)
            }
            else -> throw IllegalArgumentException("Invalid preference operation")
        }
    }
}
