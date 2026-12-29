package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.requiredSizeIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.isSpecified

// 两轴共用一个打包值。取另一轴用满时仍可表示的范围，常规尺寸保留原生测量，不截断可编码的长内容。
private const val LargestFinite = Constraints.Infinity - 1
private val AlwaysFits = Constraints.fitPrioritizingWidth(0, LargestFinite, 0, LargestFinite).maxHeight

internal enum class DslSizeMode { Preferred, Required, DefaultMin }

@Composable
internal fun Modifier.dslSize(
    width: Dp = Dp.Unspecified,
    height: Dp = Dp.Unspecified,
    mode: DslSizeMode = DslSizeMode.Preferred,
): Modifier = dslSizeIn(width, width, height, height, mode)

@Composable
internal fun Modifier.dslSizeIn(
    minWidth: Dp = Dp.Unspecified,
    maxWidth: Dp = Dp.Unspecified,
    minHeight: Dp = Dp.Unspecified,
    maxHeight: Dp = Dp.Unspecified,
    mode: DslSizeMode = DslSizeMode.Preferred,
): Modifier {
    val density = LocalDensity.current
    fun fits(value: Dp) = !value.isSpecified || with(density) { value.roundToPx() <= AlwaysFits }
    // 常规尺寸保留原生固有尺寸测量。SizeNode 会先打包脚本尺寸再取父约束，超大尺寸必须反过来。
    if (fits(minWidth) && fits(maxWidth) && fits(minHeight) && fits(maxHeight)) {
        return when (mode) {
            DslSizeMode.Preferred -> sizeIn(minWidth, minHeight, maxWidth, maxHeight)
            DslSizeMode.Required -> requiredSizeIn(minWidth, minHeight, maxWidth, maxHeight)
            DslSizeMode.DefaultMin -> defaultMinSize(minWidth, minHeight)
        }
    }
    val window = LocalWindowInfo.current
    return layout { measurable, parent ->
        val bounds = dslConstraints(parent, window.containerSize, minWidth, maxWidth, minHeight, maxHeight, mode)
        val child = measurable.measure(bounds)
        layout(child.width, child.height) { child.placeRelative(0, 0) }
    }
}

/** 先在像素域解析各轴。滚动方向没有上限时，只将无法编码的请求限制到窗口，不影响可表示的长列表。 */
internal fun Density.dslConstraints(
    parent: Constraints,
    window: IntSize,
    minWidth: Dp = Dp.Unspecified,
    maxWidth: Dp = Dp.Unspecified,
    minHeight: Dp = Dp.Unspecified,
    maxHeight: Dp = Dp.Unspecified,
    mode: DslSizeMode = DslSizeMode.Preferred,
): Constraints {
    fun axis(min: Dp, max: Dp, start: Int, end: Int): IntRange {
        val upper = if (max.isSpecified) max.roundToPx().coerceIn(0, LargestFinite) else Constraints.Infinity
        val lower = if (min.isSpecified) min.roundToPx().coerceIn(0, minOf(upper, LargestFinite)) else 0
        return when (mode) {
            DslSizeMode.Preferred -> lower.coerceIn(start, end)..upper.coerceIn(start, end)
            DslSizeMode.Required -> {
                val lo = if (min.isSpecified) lower else minOf(start, upper)
                val hi = if (max.isSpecified) upper else maxOf(end, lower)
                lo..hi
            }
            DslSizeMode.DefaultMin -> (if (start == 0) minOf(lower, end) else start)..end
        }
    }
    val w = axis(minWidth, maxWidth, parent.minWidth, parent.maxWidth)
    val h = axis(minHeight, maxHeight, parent.minHeight, parent.maxHeight)
    // 无限上限不占编码空间，实际占位的是最小值。单轴溢出不能挤掉另一轴的父约束。
    fun IntRange.encoded() = if (last == Constraints.Infinity) first else last
    val fit = Constraints.fitPrioritizingWidth(w.first, w.last, h.first, h.last)
    if (fit.minWidth == w.first && fit.maxWidth == w.last && fit.minHeight == h.first && fit.maxHeight == h.last) {
        return fit
    }
    fun IntRange.limit(parentMin: Int, parentMax: Int, extent: Int): IntRange {
        val parentExtent = if (parentMax == Constraints.Infinity) parentMin else parentMax
        if (encoded() <= maxOf(parentExtent, AlwaysFits)) return this
        val cap = maxOf(parentMin, minOf(extent, AlwaysFits))
        return minOf(first, cap)..(if (last == Constraints.Infinity) last else minOf(last, cap))
    }
    val width = w.limit(parent.minWidth, parent.maxWidth, window.width)
    val height = h.limit(parent.minHeight, parent.maxHeight, window.height)
    return Constraints(width.first, width.last, height.first, height.last)
}
