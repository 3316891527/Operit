package com.ai.assistance.operit.ui.theme.script

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import com.ai.assistance.operit.core.theme.studio.ThemeViewportReads
import com.ai.assistance.operit.data.theme.script.ThemeScriptViewport

/** 先测宿主边界，再执行主题。内容测量和主题输出不能成为环境输入。 */
@Composable
internal fun ThemeScriptViewportBox(
    modifier: Modifier = Modifier,
    insets: WindowInsets = WindowInsets(0, 0, 0, 0),
    content: @Composable (ThemeScriptViewport) -> Unit,
) {
    ThemeScriptViewportSource(modifier, insets) { readViewport -> content(readViewport(ThemeViewportReads.All)) }
}

/** 主窗口在脚本的快照流中读取安全区，不让 IME 的中间高度使整个主题根重组。 */
@Composable
internal fun ThemeScriptViewportSource(
    modifier: Modifier,
    insets: WindowInsets,
    content: @Composable (ThemeViewportReader) -> Unit,
) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    BoxWithConstraints(modifier, propagateMinConstraints = true) {
        require(constraints.hasBoundedWidth && constraints.hasBoundedHeight) { "Theme viewport requires a bounded host container" }
        val hostWidth = constraints.maxWidth
        val hostHeight = constraints.maxHeight
        val readViewport = remember(hostWidth, hostHeight, insets, density, direction) {
            { fields: ThemeViewportReads ->
                // 部分快照只供变更比较，不传入脚本。未订阅的轴不读取对应安全区。
                val width = if (fields.needsWidth) {
                    (hostWidth - insets.getLeft(density, direction) - insets.getRight(density, direction)).coerceAtLeast(0)
                } else 0
                val height = if (fields.needsHeight) {
                    (hostHeight - insets.getTop(density) - insets.getBottom(density)).coerceAtLeast(0)
                } else 0
                ThemeScriptViewport.fromPixels(width, height, density.density, density.fontScale)
            }
        }
        content(readViewport)
    }
}
