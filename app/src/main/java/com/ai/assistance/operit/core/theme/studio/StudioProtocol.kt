package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.authoring.ThemeJsonDocument
import com.ai.assistance.operit.data.theme.script.authoring.ThemeJsonSyntaxException
import kotlinx.serialization.json.*

internal fun JsonObject.text(key: String): String? = get(key)?.jsonPrimitive?.contentOrNull
internal fun JsonObject.number(key: String): Int? = get(key)?.jsonPrimitive?.int
internal fun JsonObject.flag(key: String): Boolean = get(key)?.jsonPrimitive?.boolean == true
internal fun Iterable<String>.strings() = JsonArray(map(::JsonPrimitive))

internal class StudioFailure(
    val code: String,
    val summary: String,
    val details: JsonObject = JsonObject(emptyMap()),
) : IllegalArgumentException("$code: $summary") {
    fun at(key: String, index: Int) = StudioFailure(code, summary, buildJsonObject {
        details.forEach { (k, v) -> put(k, v) }
        put(key, index)
    })
}

internal fun reject(code: String, message: String, more: JsonObjectBuilder.() -> Unit = {}): Nothing =
    throw StudioFailure(code, message, buildJsonObject(more))

/** 只解释安装包内已声明的请求约束，不接收外部规则、正则表达式或远程引用。 */
internal object StudioProtocol {
    const val VERSION = 1
    const val MAX_REQUEST_BYTES = 512 * 1024
    const val PREFIX = "theme_studio_"
    private fun load(name: String): JsonObject = checkNotNull(
        StudioProtocol::class.java.getResourceAsStream("/operit/studio/$name.json")
    ).bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }
    private val catalog by lazy { load("commands") }
    private val definitions by lazy { load("parameters") }
    val actions get() = catalog.getValue("actions").jsonObject
    fun help(action: String): JsonObject {
        val entry = actions.getValue(action).jsonObject
        return buildJsonObject {
            entry.forEach { (key, value) -> put(key, value) }
            put("common", entry.getValue("base").jsonPrimitive.content.split('+').map {
                catalog.getValue("common").jsonObject.getValue(it).jsonPrimitive.content
            }.strings())
            put("parameters", definitions.getValue("params_$action"))
            if (action == "project_save") put("available_destinations", listOf("private", "studio").strings())
            if (action == "source_write") put("available_inputs", listOf("text", "android", "content", "attachment", "sandbox").strings())
            put("units", "page: limit 1..50, cursor; line/column: 1-based UTF-16; path: (string|int)[]; time_ms: ms")
        }
    }

    fun decode(action: String, raw: String): JsonObject {
        if (action !in actions) reject("UNSUPPORTED_CAPABILITY", "Unknown studio action")
        if (raw.length > MAX_REQUEST_BYTES || raw.toByteArray().size > MAX_REQUEST_BYTES) {
            reject("RESOURCE_LIMIT", "Request too large") { put("max_bytes", MAX_REQUEST_BYTES) }
        }
        val doc = ThemeJsonDocument.parse(raw)
        val value = try {
            doc.requireRoot() as? JsonObject ?: reject("INVALID_ARGUMENT", "Expected one JSON object")
        } catch (e: ThemeJsonSyntaxException) {
            val position = doc.diagnostic("params", e)
            reject("INVALID_ARGUMENT", "Invalid or duplicate JSON member") {
                put("line", position.line); put("column", position.column)
            }
        }
        doc.keys.forEach { slot ->
            if (slot.name?.isWellFormed() == false) reject("INVALID_ARGUMENT", "Invalid Unicode in key")
            if (slot.name?.startsWith("__operit_") == true) reject("UNKNOWN_FIELD", "Reserved context field")
        }
        for (node in doc.nodes) {
            val primitive = node.value as? JsonPrimitive ?: continue
            if (primitive.isString) {
                if (!primitive.content.isWellFormed()) reject("INVALID_ARGUMENT", "Invalid Unicode")
            } else if (primitive != JsonNull && primitive.booleanOrNull == null && primitive.doubleOrNull?.isFinite() != true) {
                reject("INVALID_ARGUMENT", "Non-finite number")
            }
        }
        checkRule(definitions.getValue("params_$action").jsonObject, value, "params")?.let {
            reject(it.code, "${it.path}: ${it.message}") { put("field", it.path) }
        }
        if (action == "preview") StudioScene.from(value)
        if (value.text("request_id")?.isBlank() == true) reject("INVALID_ARGUMENT", "Empty request identifier")
        return value
    }

    private fun String.isWellFormed(): Boolean {
        var i = 0
        while (i < length) {
            val c = this[i++]
            if (c.isLowSurrogate() || (c.isHighSurrogate() && getOrNull(i++)?.isLowSurrogate() != true)) return false
        }
        return true
    }

    private data class Issue(val path: String, val message: String, val code: String = "INVALID_ARGUMENT")

    private fun checkRule(rule: JsonObject, v: JsonElement, path: String): Issue? {
        val ref = rule.text("\$ref")?.substringAfterLast('/')
        if (ref != null) {
            if (ref in setOf("file", "folder", "asset_path") && v is JsonPrimitive && v.isString) {
                val name = v.content
                if (name.contains('\\') || name.any { it.isISOControl() } || name.split('/').any { it in setOf("", ".", "..") }) {
                    return Issue(path, "Invalid project path")
                }
            }
            return checkRule(definitions.getValue(ref).jsonObject, v, path)
        }
        val p = v as? JsonPrimitive
        val number = p?.takeUnless { it.isString }?.doubleOrNull
        val type = rule.text("type")
        val matches = when (type) {
            null -> true
            "object" -> v is JsonObject
            "array" -> v is JsonArray
            "boolean" -> p?.isString == false && p.booleanOrNull != null
            "string" -> p?.isString == true
            "integer" -> p?.isString == false && p.intOrNull != null
            "number" -> number != null && number.isFinite()
            else -> error("Unsupported studio schema type: $type")
        }
        if (!matches) return Issue(path, "Expected $type")
        if ("const" in rule && rule["const"] != v || "enum" in rule && v !in rule.getValue("enum").jsonArray) {
            return Issue(path, "Unsupported value")
        }
        if (v is JsonObject) {
            val fields = rule["properties"]?.jsonObject
            rule["required"]?.jsonArray?.forEach {
                val key = it.jsonPrimitive.content
                if (key !in v) return Issue("$path.$key", "Required")
            }
            for ((key, item) in v) {
                val member = fields?.get(key)
                if (member != null) checkRule(member.jsonObject, item, "$path.$key")?.let { return it }
                else if (rule["additionalProperties"] == JsonPrimitive(false)) {
                    return Issue("$path.${key.take(64)}", "Unknown field", "UNKNOWN_FIELD")
                }
            }
        }
        if (v is JsonArray) {
            if (v.size !in (rule.number("minItems") ?: 0)..(rule.number("maxItems") ?: Int.MAX_VALUE)) {
                return Issue(path, "Invalid item count")
            }
            if (rule.flag("uniqueItems") && v.toSet().size != v.size) return Issue(path, "Duplicate item")
            rule["items"]?.jsonObject?.let { schema ->
                v.forEachIndexed { i, item -> checkRule(schema, item, "$path[$i]")?.let { return it } }
            }
        }
        if (p?.isString == true) {
            val text = p.content
            if (rule.number("minLength") == 1 && text.isEmpty()) return Issue(path, "Empty string")
            rule.text("pattern")?.let { if (!Regex(it).containsMatchIn(text)) return Issue(path, "Invalid format") }
        }
        if (number != null) {
            if (rule["minimum"]?.let { number < it.jsonPrimitive.double } == true ||
                rule["maximum"]?.let { number > it.jsonPrimitive.double } == true ||
                rule["exclusiveMinimum"]?.let { number <= it.jsonPrimitive.double } == true
            ) return Issue(path, "Out of range")
        }
        rule["allOf"]?.jsonArray?.forEach { checkRule(it.jsonObject, v, path)?.let { problem -> return problem } }
        for (key in listOf("oneOf", "anyOf")) {
            val options = rule[key]?.jsonArray ?: continue
            val issues = options.map { checkRule(it.jsonObject, v, path) }
            val count = issues.count { it == null }
            if (count == 0) return issues.filterNotNull().maxBy { it.path.length }
            if (key == "oneOf" && count != 1) return Issue(path, "Choose exactly one alternative")
        }
        rule["not"]?.let { if (checkRule(it.jsonObject, v, path) == null) return Issue(path, "Conflicting parameters") }
        rule["if"]?.let {
            val branch = if (checkRule(it.jsonObject, v, path) == null) "then" else "else"
            rule[branch]?.let { condition -> return checkRule(condition.jsonObject, v, path) }
        }
        return null
    }
}
