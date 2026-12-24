package com.ai.assistance.operit.ui.common.a2ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

@Composable
internal fun CardChoiceLabel(title: String) {
    if (title.isNotBlank()) Text(
        title, style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 交互和读屏只挂在整行，图形不再成为第二个点击目标。 */
@Composable
internal fun CardChoiceRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    role: Role,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit,
) {
    val row = modifier.fillMaxWidth().heightIn(min = 48.dp).clip(CardControlShape)
    val interaction = if (role == Role.RadioButton) {
        row.selectable(selected = checked, enabled = enabled, role = role) { onChange(true) }
    } else {
        row.toggleable(value = checked, enabled = enabled, role = role, onValueChange = onChange)
    }
    Row(
        modifier = interaction.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        val ink = MaterialTheme.colorScheme.onSurface
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        if (role != Role.Switch) {
            val mark = getResolvedContrastingTextColor(ink)
            Canvas(Modifier.size(18.dp).alpha(if (enabled) 1f else .38f)) {
                val unit = size.minDimension / 18f
                if (!checked) {
                    val stroke = 1.5f * unit
                    drawCircle(muted, radius = (size.minDimension - stroke) / 2f, style = Stroke(stroke))
                } else {
                    drawCircle(ink)
                    if (role == Role.RadioButton) {
                        drawCircle(mark, radius = 3.5f * unit)
                    } else {
                        val corner = Offset(7.5f, 12.3f) * unit
                        drawLine(mark, Offset(4.5f, 9.2f) * unit, corner, 1.9f * unit, StrokeCap.Round)
                        drawLine(mark, corner, Offset(13.6f, 6.1f) * unit, 1.9f * unit, StrokeCap.Round)
                    }
                }
            }
        }
        Text(
            title, Modifier.weight(1f).padding(vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) ink else ink.copy(alpha = .38f),
        )
        if (role == Role.Switch) Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

/** 分段绑定选项值、标签页绑定子组件 ID；这里只负责展示和返回索引。 */
@Composable
internal fun CardPillStrip(
    labels: List<String>,
    selected: Int,
    enabled: Boolean,
    role: Role,
    onSelect: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val backdrop = LocalA2uiBackdrop.current
    val ground = if (backdrop.isSpecified) backdrop else colors.surface
    val fill = colors.onSurface.copy(alpha = .08f).compositeOver(ground)
    val activeInk = remember(colors.onSurface, fill) { ensureReadableOn(colors.onSurface, fill, 4.5) }
    val style = MaterialTheme.typography.bodyMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 按选中态字重测量，切换时不因粗细变化重新分配宽度。
        val viewport = constraints.maxWidth
        val slots = remember(labels, style, measurer, density, viewport) {
            with(density) {
                val bold = style.copy(fontWeight = FontWeight.SemiBold)
                val widths = labels.map { text ->
                    val measured = measurer.measure(text, style = bold, maxLines = 1, softWrap = false)
                    maxOf(48.dp.roundToPx(), measured.size.width + 24.dp.roundToPx())
                }
                val gap = 3.dp.roundToPx()
                val available = if (constraints.hasBoundedWidth) viewport else widths.sum() + gap * (labels.size - 1)
                cardPillSlots(widths, available, gap)
            }
        }
        if (slots.isEmpty()) return@BoxWithConstraints
        val current = slots.getOrNull(selected)
        val overflow = slots.last().end > viewport
        // 只滚动当前选择条，不调用会把外层聊天列表也带走的整树定位。
        if (overflow && current != null) {
            LaunchedEffect(current, viewport, scroll.maxValue) {
                val next = current.revealOffset(scroll.value, viewport)
                if (next != scroll.value) scroll.scrollTo(next)
            }
        }
        val indicator = if (current == null) Modifier else {
            val start = animateFloatAsState(current.start.toFloat(), tween(180), label = "card-pill-start")
            val width = animateFloatAsState(current.width.toFloat(), tween(180), label = "card-pill-width")
            Modifier.drawBehind {
                val inset = 7.dp.toPx()
                val height = (size.height - 2f * inset).coerceAtLeast(0f)
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - start.value - width.value else start.value
                drawRoundRect(fill, Offset(x, inset), Size(width.value, height), CornerRadius(height / 2f))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup().alpha(if (enabled) 1f else .38f)
                .then(if (overflow) Modifier.horizontalScroll(scroll) else Modifier).then(indicator),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            labels.forEachIndexed { index, label ->
                val active = selected == index
                Box(
                    Modifier.width(with(density) { slots[index].width.toDp() }).heightIn(min = 48.dp)
                        .clip(CircleShape).selectable(active, enabled = enabled, role = role) { onSelect(index) }
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label, style = style, textAlign = TextAlign.Center,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) activeInk else colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
