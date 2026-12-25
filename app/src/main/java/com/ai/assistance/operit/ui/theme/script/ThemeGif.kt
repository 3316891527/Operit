package com.ai.assistance.operit.ui.theme.script

import android.graphics.Bitmap as AndroidBitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import pl.droidsonroids.gif.GifDrawable
import pl.droidsonroids.gif.GifError
import pl.droidsonroids.gif.transforms.Transform

/** 一个素材一份解码缓冲。库在后台按 GIF 帧延时解码，主线程只通知读取帧号的绘制节点。 */
internal class ThemeGif(bytes: ByteArray, pixels: Long) : ThemeScriptImage, Drawable.Callback {
    private val drawable = GifDrawable(bytes)
    val width = drawable.intrinsicWidth
    val height = drawable.intrinsicHeight
    val frameCount = drawable.numberOfFrames
    val isPlaying: Boolean get() = drawable.isRunning
    var revision by mutableIntStateOf(0)
        private set
    private var readers = 0
    private val handler = Handler(Looper.getMainLooper())
    private val destination = RectF()
    private val layerPaint = Paint()
    private var tileScale: Float? = null

    init {
        drawable.stop()
        if (drawable.error != GifError.NO_ERROR || width.toLong() * height != pixels || frameCount < 1) {
            drawable.recycle()
            throw IllegalArgumentException("Invalid theme GIF frame")
        }
        // 直接绘制库持有的当前帧；平铺用一个着色器，不按小图数量重复解码或复制。
        drawable.setTransform(object : Transform {
            override fun onBoundsChange(bounds: Rect) = Unit
            override fun onDraw(canvas: Canvas, paint: Paint, buffer: AndroidBitmap) {
                val scale = tileScale
                if (scale == null) {
                    canvas.drawBitmap(buffer, null, destination, layerPaint)
                } else {
                    layerPaint.shader = BitmapShader(buffer, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                        setLocalMatrix(Matrix().apply {
                            setScale(scale, scale)
                            postTranslate(destination.left, destination.top)
                        })
                    }
                    canvas.drawRect(destination, layerPaint)
                }
            }
        })
    }

    fun draw(canvas: Canvas, rect: RectF, paint: Paint, tileDensity: Float? = null) {
        // 在绘制阶段读取，避免帧变化触发整个编辑器重组。
        revision
        destination.set(rect)
        layerPaint.set(paint)
        tileScale = tileDensity
        drawable.draw(canvas)
    }

    /** 取色时冻结当前帧，取样和手指下的图片使用同一份像素。 */
    fun sample(): AndroidBitmap = drawable.currentFrame

    private var fixed = false

    /** 仅合成样例使用独立的解码器，按指定时间定帧，不参与实时播放。 */
    fun freezeAt(timeMs: Int) {
        check(readers == 0)
        fixed = true
        drawable.stop()
        val time = timeMs % maxOf(1, drawable.duration)
        drawable.seekToPositionAndGet(time).recycle()
        require(drawable.error == GifError.NO_ERROR)
        revision++
    }

    fun acquire() {
        readers++
        if (!fixed && readers == 1 && frameCount > 1) {
            drawable.callback = this
            drawable.start()
        }
    }

    fun release() {
        check(readers > 0)
        readers--
        if (readers == 0) {
            drawable.stop()
            drawable.callback = null
            handler.removeCallbacksAndMessages(null)
        }
    }

    override fun invalidateDrawable(who: Drawable) { revision++ }
    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
        handler.postAtTime(what, `when`)
    }
    override fun unscheduleDrawable(who: Drawable, what: Runnable) { handler.removeCallbacks(what) }
}

/** 图层、图标和缩略图可以同时引用同一素材。最后一个可见引用离开或宿主退到后台才暂停。 */
@Composable
internal fun Modifier.playThemeGifs(images: List<ThemeGif>): Modifier {
    if (images.isEmpty()) return this
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var visible by remember { mutableStateOf(false) }
    if (visible) DisposableEffect(lifecycle, images) {
        var playing = false
        fun update(active: Boolean) {
            if (playing == active) return
            playing = active
            images.forEach { if (active) it.acquire() else it.release() }
        }
        val observer = LifecycleEventObserver { _, _ ->
            update(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            update(false)
        }
    }
    return onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }
}
