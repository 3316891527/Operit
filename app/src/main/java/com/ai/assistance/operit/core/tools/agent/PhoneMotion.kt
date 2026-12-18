package com.ai.assistance.operit.core.tools.agent

import kotlin.math.abs

/** 本轮本地灰度图，负值表示不可复核的浮窗区域。只保存缩小后的像素，不入图片池。 */
internal class PhoneTargetMap(val columns: Int, val rows: Int, private val gray: IntArray) {
    init { require(columns > 0 && rows > 0 && gray.size == columns * rows) }

    private fun comparable(other: PhoneTargetMap) = columns == other.columns && rows == other.rows

    // 同一条明暗边界必须仍在原位。单色背景或两张空白帧不能作为图标、布局存在的证据。
    private fun edge(other: PhoneTargetMap, i: Int, j: Int): Boolean {
        if (gray[i] < 0 || gray[j] < 0 || other.gray[i] < 0 || other.gray[j] < 0) return false
        val delta = gray[i] - gray[j]
        return abs(delta) >= 32 && abs(delta - (other.gray[i] - other.gray[j])) < 24 &&
            abs(gray[i] - other.gray[i]) < 24 && abs(gray[j] - other.gray[j]) < 24
    }

    // 透明前景不要求背景同色，但固定笔画必须足够亮或暗，且位置和对比方向相同。
    private fun landmark(other: PhoneTargetMap, i: Int, j: Int): Boolean {
        if (edge(other, i, j)) return true
        val fixed = gray[i] !in 24..231 && abs(gray[i] - other.gray[i]) <= 6 ||
            gray[j] !in 24..231 && abs(gray[j] - other.gray[j]) <= 6
        return fixed && contour(other, i, j)
    }

    /** 至少两块相隔的内部区域保留细节。避开系统状态栏、底部导航条和侧边框。 */
    fun sharesLayout(other: PhoneTargetMap): Boolean {
        if (!comparable(other) || minOf(columns, rows) < 32) return false
        var zones = 0
        for (row in 0 until 4) for (col in 0 until 4) {
            val left = (col * 7 + 2) * columns / 32
            val top = (row * 7 + 2) * rows / 32
            val right = ((col + 1) * 7 + 2) * columns / 32
            val bottom = ((row + 1) * 7 + 2) * rows / 32
            // 聚集在同一小块的稳定边界才算地标，不能把视频噪声里偶然重合的零散像素相加。
            scan@ for (ty in top until bottom - 1 step 8) for (tx in left until right - 1 step 8) {
                var count = 0
                var candidates = 0
                for (y in ty until minOf(ty + 8, bottom - 1)) for (x in tx until minOf(tx + 8, right - 1)) {
                    val i = y * columns + x
                    for (axis in 0..1) {
                        val j = i + if (axis == 0) 1 else columns
                        if (gray[i] < 0 || gray[j] < 0 || other.gray[i] < 0 || other.gray[j] < 0) continue
                        if (abs(gray[i] - gray[j]) < 32 && abs(other.gray[i] - other.gray[j]) < 32) continue
                        candidates++
                        if (landmark(other, i, j)) count++
                    }
                }
                // 既要有足够多的匹配边，又要覆盖该小块中的主要轮廓；随机纹理不应靠数量取胜。
                if (count < 12 || count * 2 < candidates) continue
                for (k in 0 until 16) if (zones and (1 shl k) != 0 &&
                    (abs(k % 4 - col) >= 2 || abs(k / 4 - row) >= 2)) return true
                zones = zones or (1 shl (row * 4 + col))
                break@scan
            }
        }
        return false
    }

    // 视频会透过镂空按钮。轮廓的一侧须保留原亮度，且另一侧仍有同方向的反差。
    private fun contour(other: PhoneTargetMap, i: Int, j: Int): Boolean {
        val before = gray[i] - gray[j]
        val after = other.gray[i] - other.gray[j]
        return abs(before) >= 40 && abs(after) >= 40 && before * after > 0 &&
            (abs(gray[i] - other.gray[i]) < 16 || abs(gray[j] - other.gray[j]) < 16)
    }

    /** 实底目标检查触点及邻域。镂空目标必须在触点四周保留相同轮廓，单条边或空白不算。 */
    fun matches(other: PhoneTargetMap, frame: PhoneFrame, x: Int, y: Int, coordinate: Boolean, moving: Boolean): Boolean {
        if (!comparable(other) || x !in 0 until frame.width || y !in 0 until frame.height) return false
        val cx = (x.toLong() * columns / frame.width).toInt()
        val cy = (y.toLong() * rows / frame.height).toInt()
        val radius = maxOf(3, minOf(columns, rows) / 48)
        val left = maxOf(0, cx - radius)
        val top = maxOf(0, cy - radius)
        val right = minOf(columns - 1, cx + radius)
        val bottom = minOf(rows - 1, cy + radius)
        val area = (right - left + 1) * (bottom - top + 1)
        var edges = 0
        var changed = 0
        var centerChanged = false
        var quadrants = 0
        var contours = 0
        var boundaries = 0
        for (py in top..bottom) for (px in left..right) {
            val i = py * columns + px
            if (gray[i] < 0 || other.gray[i] < 0) return false
            if (abs(gray[i] - other.gray[i]) >= 24) {
                if (abs(cx - px) <= 1 && abs(cy - py) <= 1) centerChanged = true
                changed++
            }
            if (!moving) continue
            if (px < right && edge(other, i, i + 1) || py < bottom && edge(other, i, i + columns)) edges++
            for (axis in 0..1) {
                if (axis == 0 && px == right || axis == 1 && py == bottom) continue
                val j = if (axis == 0) i + 1 else i + columns
                if (abs(gray[i] - gray[j]) < 40 && abs(other.gray[i] - other.gray[j]) < 40) continue
                boundaries++
                if (contour(other, i, j)) {
                    contours++
                    val quadrant = (if (px < cx) 0 else 1) + (if (py < cy) 0 else 2)
                    quadrants = quadrants or (1 shl quadrant)
                }
            }
        }
        val solid = !centerChanged && changed * 10 <= area && (!moving || !coordinate || edges >= 5)
        val outline = moving && quadrants == 15 && contours >= 12 && contours * 5 >= boundaries * 4
        return solid || outline
    }
}

internal fun PhoneFrame.sharesLayout(other: PhoneFrame): Boolean =
    width == other.width && height == other.height && targets != null && other.targets != null &&
        targets.sharesLayout(other.targets)

/** 两段变化必须在同一批采样位置持续出现。只切一次页面，即使工具栏没变也不能据此放行。 */
internal fun PhoneFrame.hasOngoingMotion(middle: PhoneFrame, last: PhoneFrame): Boolean {
    if (luma.size != middle.luma.size || luma.size != last.luma.size ||
        !sharesLayout(middle) || !sharesLayout(last)) return false
    var moving = 0
    var touched = 0
    for (i in luma.indices) {
        val a = luma[i]
        val b = middle.luma[i]
        val c = last.luma[i]
        if (a < 0 || b < 0 || c < 0) continue
        val first = abs(a - b) >= 24
        val second = abs(b - c) >= 24
        if (first || second) touched++
        if (first && second) moving++
    }
    return moving > luma.size / 100 && moving * 4 >= touched
}

internal fun PhoneFrame.isBlankFrame(): Boolean {
    val first = luma.firstOrNull { it >= 0 } ?: return true
    return luma.all { it < 0 || abs(it - first) < 4 }
}
