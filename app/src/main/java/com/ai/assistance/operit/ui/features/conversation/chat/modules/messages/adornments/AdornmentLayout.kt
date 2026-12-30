package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.theme.script.AdornmentTarget
import com.ai.assistance.operit.data.theme.script.MessageAdornment
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.timeline.LocalChatMessageSlice
import com.ai.assistance.operit.ui.theme.script.LocalAdornmentClock
import com.ai.assistance.operit.ui.theme.script.text.ThemeText
import com.ai.assistance.operit.ui.theme.script.themeColor

private data class Label(val node: MessageAdornment, val text: String, val style: TextStyle)

@Composable
private fun labels(
    message: ChatMessage,
    target: AdornmentTarget,
    first: Boolean = true,
    last: Boolean = true,
): List<Label> {
    val status = LocalAdornmentStatus.current ?: return emptyList()
    val nodes = messageTemplate()?.get(target) ?: return emptyList()
    if (nodes.isEmpty()) return emptyList()
    val clock = LocalAdornmentClock.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val typography = MaterialTheme.typography.labelSmall
    return nodes.mapNotNull { node ->
        // 侧边在续段只参与宽度测量；顶部和底部不为无关分片解析或订阅时钟。
        if ((!first && node.position == "top") || (!last && node.position == "bottom")) return@mapNotNull null
        val text = node.resolveText(message, status, { precision -> checkNotNull(clock).read(precision) }, { checkNotNull(clock).zone.value })
            ?: return@mapNotNull null
        val style = node.style
        val color = style.color?.let(::themeColor) ?: muted
        Label(node, text, typography.copy(
            fontSize = style.fontSize.sp, lineHeight = (style.fontSize * 1.3f).sp,
            color = color.copy(alpha = color.alpha * style.opacity),
            fontWeight = FontWeight(style.weight), letterSpacing = style.letterSpacing.sp,
            fontStyle = if (style.italic) FontStyle.Italic else FontStyle.Normal,
        ))
    }
}

/** 首块头像和续块占位共用宽度，头像本身的裁剪、大小和长按范围保持不变。 */
@Composable
internal fun avatarColumnWidth(message: ChatMessage, size: Dp): Dp {
    val target = if (message.sender == "user") AdornmentTarget.UserAvatar else AdornmentTarget.AiAvatar
    val labels = labels(message, target)
    if (labels.isEmpty()) return size
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(measurer, labels, density, size) {
        with(density) {
            val widest = labels.maxOf { measurer.measure(it.text, it.style, maxLines = 1, softWrap = false).size.width }
            maxOf(size, minOf(96.dp, widest.toDp()))
        }
    }
}

@Composable
internal fun AdornedAvatar(message: ChatMessage, content: @Composable () -> Unit) {
    val target = if (message.sender == "user") AdornmentTarget.UserAvatar else AdornmentTarget.AiAvatar
    MessageAnchor(message, target, content = content)
}

/** 先测量侧边标签，再把实际剩余宽度交还气泡原有的宽度、九宫格和玻璃布局。 */
@Composable
internal fun AdornedBubbleBox(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    content: @Composable BoxWithConstraintsScope.(Boolean) -> Unit,
) {
    val target = if (message.sender == "user") AdornmentTarget.UserMessage else AdornmentTarget.AiMessage
    if (LocalAdornmentStatus.current == null || messageTemplate()?.get(target).isNullOrEmpty()) {
        BoxWithConstraints(modifier) { content(false) }
        return
    }
    Box(modifier, contentAlignment = if (target.user) Alignment.TopEnd else Alignment.TopStart) {
        MessageAnchor(message, target) { BoxWithConstraints { content(true) } }
    }
}

private data class Measured(val node: MessageAdornment, val child: Placeable, val gap: Int) {
    val height get() = child.height + gap
    val width get() = child.width + gap
}

