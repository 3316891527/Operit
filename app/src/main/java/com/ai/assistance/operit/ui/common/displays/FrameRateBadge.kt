package com.ai.assistance.operit.ui.common.displays

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/** 只挂在自有窗口的绘制层，不参与页面测量、点击命中、焦点或输入法避让。 */
internal class FrameRateBadge(private val host: View) : Drawable(), View.OnLayoutChangeListener {
    private val density = host.resources.displayMetrics.density
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12f * density
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC141414.toInt() }
    private val lineHeight = ceil(text.fontSpacing)
    private val baseline = 4 * density - text.ascent()
    private var primary = ""
    private var secondary = ""
    private var primaryColor = Color.WHITE
    private var widthPx = 0
    private var heightPx = 0

    fun publish(fps: Int, hz: Float, detailed: Boolean, stats: WindowFrameStats?) {
        val color = when (frameBand(fps, hz)) {
            FrameBand.NORMAL -> 0xFF81E59C.toInt()
            FrameBand.SLOW -> 0xFFFFC361.toInt()
            FrameBand.CRITICAL -> 0xFFFF8585.toInt()
            FrameBand.UNKNOWN -> Color.WHITE
        }
        val first = if (detailed && hz.isFinite() && hz > 0f) "$fps FPS · ${hz.roundToInt()} Hz" else "$fps FPS"
        val second = if (detailed && stats != null) {
            String.format(Locale.ROOT, "P95 %.1f ms · %d/%d", stats.p95Nanos / 1e6, stats.late, stats.measured)
        } else ""
        val changed = first != primary || second != secondary
        if (changed) {
            primary = first
            secondary = second
            widthPx = ceil(maxOf(text.measureText(primary), text.measureText(secondary)) + 16 * density).toInt()
            heightPx = ceil(lineHeight * (if (secondary.isEmpty()) 1 else 2) + 8 * density).toInt()
        }
        // 系统栏可能独立显隐；每次发布检查安全边界，读数和位置都不变时不重绘。
        val moved = position()
        if (!changed && !moved && color == primaryColor) return
        primaryColor = color
        invalidateSelf()
    }

    private fun position(): Boolean {
        if (primary.isEmpty() || host.width == 0 || host.height == 0) return false
        val bars = ViewCompat.getRootWindowInsets(host)?.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val right = host.width - (bars?.right ?: 0) - (16 * density).roundToInt()
        val safeTop = bars?.top ?: 0
        val top = (safeTop + (80 * density).roundToInt())
            .coerceAtMost(host.height - (bars?.bottom ?: 0) - heightPx)
            .coerceAtLeast(safeTop)
        val left = (right - widthPx).coerceAtLeast(bars?.left ?: 0)
        if (bounds.left == left && bounds.top == top && bounds.width() == widthPx && bounds.height() == heightPx) return false
        setBounds(left, top, left + widthPx, top + heightPx)
        return true
    }

    override fun onLayoutChange(view: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
        if ((r - l != or - ol || b - t != ob - ot) && position()) invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val left = bounds.left.toFloat()
        val top = bounds.top.toFloat()
        canvas.drawRoundRect(left, top, bounds.right.toFloat(), bounds.bottom.toFloat(), 4 * density, 4 * density, background)
        text.color = primaryColor
        canvas.drawText(primary, left + 8 * density, top + baseline, text)
        if (secondary.isNotEmpty()) {
            text.color = Color.WHITE
            canvas.drawText(secondary, left + 8 * density, top + baseline + lineHeight, text)
        }
    }

    override fun setAlpha(alpha: Int) { background.alpha = alpha; text.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { background.colorFilter = filter; text.colorFilter = filter; invalidateSelf() }
    @Deprecated("仅满足旧版 Drawable 接口")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
