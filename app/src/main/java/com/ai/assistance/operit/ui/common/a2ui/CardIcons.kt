package com.ai.assistance.operit.ui.common.a2ui

import com.ai.assistance.operit.core.chat.a2ui.protocol.CardIconIndex

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.icons.LucideIconData

/** One catalog for cards, Flow, inline icons and badges. Old names keep their original artwork. */
internal object CardIcons {
    private val cache = object : LinkedHashMap<String, ImageVector>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageVector>?) = size > 128
    }
    fun contains(name: String?) = CardIconIndex.contains(name)

    fun get(name: String?): ImageVector? {
        if (name == null) return null
        cardFlowIcons[name]?.let { return it }
        val key = name.removePrefix("lucide:")
        val encoded = LucideIconData.entries[key] ?: return null
        return synchronized(cache) {
            cache[key] ?: run {
                val paths = encoded.split('\t', limit = 3)
                val builder = ImageVector.Builder("lucide:$key", 24.dp, 24.dp, 24f, 24f)
                paths.take(2).forEachIndexed { index, group ->
                    group.split('|').filter(String::isNotBlank).forEach { path -> builder.addPath(
                        pathData = PathParser().parsePathString(path).toNodes(),
                        fill = if (index == 1) SolidColor(Color.Black) else null,
                        stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
                        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                    ) }
                }
                builder.build().also { cache[key] = it }
            }
        }
    }

    fun search(query: String, limit: Int, offset: Int) = CardIconIndex.search(query, limit, offset)
}
