package com.ai.assistance.operit.core.chat.a2ui.protocol

import kotlinx.serialization.json.*

/** Lowers read-only item templates to ordinary A2UI components with stable identities. */
internal object CardRepeat {
    fun payloads(graph: Map<String, JsonObject>) = graph.map { (id, c) ->
        androidx.a2ui.model.protocol.A2uiComponentPayload(id, c.getValue("component").jsonPrimitive.content,
            c.filterKeys { it !in setOf("id", "component") }.mapValues { A2uiProtocol.toValue(it.value) })
    }

    fun lowerLines(batch: A2uiProtocol.Batch): List<String> {
        val lowered = batch.componentsBySurface.mapValues { (id, graph) ->
            expand(graph, CardRowState.prepare(graph, initialData(batch.lines, id), CardLiveRules.isLive(id)))
        }
        return batch.lines.map { line ->
            val event = Json.parseToJsonElement(line).jsonObject
            val body = event["updateComponents"] as? JsonObject ?: return@map line
            val id = body.getValue("surfaceId").jsonPrimitive.content
            buildJsonObject {
                put("version", "v0.9")
                put("updateComponents", JsonObject(body + ("components" to JsonArray(lowered.getValue(id).values.toList()))))
            }.toString()
        } + batch.componentsBySurface.mapNotNull { (id, graph) ->
            val data = CardRowState.prepare(graph, initialData(batch.lines, id), CardLiveRules.isLive(id))
            data[CardRowState.ROOT]?.let { rows -> buildJsonObject {
                put("version", "v0.9")
                put("updateDataModel", buildJsonObject {
                    put("surfaceId", id); put("path", "/${CardRowState.ROOT}"); put("value", rows)
                })
            }.toString() }
        }
    }
    fun field(value: JsonElement, path: String): JsonElement {
        require(path.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(/[A-Za-z_][A-Za-z0-9_]*)*")) &&
            path.split('/').none { it in setOf("__proto__", "constructor", "prototype") }) { "Invalid item field" }
        var current = value
        path.split('/').forEach { current = (current as? JsonObject)?.get(it) ?: error("Missing item field: $path") }
        return current
    }

    fun evaluate(value: JsonElement, data: JsonObject): JsonElement =
        evaluate(value) { path -> if (path == "/") data else field(data, path.removePrefix("/")) }

    fun evaluate(value: JsonElement, resolve: (String) -> JsonElement): JsonElement {
        if (value is JsonPrimitive) return value
        val evaluate = DeepRecursiveFunction<JsonElement, JsonElement> { node ->
            when (node) {
                is JsonObject -> when {
                    node.keys == setOf("path") -> {
                        val path = node.getValue("path").jsonPrimitive.content
                        resolve(path)
                    }
                    "call" in node -> {
                        val args = node.getValue("args").jsonObject.mapValues { A2uiProtocol.toValue(callRecursive(it.value)) }
                        require(args.values.none { it == null }) { "Unresolved Repeat calculation" }
                        @Suppress("UNCHECKED_CAST")
                        A2uiProtocol.toJson(CardFunctions.evaluate(node.getValue("call").jsonPrimitive.content, args as Map<String, Any>))
                    }
                    else -> JsonObject(node.mapValues { callRecursive(it.value) })
                }
                is JsonArray -> JsonArray(node.map { callRecursive(it) })
                else -> node
            }
        }
        return evaluate(value)
    }
    fun initialData(lines: List<String>, surface: String): JsonObject {
        var data = JsonObject(emptyMap())
        lines.forEach { line ->
            val event = Json.parseToJsonElement(line).jsonObject["updateDataModel"] as? JsonObject
            if (event != null && event["surfaceId"]?.jsonPrimitive?.content == surface)
                data = put(data, event["path"]?.jsonPrimitive?.content ?: "/", event.getValue("value"))
        }
        return data
    }

    fun put(data: JsonObject, path: String, value: JsonElement): JsonObject {
        if (path == "/") return value.jsonObject
        val parts = path.removePrefix("/").split('/')
        fun write(node: JsonObject, index: Int): JsonObject = JsonObject(node + (parts[index] to
            if (index == parts.lastIndex) value else write(node[parts[index]] as? JsonObject ?: JsonObject(emptyMap()), index + 1)))
        return write(data, 0)
    }

