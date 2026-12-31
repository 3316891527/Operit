package com.ai.assistance.operit.ui.features.conversation.workspace.editor.motion

import kotlin.math.min

/** 返回有方向的像素速度。小视口内上下触发区互不重叠，中部保留普通选字区域。 */
internal fun selectionEdgeSpeed(y: Float, top: Float, bottom: Float, density: Float): Float {
    val band = min(48f * density, (bottom - top) / 3f)
    if (band <= 0f) return 0f
    val depth = when {
        y < top + band -> ((top + band - y) / band).coerceAtMost(1f)
        y > bottom - band -> ((y - bottom + band) / band).coerceAtMost(1f)
        else -> return 0f
    }
    val speed = density * (64f + 836f * depth * depth)
    return if (y < top + band) -speed else speed
}
