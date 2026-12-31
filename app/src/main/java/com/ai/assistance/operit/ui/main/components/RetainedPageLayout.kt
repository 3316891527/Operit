package com.ai.assistance.operit.ui.main.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout

/** 当前页和出场页照常布局。隐藏页只保留组合，不用前台键盘的中间高度反复测量内容。 */
internal fun Modifier.retainedPageLayout(visible: Boolean): Modifier = layout { measurable, constraints ->
    if (visible) {
        val page = measurable.measure(constraints)
        layout(page.width, page.height) { page.placeRelative(0, 0) }
    } else {
        layout(constraints.minWidth, constraints.minHeight) {}
    }
}