/** 各侧文字只占自己的槽位，局部偏移在槽内裁定，不可覆盖正文和头像。 */
@Composable
internal fun MessageAnchor(
    message: ChatMessage,
    target: AdornmentTarget,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (LocalAdornmentStatus.current == null || messageTemplate()?.get(target).isNullOrEmpty()) {
        content()
        return
    }
    val slice = LocalChatMessageSlice.current
    val first = target.avatar || slice?.firstFramed != false
    val last = target.avatar || slice?.lastFramed != false
    val labels = labels(message, target, first, last)
    Layout(
        modifier = modifier,
        content = {
            Box { content() }
            for (label in labels) key(label.node.id) {
                Box(Modifier.clipToBounds()) {
                    DisableSelection {
                        ThemeText(
                            text = label.text, style = label.style, color = label.style.color,
                            softWrap = false, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
    ) { children, constraints ->
        val max = constraints.maxWidth
        val limit = if (target.avatar) minOf(max, 96.dp.roundToPx()) else max
        // 同一侧的多个节点依次纵向排列；两侧同时使用也至少为气泡保留一半宽度。
        val budget = minOf(max / 4, 144.dp.roundToPx())
        val startSide = if (target.user) "innerSide" else "outerSide"
        val endSide = if (target.user) "outerSide" else "innerSide"
        val relaxed = constraints.copy(minWidth = 0, minHeight = 0)
        val measured = labels.mapIndexed { i, label ->
            val node = label.node
            val side = node.position == startSide || node.position == endSide
            val gap = minOf(node.gap.dp.roundToPx(), if (side) budget else Int.MAX_VALUE)
            val width = if (side) budget - gap else limit
            Measured(node, children[i + 1].measure(relaxed.copy(maxWidth = width)), gap)
        }
        val starts = measured.filter { it.node.position == startSide }
        val ends = measured.filter { it.node.position == endSide }
        val top = measured.filter { it.node.position == "top" }
        val bottom = measured.filter { it.node.position == "bottom" }
        val before = starts.maxOfOrNull { it.width } ?: 0
        val after = ends.maxOfOrNull { it.width } ?: 0
        val above = top.sumOf { it.height }
        val below = bottom.sumOf { it.height }
        val bodyWidth = if (constraints.hasBoundedWidth) max - before - after else max
        val body = children.first().measure(relaxed.copy(maxWidth = bodyWidth))
        val sideHeight = if (last) maxOf(starts.sumOf { it.child.height }, ends.sumOf { it.child.height }) else 0
        val centerHeight = maxOf(body.height, sideHeight)
        val centerWidth = maxOf(body.width, (top + bottom).maxOfOrNull { it.child.width } ?: 0)
        val width = constraints.constrainWidth(centerWidth + before + after)
        val fitsAbove = above + body.height <= constraints.maxHeight
        val topSpace = if (fitsAbove) above else 0
        val fitsSides = topSpace + centerHeight <= constraints.maxHeight
        val middle = if (fitsSides) centerHeight else body.height
        val fitsBelow = topSpace + middle + below <= constraints.maxHeight
        val height = constraints.constrainHeight(topSpace + middle + if (fitsBelow) below else 0)
        val room = width - before - after
        val anchor = before + when {
            target.avatar -> (room - body.width) / 2
            target.user -> room - body.width
            else -> 0
        }
        val dx = if (layoutDirection == LayoutDirection.Ltr) 1 else -1
        layout(width, height) {
            body.placeRelative(anchor, topSpace)
            fun placeHorizontal(items: List<Measured>, upper: Boolean) {
                var y = if (upper) 0 else topSpace + middle
                for ((node, child, gap) in items) {
                    val x = when (node.alignment) {
                        "start" -> anchor
                        "end" -> anchor + body.width - child.width
                        else -> anchor + (body.width - child.width) / 2
                    }
                    val shift = node.y.dp.roundToPx() + if (upper) 0 else gap
                    child.placeRelative((x + dx * node.x.dp.roundToPx()).coerceIn(0, (width - child.width).coerceAtLeast(0)),
                        y + shift.coerceIn(0, gap))
                    y += gap + child.height
                }
            }
            fun placeSide(items: List<Measured>, start: Boolean) {
                if (!last || !fitsSides) return
                val left = if (start) 0 else anchor + body.width
                val right = if (start) anchor else width
                var y = topSpace
                var remaining = items.sumOf { it.child.height }
                for ((node, child, gap) in items) {
                    val offset = when (node.alignment) {
                        "top" -> 0
                        "bottom" -> centerHeight - child.height
                        else -> (centerHeight - child.height) / 2
                    }
                    val x = if (start) right - child.width - gap else left + gap
                    y = (topSpace + offset + node.y.dp.roundToPx()).coerceIn(y, topSpace + centerHeight - remaining)
                    child.placeRelative((x + dx * node.x.dp.roundToPx()).coerceIn(left, right - child.width), y)
                    remaining -= child.height
                    y += child.height
                }
            }
            if (fitsAbove) placeHorizontal(top, true)
            if (fitsBelow) placeHorizontal(bottom, false)
            placeSide(starts, true)
            placeSide(ends, false)
        }
    }
}
