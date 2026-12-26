package com.ai.assistance.operit.ui.common.image

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged

/** 一次多指操作即使缩回适配比例，也必须等全部手指离开后才能翻页。 */
@Stable
internal class ImagePageGestures {
    var transform by mutableStateOf(ImagePreviewTransform())
        private set
    var transforming by mutableStateOf(false)
    val zoomed: Boolean get() = transform.scale > 1f
    fun reset() { transform = ImagePreviewTransform() }
    fun change(scale: Float, focus: Offset, pan: Offset, viewport: Size, image: Size) {
        if (!image.isSpecified || image.width <= 0f || image.height <= 0f ||
            viewport.width <= 0f || viewport.height <= 0f || !focus.isSpecified) return
        transform = transformImagePreview(transform, scale, focus, pan, viewport, image)
    }
}

/** 仅共享手势和翻页。文件解析、解码器、权限与操作区由各自的宿主提供。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ImagePages(
    pager: PagerState,
    pageKey: (Int) -> String,
    content: @Composable (Int, ImagePageGestures) -> Unit,
) {
    val current = pager.currentPage.coerceIn(0, pager.pageCount - 1)
    val active = remember(current, pageKey(current)) { ImagePageGestures() }
    HorizontalPager(
        state = pager,
        modifier = Modifier.fillMaxSize(),
        key = pageKey,
        userScrollEnabled = pager.pageCount > 1 && !active.zoomed && !active.transforming,
    ) { page ->
        val idle = remember { ImagePageGestures() }
        content(page, if (page == current) active else idle)
    }
}

@Composable
internal fun ZoomableImageViewport(
    gestures: ImagePageGestures,
    image: Size,
    doubleTapScale: Float = 3f,
    content: @Composable (Modifier) -> Unit,
) {
    var viewport by remember { mutableStateOf(Size.Zero) }
    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged {
            viewport = Size(it.width.toFloat(), it.height.toFloat())
            gestures.reset()
        }.pointerInput(gestures, viewport, image) {
            detectTapGestures(onDoubleTap = { point ->
                if (gestures.zoomed) gestures.reset()
                else gestures.change(doubleTapScale, point, Offset.Zero, viewport, image)
            })
        }.pointerInput(gestures, viewport, image) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var captured = gestures.zoomed
                try {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val count = event.changes.count { it.pressed }
                        if (count > 1) {
                            captured = true
                            gestures.transforming = true
                        }
                        if (captured) {
                            if (count > 0) gestures.change(
                                gestures.transform.scale * event.calculateZoom(),
                                event.calculateCentroid(useCurrent = true), event.calculatePan(), viewport, image,
                            )
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                } finally {
                    gestures.transforming = false
                }
            }
        },
    ) {
        content(Modifier.fillMaxSize().graphicsLayer {
            val transform = gestures.transform
            scaleX = transform.scale
            scaleY = transform.scale
            translationX = transform.offset.x
            translationY = transform.offset.y
        })
    }
}
