package com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.ai.assistance.operit.ui.components.slider.WorkbenchRangeSlider
import com.ai.assistance.operit.ui.components.slider.WorkbenchSlider
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.InlineEditor
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.LocalEditBlock
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.LocalSliderEditor

// 只旁听原滑杆的指针流，不消耗事件。父列表接管、系统取消或控件离屏都要结束手势。
private fun Modifier.observeThemeSlider(editor: InlineEditor?, bounds: Array<Rect>): Modifier {
    if (editor == null) return this
    return onGloballyPositioned { bounds[0] = it.boundsInWindow() }.pointerInput(editor, bounds) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
            } finally {
                editor.finish(bounds)
            }
        }
    }
}

/** 主题与记忆共享轨道外观，原有调用和交互源保持一致。 */
@Composable
internal fun ThemeWorkbenchSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val editor = LocalSliderEditor.current
    val block = LocalEditBlock.current
    val bounds = remember { arrayOf(Rect.Zero) }
    DisposableEffect(editor, bounds) { onDispose { editor?.finish(bounds) } }
    WorkbenchSlider(
        value,
        { next ->
            editor?.change(bounds, block, bounds[0])
            onValueChange(next)
        },
        modifier.observeThemeSlider(editor, bounds),
        enabled, valueRange, steps,
        {
            onValueChangeFinished?.invoke()
            editor?.finish(bounds)
        },
        interactionSource,
    )
}

@Composable
internal fun ThemeWorkbenchRangeSlider(
    value: ClosedFloatingPointRange<Float>,
    onValueChange: (ClosedFloatingPointRange<Float>) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val editor = LocalSliderEditor.current
    val block = LocalEditBlock.current
    val bounds = remember { arrayOf(Rect.Zero) }
    DisposableEffect(editor, bounds) { onDispose { editor?.finish(bounds) } }
    WorkbenchRangeSlider(
        value,
        { next ->
            editor?.change(bounds, block, bounds[0])
            onValueChange(next)
        },
        modifier.observeThemeSlider(editor, bounds),
        enabled, valueRange, steps,
        {
            onValueChangeFinished?.invoke()
            editor?.finish(bounds)
        },
    )
}
