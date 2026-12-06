package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslParser
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlin.math.round

@Composable
internal fun renderComposeDslSliderNode(
    node: ToolPkgComposeDslNode,
    onAction: (String, Any?) -> Unit,
    modifierResolver: ComposeDslModifierResolver,
) {
    val props = node.props
    val modifier = applyScopedCommonModifier(Modifier, props, modifierResolver)
    val min = props.floatOrNull("min")
    val max = props.floatOrNull("max")
    val value = props.floatOrNull("value")
    val divisions = props.floatOrNull("divisions")?.toInt()
    if (min == null || max == null || value == null || min >= max ||
        !(max - min).isFinite() || !value.isFinite() || value !in min..max ||
        (divisions != null && divisions <= 0)
    ) {
        Text("Slider requires a value within valid bounds.", modifier = modifier)
        return
    }
    val changeId = ToolPkgComposeDslParser.extractActionId(props["onValueChange"])
    val finishedId = ToolPkgComposeDslParser.extractActionId(props["onValueChangeFinished"])
    val label = props.stringOrNull("label")
    var dragValue by remember(min, max, divisions) { mutableStateOf<Float?>(null) }

    Column(modifier = modifier) {
        if (!label.isNullOrEmpty()) Text(label)
        Slider(
            value = dragValue ?: value,
            onValueChange = { next ->
                // 量化拖动值，避免滑块为插件给出的分段数分配刻度数组。
                val snapped = if (divisions == null) next else {
                    val fraction = ((next - min) / (max - min)).toDouble()
                    val step = round(fraction * divisions) / divisions
                    (min + (max - min) * step).toFloat().coerceIn(min, max)
                }
                if (snapped != dragValue) {
                    dragValue = snapped
                    changeId?.let { onAction(it, snapped) }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = props.bool("enabled", true) && (changeId != null || finishedId != null),
            valueRange = min..max,
            onValueChangeFinished = {
                finishedId?.let { onAction(it, dragValue ?: value) }
                dragValue = null
            },
        )
    }
}

@Composable
internal fun renderComposeDslScrollAreaNode(
    node: ToolPkgComposeDslNode,
    onAction: (String, Any?) -> Unit,
    nodePath: String,
    modifierResolver: ComposeDslModifierResolver,
) {
    val props = node.props
    val horizontal = props["axis"] == "horizontal"
    val scrollState = rememberScrollState()
    val thumbVisible = props.bool("thumbVisibility", false)
    val trackVisible = thumbVisible && props.bool("trackVisibility", false)
    val thumbColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.70f)
    val trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)
    val content = node.slots["content"] ?: node.children
    val viewportSize = Modifier.scrollAreaViewportSize(
        width = props.floatOrNull("width")?.takeIf { it.isFinite() }?.dp,
        height = props.floatOrNull("height")?.takeIf { it.isFinite() }?.dp,
    )
    val modifier = applyScopedCommonModifier(viewportSize, props - listOf("width", "height"), modifierResolver)

    BoxWithConstraints(modifier = modifier) {
        // 滚动容器只在对应轴有可视窗口时消费滚动。无界父布局按内容测量。
        if (horizontal) {
            val modifier = if (constraints.hasBoundedWidth) {
                Modifier.composeDslScrollbar(scrollState, true, thumbVisible, trackVisible, thumbColor, trackColor)
                    .horizontalScroll(scrollState)
            } else Modifier
            Row(modifier) {
                renderComposeDslNodes(content, onAction, "$nodePath:content") { base, childProps ->
                    rowComposeDslModifierResolver(base, childProps)
                }
            }
        } else {
            val modifier = if (constraints.hasBoundedHeight) {
                Modifier.composeDslScrollbar(scrollState, false, thumbVisible, trackVisible, thumbColor, trackColor)
                    .verticalScroll(scrollState)
            } else Modifier
            Column(modifier) {
                renderComposeDslNodes(content, onAction, "$nodePath:content") { base, childProps ->
                    columnComposeDslModifierResolver(base, childProps)
                }
            }
        }
    }
}

private fun Modifier.scrollAreaViewportSize(width: Dp?, height: Dp?): Modifier {
    if (width == null && height == null) return this

    return layout { measurable, constraints ->
        // 先按父布局限制请求尺寸，再用 Compose 的位宽限制编码，保留另一轴的约束。
        var viewport = constraints
        if (width != null) {
            val widthPx = viewport.constrainWidth(width.roundToPx().coerceAtMost(Constraints.Infinity - 1))
            viewport = Constraints.fitPrioritizingHeight(
                minWidth = widthPx,
                maxWidth = widthPx,
                minHeight = viewport.minHeight,
                maxHeight = viewport.maxHeight,
            )
        }
        if (height != null) {
            val heightPx = viewport.constrainHeight(height.roundToPx().coerceAtMost(Constraints.Infinity - 1))
            viewport = Constraints.fitPrioritizingWidth(
                minWidth = viewport.minWidth,
                maxWidth = viewport.maxWidth,
                minHeight = heightPx,
                maxHeight = heightPx,
            )
        }
        val placeable = measurable.measure(viewport)
        layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
}

private fun Modifier.composeDslScrollbar(
    state: ScrollState,
    horizontal: Boolean,
    thumbVisible: Boolean,
    trackVisible: Boolean,
    thumbColor: Color,
    trackColor: Color,
): Modifier = drawWithContent {
    drawContent()
    if (!(thumbVisible || state.isScrollInProgress) || state.maxValue !in 1 until Int.MAX_VALUE) {
        return@drawWithContent
    }
    val viewport = if (horizontal) size.width else size.height
    val crossExtent = if (horizontal) size.height else size.width
    if (viewport <= 0f || crossExtent <= 0f) return@drawWithContent
    val width = 3.dp.toPx().coerceAtMost(crossExtent)
    val rtl = layoutDirection == LayoutDirection.Rtl
    val crossStart = if (horizontal || !rtl) crossExtent - width else 0f
    val radius = CornerRadius(width / 2)
    val length = (viewport * (viewport / (viewport + state.maxValue)))
        .coerceIn(12.dp.toPx().coerceAtMost(viewport), viewport)
    val progress = state.value.toFloat() / state.maxValue
    val offset = (viewport - length) * if (horizontal && rtl) 1f - progress else progress

    fun point(axis: Float) = if (horizontal) Offset(axis, crossStart) else Offset(crossStart, axis)
    fun extent(axis: Float) = if (horizontal) Size(axis, width) else Size(width, axis)

    if (trackVisible) drawRoundRect(trackColor, point(0f), extent(viewport), radius)
    drawRoundRect(thumbColor, point(offset), extent(length), radius)
}