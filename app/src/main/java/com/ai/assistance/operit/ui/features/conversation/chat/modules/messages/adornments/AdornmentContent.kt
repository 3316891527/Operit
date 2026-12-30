package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.theme.script.AdornmentGraphic
import com.ai.assistance.operit.data.theme.script.AdornmentGroup
import com.ai.assistance.operit.data.theme.script.AdornmentItem
import com.ai.assistance.operit.data.theme.script.AdornmentSpace
import com.ai.assistance.operit.data.theme.script.AdornmentText
import com.ai.assistance.operit.ui.theme.script.text.ThemeText

internal data class LabelValue(val text: String, val style: TextStyle)
internal typealias VisibleAdornment = AdornmentItem<LabelValue>

/** 续段没有真实头像可测，按与首段相同的内容、间距和内边距计算占位。 */
internal fun Density.adornmentWidth(item: VisibleAdornment, measurer: TextMeasurer, inRow: Boolean = false): Int = when (item) {
    is AdornmentText -> measurer.measure(item.value.text, item.value.style, maxLines = 1, softWrap = false).size.width
    is AdornmentSpace -> if (inRow) item.size.dp.roundToPx() else 0
    is AdornmentGraphic -> item.width?.dp?.roundToPx()?.coerceAtLeast(1) ?: 0
    is AdornmentGroup -> {
        val content = if (item.row) {
            item.children.sumOf { adornmentWidth(it, measurer, true) } + (item.children.size - 1) * item.spacing.dp.roundToPx()
        } else item.children.maxOf { adornmentWidth(it, measurer) }
        content + item.padding.start.dp.roundToPx() + item.padding.end.dp.roundToPx()
    }
}

@Composable
internal fun AdornmentContent(item: VisibleAdornment, inRow: Boolean = false) {
    when (item) {
        is AdornmentText -> ThemeText(
            text = item.value.text, style = item.value.style, color = item.value.style.color,
            softWrap = false, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        is AdornmentSpace -> Spacer(if (inRow) Modifier.width(item.size.dp) else Modifier.height(item.size.dp))
        is AdornmentGraphic -> AdornmentFigure(item)
        is AdornmentGroup -> AdornmentContainer(item)
    }
}

@Composable
private fun AdornmentContainer(group: AdornmentGroup<LabelValue>) {
    val row = group.row
    val padding = group.padding
    Layout(
        modifier = Modifier.adornmentPaint(group.paint).padding(
            start = padding.start.dp, end = padding.end.dp, top = padding.top.dp, bottom = padding.bottom.dp,
        ),
        content = {
            for (child in group.children) key(child.id) { AdornmentContent(child, row) }
        },
    ) { children, constraints ->
        val measured = arrayOfNulls<Placeable>(children.size)
        val limit = if (row) constraints.maxWidth else constraints.maxHeight
        val placement = group.measureGroup(limit, group.spacing.dp.roundToPx(), { it.dp.roundToPx() }) { i, main, cross ->
            val bounds = if (row) {
                Constraints(maxWidth = main, minHeight = cross ?: 0, maxHeight = cross ?: constraints.maxHeight)
            } else {
                Constraints(maxHeight = main, minWidth = cross ?: 0, maxWidth = cross ?: constraints.maxWidth)
            }
            val child = children[i].measure(bounds)
            measured[i] = child
            if (row) GroupSize(child.width, child.height) else GroupSize(child.height, child.width)
        }
        val width = constraints.constrainWidth(if (row) placement.size.main else placement.size.cross)
        val height = constraints.constrainHeight(if (row) placement.size.cross else placement.size.main)
        layout(width, height) {
            for (i in measured.indices) {
                val main = placement.mainOffsets[i]
                val cross = placement.crossOffsets[i]
                requireNotNull(measured[i]).placeRelative(if (row) main else cross, if (row) cross else main)
            }
        }
    }
}
