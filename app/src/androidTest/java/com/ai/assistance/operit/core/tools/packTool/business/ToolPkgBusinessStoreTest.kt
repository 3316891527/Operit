package com.ai.assistance.operit.core.tools.packTool.business

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 使用独立临时目录，不触碰设备上的插件数据。 */
class ToolPkgBusinessStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val path = "/operitapp/data/runtime/plugin_data/space/check/records.db"
    private fun store() = ToolPkgBusinessStore(ToolPkgBusinessPaths("check", temp.root, temp.root, temp.root, temp.root))
    private fun ToolPkgBusinessStore.open(kind: String) = request(JSONObject()
        .put("op", if (kind == "preferences") "open_preferences" else "open")
        .put("path", path).put("kind", kind)).getString("handle")
    private fun req(handle: String, op: String) = JSONObject().put("handle", handle).put("op", op)
    private fun mustFail(block: () -> Unit) { assertTrue(runCatching(block).isFailure) }

    @Test fun sqliteGuardRollbackAndTypedValues() {
        val a = store()
        val h = a.open("sqlite")
        val definition = JSONObject("""{"name":"records","primaryKey":"id","columns":[
            {"name":"id","affinity":"text","nullable":false},{"name":"value","affinity":"integer","nullable":false},
            {"name":"payload","affinity":"blob","nullable":true}]}""")
        val define = req(h, "define_table").put("table", definition)
        assertTrue(a.request(define).getBoolean("changed"))
        assertFalse(a.request(define).getBoolean("changed"))
        val insert = JSONObject("""{"sql":"INSERT INTO records VALUES(?,?,?)","params":[{"kind":"text","value":"state"},
            {"kind":"integer","value":"9007199254740993"},{"kind":"blob","value":[0,255]}],"expectedAffectedRows":1}""")
        val batch = req(h, "transaction").put("statements", JSONArray().put(insert))
            .put("whenAbsent", JSONObject("""{"collection":"records","key":"state"}"""))
        assertEquals(1, a.request(batch).getJSONArray("results").length())
        assertEquals(0, a.request(batch).getJSONArray("results").length())
        val update = JSONObject("""{"sql":"UPDATE records SET value=0","params":[],"expectedAffectedRows":2}""")
        mustFail { a.request(req(h, "execute").put("statement", update)) }
        a.request(req(h, "close"))
        val b = store()
        val query = req(b.open("sqlite"), "query").put("statement", JSONObject("""{"sql":"SELECT * FROM records","params":[]}"""))
        val row = b.request(query).getJSONArray("rows").getJSONObject(0).getJSONArray("values")
        assertEquals("9007199254740993", row.getJSONObject(1).getString("value"))
        assertEquals(255, row.getJSONObject(2).getJSONArray("value").getInt(1))
        mustFail { a.request(query) }
        mustFail { b.open("objects") }
    }

    @Test fun objectsObserveAcrossEnginesWithVersionConflicts() = runBlocking {
        val a = store()
        val b = store()
        val writer = a.open("objects")
        val reader = b.open("objects")
        val identity = req(reader, "get").put("collection", "tasks").put("key", "x")
        assertSame(JSONObject.NULL, b.observe(identity))
        identity.put("after", JSONObject().put("version", JSONObject.NULL))
        val pending = async(start = CoroutineStart.UNDISPATCHED) { b.observe(identity) }
        val mutation = JSONObject("""{"collection":"tasks","key":"x","checkVersion":true,"expectedVersion":null,"deleted":false,"value":null}""")
        val commit = req(writer, "commit").put("mutations", JSONArray().put(mutation))
        val version = a.request(commit).getString("version")
        val result = withTimeout(5000) { pending.await() } as JSONObject
        assertEquals(version, result.getString("version"))
        assertTrue(result.isNull("value"))
        mustFail { a.request(commit) }
        mutation.put("expectedVersion", version).put("deleted", true)
        a.request(commit)
        assertTrue(b.request(identity).isNull("entry"))
        val page = b.request(req(reader, "changes").put("limit", 1)).getJSONObject("page")
        assertTrue(page.getBoolean("hasMore"))
        val stopped = async(start = CoroutineStart.UNDISPATCHED) { runCatching { b.observe(identity) } }
        b.request(req(reader, "close"))
        assertTrue(withTimeout(5000) { stopped.await() }.isFailure)
    }

    @Test fun stalePreferencesCannotOverwriteAnotherHandle() {
        val a = store()
        val x = a.open("preferences")
        val y = a.open("preferences")
        fun edit(h: String): JSONObject {
            val token = a.request(req(h, "preferences_begin_edit")).getJSONObject("edit").getString("token")
            return req(h, "preferences_finish_edit").put("schemaVersion", 0).put("token", token)
                .put("edits", JSONArray("""[{"op":"increment_integer","key":"count","delta":1}]"""))
        }
        val stale = edit(x)
        a.request(edit(y))
        mustFail { a.request(stale) }
        a.request(edit(x))
        val schema = JSONObject("""{"version":1,"steps":[[{"op":"RenameKey","from":"count","to":"saved"}]]}""")
        a.request(req(x, "preferences_schema").put("schema", schema))
        val data = a.request(req(y, "preferences_data")).getJSONObject("snapshot")
        assertEquals(1, data.getInt("schemaVersion"))
        assertEquals(2, data.getJSONObject("values").getInt("saved"))
    }
}
