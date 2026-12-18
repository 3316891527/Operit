package com.ai.assistance.operit.core.tools.agent

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** 直接将指定虚拟屏缩放到小位图。不能改用主屏截图，也不经 PNG 编解码或上传。 */
internal suspend fun samplePhoneSurface(view: SurfaceView?): PhoneFrame? = withContext(Dispatchers.Main.immediate) {
    if (view == null || Build.VERSION.SDK_INT < 26 || !view.holder.surface.isValid) return@withContext null
    val bounds = view.holder.surfaceFrame
    val width = bounds.width()
    val height = bounds.height()
    if (width <= 0 || height <= 0) return@withContext null
    withTimeoutOrNull(220L) {
        suspendCancellableCoroutine { continuation ->
            val bitmap = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(view, bitmap, { status ->
                    // 超时后请求仍可能占用目标位图，只在回调里回收。
                    try {
                        if (continuation.isActive) {
                            val frame = if (status != PixelCopy.SUCCESS) null else {
                                val values = IntArray(32 * 24)
                                bitmap.getPixels(values, 0, 32, 0, 0, 32, 24)
                                for (i in values.indices) {
                                    val pixel = values[i]
                                    values[i] = (77 * ((pixel ushr 16) and 255) + 150 * ((pixel ushr 8) and 255) +
                                        29 * (pixel and 255)) ushr 8
                                }
                                PhoneFrame(width, height, values)
                            }
                            continuation.resume(frame)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }, Handler(Looper.getMainLooper()))
            } catch (_: IllegalArgumentException) {
                bitmap.recycle()
                continuation.resume(null)
            }
        }
    }
}

/** 从同一次采集提取全屏变化与触点细节。局部图长边不超过 576，不保留原位图。 */
internal fun sampleMainBitmap(bitmap: Bitmap, width: Int, height: Int, card: IntArray?): PhoneFrame {
    fun gray(columns: Int, rows: Int): IntArray {
        val small = Bitmap.createScaledBitmap(bitmap, columns, rows, true)
        try {
            val values = IntArray(columns * rows)
            small.getPixels(values, 0, columns, 0, 0, columns, rows)
            for (i in values.indices) {
                val x = (2 * (i % columns) + 1) * width / (2 * columns)
                val y = (2 * (i / columns) + 1) * height / (2 * rows)
                val pixel = values[i]
                values[i] = if (card != null && x in card[0] until card[2] && y in card[1] until card[3]) -1
                    else (77 * ((pixel ushr 16) and 255) + 150 * ((pixel ushr 8) and 255) + 29 * (pixel and 255)) ushr 8
            }
            return values
        } finally {
            if (small !== bitmap) small.recycle()
        }
    }
    val scale = minOf(1.0, 256.0 / minOf(width, height), 576.0 / maxOf(width, height))
    val columns = maxOf(1, (width * scale).toInt())
    val rows = maxOf(1, (height * scale).toInt())
    return PhoneFrame(width, height, gray(32, 24), PhoneTargetMap(columns, rows, gray(columns, rows)))
}
