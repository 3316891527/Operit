package com.ai.assistance.operit.ui.features.management.settings.components.picker

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

private val hueColors = (0..6).map { Color.hsv(it * 60f, 1f, 1f) }
private val whiteWash = Brush.horizontalGradient(listOf(Color.White, Color.White.copy(alpha = 0f)))
private val blackWash = Brush.verticalGradient(listOf(Color.Transparent, Color.Black))

/** 拖动期间不以颜色作为指针协程的键。按下就接管手势，避免外层滚动截断连续调色。 */
@Composable
private fun Modifier.colorGesture(inset: Dp, onMove: (Float, Float) -> Unit): Modifier {
    val latest by rememberUpdatedState(onMove)
    return pointerInput(inset) {
        val padding = inset.toPx()
        awaitEachGesture {
            fun fraction(position: Float, length: Int) =
                ((position - padding) / (length - 2f * padding).coerceAtLeast(1f)).coerceIn(0f, 1f)
            fun update(point: Offset) = latest(fraction(point.x, size.width), fraction(point.y, size.height))
            val down = awaitFirstDown()
            down.consume()
            update(down.position)
            drag(down.id) { change ->
                change.consume()
                update(change.position)
            }
        }
    }
}

internal fun DrawScope.checkerboard() {
    val tile = 6.dp.toPx()
    drawRect(Color(0xFFE8E8EC))
    for (row in 0..(size.height / tile).toInt()) {
        for (column in (row % 2)..(size.width / tile).toInt() step 2) {
            drawRect(Color(0xFFACAFB7), Offset(column * tile, row * tile), Size(tile, tile))
        }
    }
}

private fun DrawScope.ring(point: Offset, fill: Color) {
    val r = 7.dp.toPx()
    drawCircle(Color.Black.copy(alpha = .28f), r, point, style = Stroke(4.dp.toPx()))
    drawCircle(fill, r, point)
    drawCircle(Color.White, r, point, style = Stroke(2.dp.toPx()))
}

@Composable
internal fun PickerPlane(editor: ColorEditorState, height: Dp) {
    val hueName = stringResource(R.string.picker_hue)
    val svName = stringResource(R.string.picker_saturation) + " · " + stringResource(R.string.picker_value)
    val hue = editor.color.hue
    Canvas(
        Modifier.fillMaxWidth().height(height).testTag("picker.sv").clip(RoundedCornerShape(12.dp))
            .semantics {
                contentDescription = svName
                stateDescription = editor.text(ColorChannel.Saturation) + "% · " + editor.text(ColorChannel.Value) + "%"
            }
            .colorGesture(0.dp) { x, y -> editor.pick(editor.color.copy(saturation = x, value = 1f - y)) },
    ) {
        val color = editor.color
        drawRect(Color.hsv(color.hue, 1f, 1f))
        drawRect(whiteWash)
        drawRect(blackWash)
        // 渐变端点仍可精确选中，圆环则始终完整地留在画布内。
        val edge = minOf(11.dp.toPx(), size.minDimension / 2f)
        val x = (color.saturation * size.width).coerceIn(edge, size.width - edge)
        val y = ((1f - color.value) * size.height).coerceIn(edge, size.height - edge)
        ring(Offset(x, y), Color(color.argb).copy(alpha = 1f))
    }
    Canvas(
        Modifier.fillMaxWidth().height(34.dp).testTag("picker.hue")
            .channelSemantics(editor, ColorChannel.Hue, hueName)
            .colorGesture(9.dp) { x, _ -> editor.pick(editor.color.copy(hue = x * 360f)) },
    ) {
        val inset = 9.dp.toPx()
        val track = 10.dp.toPx()
        val span = (size.width - inset * 2).coerceAtLeast(1f)
        drawRoundRect(
            Brush.horizontalGradient(hueColors, inset, inset + span),
            topLeft = Offset(0f, center.y - track / 2), size = Size(size.width, track), cornerRadius = CornerRadius(track / 2),
        )
        ring(Offset(inset + span * hue / 360f, center.y), Color.hsv(hue, 1f, 1f))
    }
}

private fun Modifier.channelSemantics(editor: ColorEditorState, channel: ColorChannel, label: String) = semantics {
    contentDescription = label
    val range = 0f..channel.maximum.toFloat()
    progressBarRangeInfo = ProgressBarRangeInfo(editor.color.component(channel), range)
    setProgress { value ->
        editor.pick(editor.color.change(channel, value.coerceIn(range)))
        true
    }
}

@Composable
internal fun ChannelStrip(editor: ColorEditorState, channel: ColorChannel, label: String, modifier: Modifier) {
    val color = editor.color
    val maximum = channel.maximum.toFloat()
    val gradient = when (channel) {
        ColorChannel.Hue -> hueColors
        ColorChannel.Alpha -> listOf(Color(color.argb).copy(alpha = 0f), Color(color.argb).copy(alpha = 1f))
        else -> listOf(0f, maximum).map { Color(color.change(channel, it).argb).copy(alpha = 1f) }
    }
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).testTag("picker.strip.${channel.name}")
            .channelSemantics(editor, channel, label)
            .colorGesture(0.dp) { x, _ -> editor.pick(editor.color.change(channel, x * maximum)) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.matchParentSize()) {
            if (channel == ColorChannel.Alpha) checkerboard()
            drawRect(Brush.horizontalGradient(gradient))
            val edge = minOf(3.dp.toPx(), size.width / 2f)
            val x = (color.component(channel) / maximum * size.width).coerceIn(edge, size.width - edge)
            val start = Offset(x, 5.dp.toPx())
            val end = Offset(x, size.height - 5.dp.toPx())
            drawLine(Color.Black.copy(alpha = .36f), start, end, 4.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White, start, end, 2.dp.toPx(), StrokeCap.Round)
        }
        Text(
            label, Modifier.padding(horizontal = 10.dp).clearAndSetSemantics {},
            style = MaterialTheme.typography.labelMedium.copy(shadow = Shadow(Color.Black, Offset.Zero, 5f)),
            color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
