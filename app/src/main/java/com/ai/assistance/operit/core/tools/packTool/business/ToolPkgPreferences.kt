package com.ai.assistance.operit.core.tools.packTool.business

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** 每次基于新读取的快照修改，成功应用全部规则后由调用方统一提交。 */
internal object ToolPkgPreferences {
    fun edit(values: JSONObject, edits: JSONArray) {
        for (i in 0 until edits.length()) {
            val edit = edits.getJSONObject(i)
            val key = edit.getString("key")
            require(key.isNotBlank())
            when (edit.getString("op")) {
                "set" -> values.put(key, edit.get("value"))
                "remove" -> values.remove(key)
                "increment_integer" -> {
                    val old = if (values.has(key)) values.get(key) else 0
                    val delta = edit.get("delta")
                    require((old is Int || old is Long) && (delta is Int || delta is Long))
                    val sum = Math.addExact((old as Number).toLong(), (delta as Number).toLong())
                    require(sum in -9007199254740991L..9007199254740991L)
                    values.put(key, sum)
                }
                "set_object_field" -> {
                    if (!values.has(key)) values.put(key, JSONObject())
                    values.getJSONObject(key).put(edit.getString("field"), edit.get("value"))
                }
                else -> error("Unsupported preference edit")
            }
        }
    }

    fun migrate(snapshot: JSONObject, schema: JSONObject) {
        val current = snapshot.getInt("schemaVersion")
        val version = schema.getInt("version")
        val steps = schema.getJSONArray("steps")
        require(version == steps.length() && version >= current) { "Preference version mismatch" }
        val values = snapshot.getJSONObject("values")
        for (index in current until version) {
            val step = steps.getJSONArray(index)
            for (j in 0 until step.length()) {
                val rule = step.getJSONObject(j)
                val key = rule.optString("key")
                when (rule.getString("op")) {
                    "DropKey" -> values.remove(key)
                    "RenameKey" -> rename(values, rule)
                    "SplitObject" -> if (values.has(key)) {
                        val source = values.getJSONObject(key)
                        val mapping = rule.getJSONObject("fields")
                        val seen = mutableSetOf<String>()
                        for (field in mapping.keys()) {
                            val target = mapping.getString(field)
                            require(target.isNotBlank() && seen.add(target) && !values.has(target))
                            if (source.has(field)) values.put(target, source.get(field))
                        }
                        values.remove(key)
                    }
                    "SplitRecords" -> {
                        val prefix = rule.getString("prefix")
                        val identity = rule.getString("identity")
                        require(prefix.isNotEmpty() && !key.startsWith(prefix))
                        if (!values.has(key)) continue
                        val rows = values.getJSONArray(key)
                        for (index in 0 until rows.length()) {
                            val row = rows.getJSONObject(index)
                            val id = row.get(identity)
                            require(id is String && id.isNotEmpty() && !values.has(prefix + id))
                            values.put(prefix + id, row)
                        }
                        values.remove(key)
                    }
                    "RenameField" -> if (values.has(key)) rename(values.getJSONObject(key), rule)
                    "SetObjectField" -> if (values.has(key)) values.getJSONObject(key).put(rule.getString("field"), rule.get("value"))
                    "DecodeJson" -> if (values.has(key)) values.put(key, JSONTokener(values.getString(key)).nextValue())
                    else -> throw UnsupportedOperationException("Unsupported DataStore migration")
                }
            }
        }
        snapshot.put("schemaVersion", version)
    }

    private fun rename(target: JSONObject, rule: JSONObject) {
        val from = rule.getString("from")
        val to = rule.getString("to")
        if (!target.has(from)) return
        require(!target.has(to)) { "Migration target already exists" }
        target.put(to, target.remove(from))
    }
}
