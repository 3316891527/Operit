package com.ai.assistance.operit.ui.common.a2ui

import com.ai.assistance.operit.core.chat.a2ui.protocol.A2uiProtocol
import com.ai.assistance.operit.core.chat.a2ui.protocol.CardRepeat
import com.ai.assistance.operit.core.chat.a2ui.protocol.CardVectorData

import androidx.a2ui.compose.runtime.*
import androidx.a2ui.compose.ui.A2uiComponent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import kotlin.math.min

internal object CardVector : A2uiComponent {
    override val name = "Vector"
    override val description = "Bounded vector primitives with data-bound properties; no scripts or SVG markup."
    private val label = A2uiProperty.any("label")
    private val width = A2uiProperty.any("width")
    private val height = A2uiProperty.any("height")
    private val shapes = A2uiProperty.any("shapes")
    override val properties = listOf(label, width, height, shapes)
    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        val resolve = LocalCardValueResolver.current
        // Keep invalid expressions inside the visual's boundary. AndroidX bind reports an
        // irreversible registry error; this pure evaluator lets the user correct input.
        val data = runCatching {
            CardVectorData.parse(CardRepeat.evaluate(A2uiProtocol.toJson(mapOf(
                "label" to properties[label], "width" to properties[width],
                "height" to properties[height], "shapes" to properties[shapes],
            )), resolve).jsonObject)
        }.getOrNull()
        if (data == null) {
            Text(stringResource(R.string.a2ui_invalid), modifier, color = MaterialTheme.colorScheme.error)
            return
        }
        val scheme = MaterialTheme.colorScheme
        val measurer = rememberTextMeasurer()
        // In a row, a small coordinate viewport is also the graphic's preferred
        // width. A standalone diagram still expands; Frame can set an explicit size.
        Canvas(modifier
            .then(if (LocalCardRowItem.current) Modifier.widthIn(max = data.width.dp) else Modifier)
            .fillMaxWidth().heightIn(max = 320.dp).aspectRatio(data.width / data.height)
            .clipToBounds().semantics { contentDescription = data.label }) {
            val scale = min(size.width / data.width, size.height / data.height)
            val origin = Offset((size.width-data.width*scale)/2, (size.height-data.height*scale)/2)
            fun point(x: Float, y: Float) = origin + Offset(x*scale, y*scale)
            data.shapes.forEach { shape ->
                val n = shape.values
                val tones = if (shape.tone == "accent") scheme.primary to scheme.primaryContainer else cardToneColors(shape.tone, scheme)
                // Filled regions use the quiet semantic background, keeping overlaid labels readable.
                val color = if (shape.filled && shape.type in setOf("rect","circle","polygon")) tones.second else tones.first
                val style = if (shape.filled) androidx.compose.ui.graphics.drawscope.Fill else Stroke(shape.stroke*scale)
                when (shape.type) {
                    "line" -> drawLine(color, point(n.getValue("x1"),n.getValue("y1")), point(n.getValue("x2"),n.getValue("y2")), shape.stroke*scale)
                    "arrow" -> {
                        val start = point(n.getValue("x1"), n.getValue("y1"))
                        val end = point(n.getValue("x2"), n.getValue("y2"))
                        drawLine(color, start, end, shape.stroke * scale)
                        val delta = end - start
                        val length = delta.getDistance()
                        if (length > 0f) {
                            val unit = delta / length
                            val head = min(length / 2f, 8f * scale + shape.stroke * scale)
                            val side = Offset(-unit.y, unit.x) * head * 0.5f
                            drawPath(Path().apply {
                                moveTo(end.x, end.y)
                                val left = end - unit * head + side
                                val right = end - unit * head - side
                                lineTo(left.x, left.y); lineTo(right.x, right.y); close()
                            }, color)
                        }
                    }
                    "quadratic", "cubic" -> {
                        val start = point(n.getValue("x1"), n.getValue("y1"))
                        val end = point(n.getValue("x2"), n.getValue("y2"))
                        val path = Path().apply {
                            moveTo(start.x, start.y)
                            if (shape.type == "quadratic") {
                                val control = point(n.getValue("cx"), n.getValue("cy"))
                                quadraticTo(control.x, control.y, end.x, end.y)
                            } else {
                                val c1 = point(n.getValue("cx1"), n.getValue("cy1"))
                                val c2 = point(n.getValue("cx2"), n.getValue("cy2"))
                                cubicTo(c1.x, c1.y, c2.x, c2.y, end.x, end.y)
                            }
                        }
                        drawPath(path, color, style = Stroke(shape.stroke * scale))
                    }
                    "rect" -> drawRect(color, point(n.getValue("x"),n.getValue("y")), Size(n.getValue("width")*scale,n.getValue("height")*scale), style = style)
                    "circle" -> drawCircle(color,n.getValue("r")*scale,point(n.getValue("cx"),n.getValue("cy")),style=style)
                    "polyline", "polygon" -> {
                        val path = Path()
                        shape.points.forEachIndexed { i, p -> val q = point(p.x,p.y); if (i==0) path.moveTo(q.x,q.y) else path.lineTo(q.x,q.y) }
                        if (shape.type == "polygon") path.close()
                        drawPath(path,color,style=if(shape.type=="polyline") Stroke(shape.stroke*scale) else style)
                    }
                    "text" -> drawText(measurer, AnnotatedString(shape.text),
                        point(n.getValue("x"),n.getValue("y")),
                        style = TextStyle(color=color,fontSize=(n.getValue("size")*scale/density/fontScale).sp))
                }
            }
        }
    }
}
