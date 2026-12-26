package com.ai.assistance.operit.core.chat.a2ui.protocol

import kotlinx.serialization.json.*
import kotlin.math.min

internal data class CardVectorPoint(val x: Float, val y: Float)

internal data class CardVectorData(val label: String, val width: Float, val height: Float, val shapes: List<Shape>) {
    data class Shape(val type: String, val tone: String, val filled: Boolean, val stroke: Float,
        val values: Map<String, Float>, val points: List<CardVectorPoint>, val text: String)
    companion object {
        fun validateDefinition(value: JsonObject) {
            val shapes = value["shapes"] as? JsonArray
            require(shapes != null && shapes.size in 1..64) { "Vector needs 1-64 shapes" }
            shapes.forEach {
                val shape = it as? JsonObject ?: error("Invalid vector shape")
                require(shape["type"] is JsonPrimitive && shape["type"]?.jsonPrimitive?.isString == true) {
                    "Vector shape type must be literal"
                }
                shape["points"]?.let { points ->
                    require(points is JsonArray && points.size <= 128 &&
                        points.all { p -> p is JsonArray && p.size == 2 }) { "Invalid vector points" }
                }
            }
        }
        fun parse(value: JsonObject): CardVectorData {
            fun number(obj: JsonObject, key: String, range: ClosedFloatingPointRange<Float>): Float {
                val n = (obj[key] as? JsonPrimitive)?.takeIf { !it.isString }?.floatOrNull
                require(n != null && n.isFinite() && n in range) { "Invalid vector coordinate: $key" }
                return n
            }
            val width = number(value, "width", 1f..1000f)
            val height = number(value, "height", 1f..1000f)
            val label = (value["label"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            require(label.isNotBlank() && label.length <= 256) { "Vector needs a short accessibility label" }
            val shapes = value["shapes"] as? JsonArray
            require(shapes != null && shapes.size in 1..64) { "Vector needs 1-64 shapes" }
            return CardVectorData(label, width, height, shapes.map { element ->
                val s = element as? JsonObject ?: error("Invalid vector shape")
                val type = s["type"]?.jsonPrimitive?.content
                val keys = when (type) {
                    "line", "arrow" -> setOf("x1", "y1", "x2", "y2")
                    "quadratic" -> setOf("x1", "y1", "cx", "cy", "x2", "y2")
                    "cubic" -> setOf("x1", "y1", "cx1", "cy1", "cx2", "cy2", "x2", "y2")
                    "rect" -> setOf("x", "y", "width", "height")
                    "circle" -> setOf("cx", "cy", "r")
                    "polyline", "polygon" -> setOf("points")
                    "text" -> setOf("x", "y", "text", "size")
                    else -> error("Unsupported vector shape")
                }
                require(s.keys.all { it in keys || it in setOf("type", "tone", "filled", "stroke") }) { "Unknown vector property" }
                val tone = s["tone"]?.jsonPrimitive?.content ?: "neutral"
                require(tone in setOf("neutral", "success", "info", "warning", "error", "accent")) { "Invalid vector tone" }
                val filled = s["filled"]?.let {
                    (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.booleanOrNull
                        ?: error("Invalid vector fill")
                } ?: false
                val stroke = if ("stroke" in s) number(s, "stroke", 0.5f..12f) else 2f
                val numbers = keys.filter { it !in setOf("text", "points", "size") }.associateWith { key ->
                    number(s, key, 0f..when (key) {
                        "y", "y1", "y2", "cy", "cy1", "cy2", "height" -> height
                        "r" -> min(width, height) / 2
                        else -> width
                    })
                }.toMutableMap()
                if (type == "rect") require(numbers.getValue("x") + numbers.getValue("width") <= width &&
                    numbers.getValue("y") + numbers.getValue("height") <= height) { "Vector shape outside viewport" }
                if (type == "circle") {
                    val r = numbers.getValue("r")
                    require(numbers.getValue("cx") in r..(width-r) && numbers.getValue("cy") in r..(height-r)) { "Vector shape outside viewport" }
                }
                val points = if ("points" in keys) {
                    val p = s["points"] as? JsonArray ?: error("Invalid vector points")
                    require(p.size in (if (type == "polygon") 3 else 2)..128) { "Invalid vector point count" }
                    p.map {
                        val pair = it as? JsonArray
                        require(pair != null && pair.size == 2) { "Invalid vector point" }
                        val obj = buildJsonObject { put("x", pair[0]); put("y", pair[1]) }
                        CardVectorPoint(number(obj, "x", 0f..width), number(obj, "y", 0f..height))
                    }
                } else emptyList()
                val text = if (type == "text") {
                    numbers["size"] = if ("size" in s) number(s, "size", 8f..48f) else 16f
                    (s["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                        ?.takeIf { it.length in 1..256 } ?: error("Invalid vector text")
                } else ""
                Shape(type!!, tone, filled, stroke, numbers, points, text)
            })
        }
    }
}
