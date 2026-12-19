package com.ai.assistance.operit.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned

/** 仅预览子树登记布局坐标，按命中时的实际位置定位，兼容滚动、缩放及 RTL。 */
internal class ThemePreviewTargets {
    var viewport: LayoutCoordinates? = null
    val items = mutableMapOf<Any, Pair<String, LayoutCoordinates>>()

    fun hit(point: Offset): String? {
        val root = viewport?.takeIf { it.isAttached } ?: return null
        return items.values.firstOrNull { (_, item) ->
            item.isAttached && root.localBoundingBoxOf(item).contains(point)
        }?.first
    }
}

internal val LocalPreviewTargets = compositionLocalOf<ThemePreviewTargets?> { null }

@Composable
internal fun Modifier.previewTarget(field: String): Modifier {
    val targets = LocalPreviewTargets.current ?: return this
    val token = remember(field) { Any() }
    DisposableEffect(targets, token) { onDispose { targets.items.remove(token) } }
    return onGloballyPositioned { targets.items[token] = field to it }
}
