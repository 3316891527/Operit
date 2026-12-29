package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import kotlinx.coroutines.delay

@Composable
internal fun Modifier.composeBorderSides(value: Any?): Modifier {
    val sides = value as? Map<*, *> ?: return this
    val lines = mutableMapOf<String, Pair<Float, Color>>()
    for (name in listOf("start", "end", "top", "bottom")) {
        val side = sides[name] as? Map<*, *> ?: continue
        val width = (side["width"] as? Number)?.toFloat() ?: 1f
        val color = resolveColorValue(side["color"]) ?: MaterialTheme.colorScheme.outline
        val alpha = (side["alpha"] as? Number)?.toFloat()?.coerceIn(0f, 1f) ?: color.alpha
        if (width.isFinite() && width > 0) lines[name] = width to color.copy(alpha = alpha)
    }
    return drawWithContent {
        drawContent()
        for ((side, line) in lines) {
            val width = line.first.dp.toPx()
            if (side == "top" || side == "bottom") {
                val y = if (side == "top") width / 2 else size.height - width / 2
                drawLine(line.second, Offset(0f, y), Offset(size.width, y), width)
            } else {
                val left = (side == "start") == (layoutDirection == LayoutDirection.Ltr)
                val x = if (left) width / 2 else size.width - width / 2
                drawLine(line.second, Offset(x, 0f), Offset(x, size.height), width)
            }
        }
    }
}

internal fun Modifier.composeCursor(name: Any?): Modifier {
    val icon = when (name) {
        "resizeColumn" -> PointerIcon(android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW)
        "resizeRow" -> PointerIcon(android.view.PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW)
        "click" -> PointerIcon.Hand
        "text" -> PointerIcon.Text
        "basic" -> PointerIcon.Default
        else -> return this
    }
    return pointerHoverIcon(icon)
}

/** 光带只改变绘制颜色，布局、输入与逐帧调度均留在本机。 */
@Composable
internal fun GlowNode(node: ToolPkgComposeDslNode, resolver: ComposeDslModifierResolver) {
    val props = node.props
    val palette = mutableListOf<Color>()
    for (item in (props["colors"] as? List<*>).orEmpty()) resolveColorValue(item)?.let(palette::add)
    val scheme = MaterialTheme.colorScheme
    val colors = if (palette.size < 2) listOf(scheme.primary, scheme.tertiary) else palette
    val duration = props.int("durationMillis", 6000).coerceIn(1000, 60000)
    val phase = if (props.bool("running", true)) {
        rememberInfiniteTransition(label = "边框").animateFloat(0f, 1f,
            animationSpec = infiniteRepeatable(tween(duration, easing = LinearEasing)), label = "光带")
    } else null
    Canvas(applyScopedCommonModifier(Modifier, props, resolver).fillMaxSize()) {
        val stroke = props.dp("strokeWidth", 3.dp).coerceIn(0.5.dp, 12.dp).toPx()
        val glow = props.dp("glowWidth", 56.dp).coerceIn(1.dp, 80.dp).toPx()
        val radius = props.dp("cornerRadius").coerceIn(0.dp, 200.dp).toPx()
        val shift = (phase?.value ?: 0f) * colors.size
        val steps = colors.indices.map { i ->
            val left = (i + shift.toInt()) % colors.size
            androidx.compose.ui.graphics.lerp(colors[left], colors[(left + 1) % colors.size], shift % 1f)
        }
        val brush = Brush.sweepGradient(steps + steps.first())
        if (size.minDimension > stroke) {
            val pos = Offset(stroke / 2, stroke / 2)
            val area = Size(size.width - stroke, size.height - stroke)
            for (i in 6 downTo 1) {
                drawRoundRect(brush, pos, area, CornerRadius(radius), alpha = 0.035f, style = Stroke(stroke + i * glow / 6))
            }
            drawRoundRect(brush, pos, area, CornerRadius(radius), style = Stroke(stroke))
        }
    }
}

/** 只绘制插件给出的轨迹，不向系统注入触摸事件。 */
@Composable
internal fun AutomationCursorNode(node: ToolPkgComposeDslNode, resolver: ComposeDslModifierResolver) {
    val props = node.props
    val x = props.floatOrNull("x")
    val y = props.floatOrNull("y")
    val endX = props.floatOrNull("endX")
    val endY = props.floatOrNull("endY")
    val color = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.surface
    val progress = remember { Animatable(0f) }
    LaunchedEffect(props["sequence"], x, y, endX, endY) {
        progress.snapTo(0f)
        delay(props.int("holdMillis", 0).coerceIn(0, 60000).toLong())
        if (endX != null && endY != null) progress.animateTo(1f, tween(320))
    }
    Canvas(applyScopedCommonModifier(Modifier, props, resolver).fillMaxSize()) {
        if (x == null || y == null) return@Canvas
        val w = props.floatOrNull("sourceWidth")
        val h = props.floatOrNull("sourceHeight")
        val t = progress.value
        val raw = Offset(x + ((endX ?: x) - x) * t, y + ((endY ?: y) - y) * t)
        val point = if (w != null && h != null && w > 0 && h > 0) Offset(raw.x * size.width / w, raw.y * size.height / h) else raw
        drawCircle(color.copy(alpha = 0.2f), 16.dp.toPx(), point)
        drawCircle(outline, 8.dp.toPx(), point)
        drawCircle(color, 6.dp.toPx(), point)
    }
}
