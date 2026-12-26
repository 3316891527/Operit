package com.ai.assistance.operit.core.chat.a2ui.protocol

import kotlin.math.abs

internal data class CardChartPoint(val label: String, val x: Double, val y: Double)
internal data class CardChartSeries(val label: String, val points: List<CardChartPoint>)

/** Runtime validation also covers values supplied through bindings. */
internal fun cardChartSeries(value: Any?, labels: List<String>, type: String, strict: Boolean = false): List<CardChartSeries> {
    require(type in setOf("line", "bar", "pie", "scatter"))
    val raw = value as? List<*> ?: error("Expected chart series")
    require(raw.size <= if (type == "pie") 1 else 4)
    fun finite(v: Any?): Double = (v as? Number)?.toDouble()?.also {
        require(it.isFinite() && abs(it) <= 1e12)
    } ?: error("Invalid chart number")
    return raw.map { item ->
        val series = item as? Map<*, *> ?: error("Invalid series")
        // 新 Express 严格校验字段；已有消息继续按原协议读取，避免破坏历史卡片。
        if (strict) {
            val fields = if (type == "scatter") setOf("label", "points") else setOf("label", "values")
            require(series.keys.all { it in fields }) { "Unknown series field; use label and ${if (type == "scatter") "points" else "values"}, not name or data" }
            require("label" !in series || series["label"] is String) { "Series label must be a string" }
        }
        val name = (series["label"] as? String).orEmpty().take(120)
        val points = if (type == "scatter") {
            val data = series["points"] as? List<*> ?: error("Missing points")
            require(data.size <= 128)
            data.mapIndexed { i, v ->
                val p = v as? Map<*, *> ?: error("Invalid point")
                if (strict) require(p.keys.all { it in setOf("x", "y", "label") } && ("label" !in p || p["label"] is String)) { "Scatter points use numeric x/y and an optional string label" }
                CardChartPoint((p["label"] as? String) ?: (i + 1).toString(), finite(p["x"]), finite(p["y"]))
            }
        } else {
            val data = series["values"] as? List<*> ?: error("Missing values")
            require(data.size <= 128 && (labels.isEmpty() || labels.size == data.size))
            data.mapIndexed { i, v ->
                val y = finite(v)
                if (type == "pie") require(y >= 0)
                CardChartPoint(labels.getOrNull(i) ?: (i + 1).toString(), i.toDouble(), y)
            }
        }
        CardChartSeries(name, points)
    }.also { data ->
        if (type != "scatter" && data.isNotEmpty()) require(data.all { it.points.size == data.first().points.size })
    }
}

internal fun cardMapMarkers(raw: Any?): List<CardChartPoint> {
    val markers = raw as? List<*> ?: error("Expected markers")
    require(markers.size <= 32)
    return markers.map { item ->
        val marker = item as? Map<*, *> ?: error("Invalid marker")
        val latitude = (marker["latitude"] as? Number)?.toDouble() ?: error("Missing latitude")
        val longitude = (marker["longitude"] as? Number)?.toDouble() ?: error("Missing longitude")
        require(latitude.isFinite() && latitude in -90.0..90.0 && longitude.isFinite() && longitude in -180.0..180.0)
        CardChartPoint((marker["label"] as? String).orEmpty().take(120), longitude, latitude)
    }
}

internal data class CardFlowStep(val title: String, val caption: String, val icon: String?, val tone: String?)

private val flowTones = setOf("neutral", "accent", "success", "info", "warning", "error")
private val flowKeys = setOf("title", "caption", "icon", "tone")

/** Static step diagram data. Bounded so a model cannot produce an unreadable chain. */
internal fun cardFlowSteps(raw: Any?): List<CardFlowStep> {
    val items = raw as? List<*> ?: error("Expected flow steps")
    require(items.size in 1..8) { "Flow needs 1..8 steps" }
    return items.map { item ->
        val step = item as? Map<*, *> ?: error("Invalid flow step")
        require(step.keys.all { it in flowKeys }) { "Unknown flow step field" }
        val title = step["title"] as? String ?: error("Missing flow step title")
        require(title.isNotBlank() && title.length <= 80) { "Invalid flow step title" }
        val caption = step["caption"]?.let { it as? String ?: error("Invalid flow caption") }.orEmpty()
        require(caption.length <= 160) { "Flow caption too long" }
        val icon = step["icon"]?.let { it as? String ?: error("Invalid flow icon") }
        require(icon == null || CardIconIndex.contains(icon)) { "Unknown flow icon" }
        val tone = step["tone"]?.let { it as? String ?: error("Invalid flow tone") }
        require(tone == null || tone in flowTones) { "Unknown flow tone" }
        CardFlowStep(title, caption, icon, tone)
    }
}

/** Native static flow: tiles joined by arrows, horizontal while each tile still fits comfortably. */
