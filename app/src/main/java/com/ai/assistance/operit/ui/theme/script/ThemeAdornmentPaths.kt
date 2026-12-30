package com.ai.assistance.operit.ui.theme.script

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.PathParser
import com.ai.assistance.operit.data.theme.script.AdornmentGraphic
import com.ai.assistance.operit.data.theme.script.ThemeMessageAdornments
import com.ai.assistance.operit.data.theme.script.walk

/** 同一主题会话按路径内容去重。绘制只变换画布，不修改共享的路径。 */
internal fun ThemeMessageAdornments.preparePaths(): Map<String, Path> = buildMap {
    for (node in nodes) node.content.walk { item ->
        if (item is AdornmentGraphic) item.path?.let { path ->
            getOrPut(path.data) { PathParser().parsePathString(path.data).toPath() }
        }
    }
}
