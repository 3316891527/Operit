package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.theme.script.AdornmentGeometry
import com.ai.assistance.operit.data.theme.script.AdornmentGraphic
import com.ai.assistance.operit.data.theme.script.AdornmentPaint
import com.ai.assistance.operit.ui.theme.script.LocalThemeScriptState
import com.ai.assistance.operit.ui.theme.script.ThemeScriptState
import com.ai.assistance.operit.ui.theme.script.brush
import com.ai.assistance.operit.ui.theme.script.themeColor

private fun AdornmentPaint.brushFor(size: Size): Brush? =
    if (gradient != null) gradient.brush(size) else fill?.let { SolidColor(themeColor(it)) }

/** 容器和普通形状共用画笔。描边中心内缩半个线宽，透明度一次性应用于整个节点。 */
internal fun Modifier.adornmentPaint(paint: AdornmentPaint, oval: Boolean = false): Modifier {
    val base = if (paint.opacity < 1f) alpha(paint.opacity) else this
    val clipped = if (paint.radius > 0f) base.clip(RoundedCornerShape(paint.radius.dp)) else base
    if (paint.fill == null && paint.gradient == null && paint.strokeWidth == 0f) return clipped
    return clipped.drawWithCache {
        if (size.isEmpty()) return@drawWithCache onDrawWithContent { drawContent() }
        val fill = paint.brushFor(size)
        val stroke = paint.stroke?.let { SolidColor(themeColor(it)) }
        val width = minOf(size.minDimension, paint.strokeWidth.dp.toPx())
        val radius = minOf(paint.radius.dp.toPx(), size.minDimension / 2f)
        fun DrawScope.drawSurface(brush: Brush, inset: Float, style: DrawStyle) {
            val origin = Offset(inset, inset)
            val bounds = Size(size.width - inset * 2f, size.height - inset * 2f)
            if (oval) drawOval(brush, origin, bounds, style = style)
            else drawRoundRect(brush, origin, bounds, CornerRadius((radius - inset).coerceAtLeast(0f)), style = style)
        }
        onDrawWithContent {
            if (fill != null) drawSurface(fill, 0f, Fill)
            drawContent()
            if (stroke != null && width > 0f) {
                if (width >= size.minDimension) drawSurface(stroke, 0f, Fill)
                else drawSurface(stroke, width / 2f, Stroke(width))
            }
        }
    }
}

@Composable
internal fun AdornmentFigure(item: AdornmentGraphic) {
    val paint = item.paint
    val vector = item.path
    val modifier = if (vector == null) {
        Modifier.adornmentPaint(paint, oval = item.geometry != AdornmentGeometry.Rect)
    } else {
        val state = LocalThemeScriptState.current as ThemeScriptState.Ready
        val path = state.adornmentPaths.getValue(vector.data)
        Modifier.clipToBounds().alpha(paint.opacity).drawWithCache {
            val viewport = Size(vector.viewportWidth, vector.viewportHeight)
            val factor = minOf(size.width / viewport.width, size.height / viewport.height)
            if (!factor.isFinite() || factor <= 0f) return@drawWithCache onDrawBehind { }
            val left = (size.width - viewport.width * factor) / 2f
            val top = (size.height - viewport.height * factor) / 2f
            val fill = paint.brushFor(viewport)
            val stroke = paint.stroke?.let(::themeColor)
            val width = paint.strokeWidth.dp.toPx() / factor
            onDrawBehind {
                withTransform({
                    translate(left, top)
                    scale(factor, factor, Offset.Zero)
                }) {
                    if (fill != null) drawPath(path, fill)
                    if (stroke != null && width > 0f && width.isFinite()) drawPath(path, stroke, style = Stroke(width))
                }
            }
        }
    }
    Layout(content = {}, modifier = modifier) { _, constraints ->
        val width = constraints.constrainWidth(item.width?.dp?.roundToPx()?.coerceAtLeast(1) ?: constraints.minWidth)
        val height = constraints.constrainHeight(item.height?.dp?.roundToPx()?.coerceAtLeast(1) ?: constraints.minHeight)
        if (item.geometry == AdornmentGeometry.Circle) {
            val size = minOf(width, height)
            layout(size, size) { }
        } else layout(width, height) { }
    }
}
