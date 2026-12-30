package com.ai.assistance.operit.data.theme.script

import com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException
import com.ai.assistance.operit.data.theme.script.authoring.ThemeJsonDocument
import java.time.DateTimeException
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

/** 宿主模板只保存绑定描述，既不持有消息，也不持有 QuickJS 实例。 */
internal enum class AdornmentTarget(val wire: String, val avatar: Boolean, val user: Boolean) {
    UserMessage("userMessage", false, true), AiMessage("aiMessage", false, false),
    UserAvatar("userAvatar", true, true), AiAvatar("aiAvatar", true, false),
}

internal enum class AdornmentSource(val wire: String, val time: Boolean = false, val states: Set<String> = emptySet()) {
    MessageTime("messageTime", true), SentAt("sentAt", true), CompletedAt("completedAt", true), CurrentTime("currentTime", true),
    RoleName("roleName"), ModelName("modelName"), Provider("provider"),
    InputTokens("inputTokens"), OutputTokens("outputTokens"), CachedInputTokens("cachedInputTokens"),
    TotalTokens("totalTokens"), CacheHitRate("cacheHitRate"), Tps("tps"),
    WaitDuration("waitDuration"), OutputDuration("outputDuration"),
    UserState("userState", states = setOf("idle", "draft", "queued", "sending")),
    AiState("aiState", states = setOf("idle", "processing", "connecting", "thinking", "writing",
        "executingTool", "processingToolResult", "summarizing", "executingPlan")),
    ReplyState("replyState", states = setOf("sent", "read")),
}

internal sealed interface AdornmentPart {
    data class Literal(val value: String) : AdornmentPart
    data class Field(val source: AdornmentSource) : AdornmentPart
    data class Select(val source: AdornmentSource, val values: Map<String, List<AdornmentPart>>) : AdornmentPart
    data class Time(
        val source: AdornmentSource,
        val format: String,
        val zone: ZoneId?,
    ) : AdornmentPart {
        val precisionMillis = if (format.contains("ss") || format == "iso") 1000L else 60_000L
        val formatter: DateTimeFormatter = if (format == "iso") DateTimeFormatter.ISO_OFFSET_DATE_TIME
            else DateTimeFormatter.ofPattern(format, Locale.US)
    }
}

internal data class AdornmentStyle(
    val fontSize: Float, val weight: Int, val letterSpacing: Float, val italic: Boolean,
    val color: String?, val opacity: Float,
)

internal data class MessageAdornment(
    val id: String, val target: AdornmentTarget, val position: String, val alignment: String,
    val gap: Float, val x: Float, val y: Float, val style: AdornmentStyle, val parts: List<AdornmentPart>,
)

internal class ThemeMessageAdornments private constructor(val nodes: List<MessageAdornment>) {
    private val targets = nodes.groupBy { it.target }
    operator fun get(target: AdornmentTarget) = targets[target].orEmpty()
    private val bindings = nodes.flatMap { it.parts }.flatMap { part ->
        if (part is AdornmentPart.Select) listOf(part) + part.values.values.flatten() else listOf(part)
    }
    private val selectors = bindings.filterIsInstance<AdornmentPart.Select>().map { it.source }.toSet()
    val needsReply = AdornmentSource.ReplyState in selectors
    val needsUser = AdornmentSource.UserState in selectors
    val needsAi = AdornmentSource.AiState in selectors
    val tickMillis = bindings.filterIsInstance<AdornmentPart.Time>()
        .filter { it.source == AdornmentSource.CurrentTime }
        .minOfOrNull { it.precisionMillis }
    val systemZone = bindings.any { it is AdornmentPart.Time && it.zone == null }

