package com.ai.assistance.operit.ui.components.slider

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned

/** 页面按需观察一次连续调节；通用滑条不依赖具体编辑器和预览模型。 */
internal class SliderGestureObserver(
    val onChange: (Any, Rect) -> Unit,
    val onFinish: (Any) -> Unit,
)

internal val LocalSliderGestureObserver = staticCompositionLocalOf<SliderGestureObserver?> { null }

internal class WorkbenchSliderGesture(private val observer: SliderGestureObserver) {
    var bounds = Rect.Zero
    fun <T> changing(callback: (T) -> Unit): (T) -> Unit = { value ->
        observer.onChange(this, bounds)
        callback(value)
    }

    fun finishing(callback: (() -> Unit)?): () -> Unit = {
        try {
            callback?.invoke()
        } finally {
            finish()
        }
    }

    fun finish() = observer.onFinish(this)
}

@Composable
internal fun rememberSliderGesture(): WorkbenchSliderGesture? {
    val observer = LocalSliderGestureObserver.current ?: return null
    val gesture = remember(observer) { WorkbenchSliderGesture(observer) }
    DisposableEffect(gesture) { onDispose { gesture.finish() } }
    return gesture
}

// 只旁听，不消耗触摸事件。父列表接管、系统取消或控件离屏时也要结束手势。
internal fun Modifier.observeSliderGesture(gesture: WorkbenchSliderGesture?): Modifier {
    if (gesture == null) return this
    return onGloballyPositioned { gesture.bounds = it.boundsInWindow() }.pointerInput(gesture) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
            } finally {
                gesture.finish()
            }
        }
    }
}