    fun expand(graph: Map<String, JsonObject>, data: JsonObject): Map<String, JsonObject> =
        expand(graph, data, dataSource = { data }, onRow = { _, _, _, _, _ -> })

    fun expand(graph: Map<String, JsonObject>, data: JsonObject,
        dataSource: () -> JsonObject = { data },
        onRow: (String, String, JsonObject, String, List<String>) -> Unit,
    ): Map<String, JsonObject> {
        val output = linkedMapOf<String, JsonObject>()
        fun literal(value: JsonElement): JsonElement {
            value.visitObjects { obj ->
                require(obj.keys.none { it in setOf("path", "call", "item", "item_state", "event_value", "__proto__", "constructor", "prototype") }) {
                    "Item data cannot inject bindings or functions"
                }
            }
            return value
        }
        fun substitute(source: JsonElement, item: JsonObject?, scope: String?): JsonElement {
            if (source is JsonPrimitive) return source
            val replace = DeepRecursiveFunction<JsonElement, JsonElement> { value ->
                when (value) {
                    is JsonObject -> if ("item" in value) {
                        require(value.keys == setOf("item") && item != null) { "item is only available inside Repeat templates" }
                        literal(field(item, value.getValue("item").jsonPrimitive.content))
                    } else if ("item_state" in value) {
                        require(scope != null) { "item_state is only available inside Repeat templates" }
                        buildJsonObject { put("path", CardRowState.path(scope.substringBefore(':'), scope.substringAfter(':'),
                            value.getValue("item_state").jsonPrimitive.content)) }
                    } else JsonObject(value.mapValues { callRecursive(it.value) })
                    is JsonArray -> JsonArray(value.map { callRecursive(it) })
                    else -> value
                }
            }
            return replace(source)
        }
        data class Visit(val id: String, val scope: String?, val item: JsonObject?, val parents: List<String>)
        val active = mutableSetOf<String>()
        val visit = DeepRecursiveFunction<Visit, String> { (id, scope, item, parentKeys) ->
            val resultId = if (scope == null) id else "r_" + A2uiProtocol.fingerprint("$scope:$id").take(48)
            if (resultId in output) return@DeepRecursiveFunction resultId
            require(active.add(id)) { "Cyclic components" }
            val definition = graph[id] ?: error("Missing template component")
            val result = if (definition["component"]?.jsonPrimitive?.content == "Repeat") {
                val resolved = JsonObject(definition + ("items" to substitute(definition.getValue("items"), item, scope)))
                val rows = evaluate(resolved.getValue("items"), dataSource()) as? JsonArray ?: error("Repeat items must be an array")
                val max = definition["maxItems"]?.jsonPrimitive?.int ?: 20
                require(max in 1..32 && rows.size <= max) { "Repeat exceeds maxItems" }
                val keyField = definition.getValue("key").jsonPrimitive.content
                val keys = mutableSetOf<String>()
                val children = rows.map { row ->
                    val obj = row as? JsonObject ?: error("Repeat items must be objects")
                    val key = field(obj, keyField) as? JsonPrimitive ?: error("Repeat key must be a string")
                    require(key.isString && key.content.isNotBlank() && key.content.length <= 80 && keys.add(key.content)) {
                        "Repeat keys must be unique nonempty strings"
                    }
                    onRow(resultId, id, resolved, key.content, parentKeys)
                    JsonPrimitive(callRecursive(Visit(definition.getValue("child").jsonPrimitive.content,
                        "$resultId:${key.content}", obj, parentKeys + key.content)))
                }
                buildJsonObject { put("id", resultId); put("component", "Column"); put("children", JsonArray(children)) }
            } else JsonObject(definition.mapValues { (name, value) ->
                when (name) {
                    "id" -> JsonPrimitive(resultId)
                    "child", "trigger" -> JsonPrimitive(callRecursive(Visit(value.jsonPrimitive.content, scope, item, parentKeys)))
                    "children" -> JsonArray(value.jsonArray.map {
                        JsonPrimitive(callRecursive(Visit(it.jsonPrimitive.content, scope, item, parentKeys)))
                    })
                    else -> substitute(value, item, scope)
                }
            })
            active.remove(id)
            output[resultId] = result
            resultId
        }
        visit(Visit("root", null, null, emptyList()))
        return output
    }
}