    companion object {
        const val MAX_NODES = 12
        const val MAX_PARTS = 33
        val Empty = ThemeMessageAdornments(emptyList())
        val formats = setOf("HH:mm", "HH:mm:ss", "hh:mm a", "MM-dd HH:mm", "yyyy-MM-dd", "yyyy-MM-dd HH:mm:ss", "iso")
        private val idPattern = Regex("[A-Za-z][A-Za-z0-9_-]{0,63}")
        private val colorPattern = Regex("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?")
        private val zones by lazy { ZoneId.getAvailableZoneIds() + "UTC" }

        fun decode(json: String): ThemeMessageAdornments {
            ThemeResourceLimit.ResultBytes.check(json.toByteArray(Charsets.UTF_8).size.toLong())
            val items = ThemeJsonDocument.parse(json).requireRoot() as? JsonArray
                ?: throw ThemeContractException(emptyList(), "Expected an array of message adornments")
            if (items.isEmpty()) return Empty
            if (items.size > MAX_NODES) throw ThemeContractException(emptyList(), "At most $MAX_NODES message adornments")
            val ids = mutableSetOf<String>()
            return ThemeMessageAdornments(items.mapIndexed { index, item ->
                val at = Fields(item, listOf(index.toString()))
                val id = at.string("id")
                if (!idPattern.matches(id) || !ids.add(id)) at.fail("id", "Expected a unique id matching ${idPattern.pattern}")
                node(id, Fields(item, listOf(id)))
            })
        }

        private fun node(id: String, f: Fields): MessageAdornment {
            f.only("id", "type", "target", "position", "alignment", "gap", "offset", "style", "text")
            f.choice("type", setOf("text"))
            val targetName = f.string("target")
            val target = AdornmentTarget.entries.firstOrNull { it.wire == targetName }
                ?: f.fail("target", "Expected userAvatar, aiAvatar, userMessage or aiMessage")
            val pos = f.choice("position", if (target.avatar) setOf("top", "bottom") else setOf("top", "bottom", "innerSide", "outerSide"))
            val align = f.choice("alignment", if (pos == "innerSide" || pos == "outerSide") setOf("top", "center", "bottom") else setOf("start", "center", "end"), "center")
            val offset = f.child("offset").apply { only("x", "y") }
            val style = f.child("style").run {
                only("fontSize", "weight", "letterSpacing", "fontStyle", "color", "opacity")
                val color = if ("color" in obj) string("color") else null
                if (color != null && !colorPattern.matches(color)) fail("color", "Expected #RRGGBB or #AARRGGBB")
                val weight = if ("weight" in obj) number("weight").intOrNull ?: fail("weight", "Expected integer weight") else 400
                if (weight !in 1..1000) fail("weight", "Expected 1..1000")
                AdornmentStyle(float("fontSize", 11f, 6, 32), weight, float("letterSpacing", 0f, -2, 8),
                    choice("fontStyle", setOf("normal", "italic"), "normal") == "italic", color, float("opacity", 1f, 0, 1))
            }
            val decoded = TextReader(target, f).parts(f.obj["text"], listOf(id, "text"), branch = false)
            return MessageAdornment(id, target, pos, align, f.float("gap", 0f, 0, 32),
                offset.float("x", 0f, -24, 24), offset.float("y", 0f, -24, 24), style, decoded)
        }

        /** 每个节点的所有分支共同计入预算。状态分支允许普通绑定和模板，不允许再嵌一层选择器。 */
        private class TextReader(val target: AdornmentTarget, val node: Fields) {
            private var remaining = 96
            private var characters = 256

            fun parts(value: JsonElement?, path: List<String>, branch: Boolean): List<AdornmentPart> {
                val array = value as? JsonArray ?: throw ThemeContractException(path, "Expected text parts")
                remaining -= array.size
                if (array.size !in 1..MAX_PARTS || remaining < 0) node.fail("text", "Too many or missing text parts")
                return array.mapIndexed { index, part ->
                    if (part is JsonPrimitive && part.isString) {
                        characters -= part.content.length
                        if (characters < 0) node.fail("text", "At most 256 literal characters per node")
                        AdornmentPart.Literal(part.content)
                    } else {
                        val here = path + index.toString()
                        val f = Fields(part, here)
                        val key = f.string("source")
                        val source = AdornmentSource.entries.firstOrNull { it.wire == key }
                            ?: f.fail("source", "Unknown message source")
                        if (source.states.isEmpty()) binding(f, source) else {
                            f.only("source", "values")
                            if (branch) f.fail("source", "Cannot nest state selectors")
                            if ((source == AdornmentSource.AiState) == target.user) f.fail("source", "Wrong message side for $key")
                            val values = f.child("values")
                            if (values.obj.isEmpty()) f.fail("values", "Expected at least one state")
                            AdornmentPart.Select(source, values.obj.mapValues { (state, text) ->
                                if (state !in source.states) values.fail(state, "Unknown $key state")
                                parts(text, here + "values" + state, branch = true)
                            })
                        }
                    }
                }
            }
        }

        private fun binding(f: Fields, source: AdornmentSource): AdornmentPart {
            if (source.time) {
                f.only("source", "format", "timeZone")
                val format = f.choice("format", formats, "HH:mm")
                val zone = f.string("timeZone", "system")
                if (zone != "system" && zone !in zones) f.fail("timeZone", "Expected system or a known IANA time zone")
                val zoneId = try { if (zone == "system") null else ZoneId.of(zone) }
                    catch (_: DateTimeException) { f.fail("timeZone", "Invalid time zone") }
                return AdornmentPart.Time(source, format, zoneId)
            }
            f.only("source")
            return AdornmentPart.Field(source)
        }
    }
}

/** 解码声明时保留节点名与嵌套字段路径，不猜测用户源码行号。 */
private class Fields(value: JsonElement, private val path: List<String>) {
    val obj = value as? JsonObject ?: throw ThemeContractException(path, "Expected an object")
    fun fail(key: String, reason: String): Nothing = throw ThemeContractException(path + key, reason)
    fun only(vararg names: String) { obj.keys.firstOrNull { it !in names }?.let { fail(it, "Unknown field '$it'") } }
    fun child(key: String) = Fields(obj[key] ?: JsonObject(emptyMap()), path + key)
    fun string(key: String, default: String? = null): String {
        if (key !in obj && default != null) return default
        return (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail(key, "Expected a string")
    }
    fun choice(key: String, values: Set<String>, default: String? = null): String =
        string(key, default).takeIf { it in values } ?: fail(key, "Expected ${values.joinToString()}")
    fun number(key: String) = (obj[key] as? JsonPrimitive)?.takeUnless { it.isString } ?: fail(key, "Expected a number")
    fun float(key: String, default: Float, min: Int, max: Int): Float {
        if (key !in obj) return default
        val value = number(key).floatOrNull ?: fail(key, "Expected a number")
        if (!value.isFinite() || value < min || value > max) fail(key, "Expected $min..$max")
        return value
    }
}
