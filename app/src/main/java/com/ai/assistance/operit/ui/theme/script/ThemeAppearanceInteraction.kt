package com.ai.assistance.operit.ui.theme.script

import com.ai.assistance.operit.ui.theme.script.text.LocalThemeTextStroke
import com.ai.assistance.operit.ui.theme.script.text.themeTextStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.UiComposable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import com.ai.assistance.operit.data.theme.script.ThemeScriptSurface
import com.ai.assistance.operit.data.theme.script.forState

/** 同一原生部件的颜色、正文和装饰必须读取同一个交互状态。 */
internal val LocalThemeSurfaceStates = compositionLocalOf<Map<String, String>> { emptyMap() }
internal val LocalThemeHandledOpacity = compositionLocalOf<Set<String>> { emptySet() }

internal fun themeStateName(pressed: Boolean, focused: Boolean, selected: Boolean, enabled: Boolean, error: Boolean): String = when {
    !enabled -> "disabled"
    error -> "error"
    pressed -> "pressed"
    focused -> "focused"
    selected -> "selected"
    else -> "default"
}

/** 按压和焦点还会影响选中态等优先级；有状态或条件图层时保留完整交互。 */
internal fun ThemeScriptSurface.observesInput(): Boolean =
    states.isNotEmpty() || transition != null || layers.any { it.state != "always" }

@Composable
@UiComposable
internal fun ThemeInteractionScope(
    id: String,
    interactionSource: MutableInteractionSource?,
    enabled: Boolean,
    selected: Boolean = false,
    content: @Composable @UiComposable (MutableInteractionSource) -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    // 原生按钮仍持有同一个事件源；静态外观无需再开两个收集任务。
    val tracking = baseThemeSurface(id)?.observesInput() == true
    val pressed = tracking && source.collectIsPressedAsState().value
    val focused = tracking && source.collectIsFocusedAsState().value
    val state = LocalThemeSurfaceStates.current[id] ?: themeStateName(pressed, focused, selected = selected, enabled = enabled, error = false)
    CompositionLocalProvider(
        LocalThemeSurfaceStates provides (LocalThemeSurfaceStates.current + (id to state)),
        LocalThemeHandledOpacity provides (LocalThemeHandledOpacity.current + id),
    ) {
        ThemeSurfaceVisualScope(id) {
            CompositionLocalProvider(LocalThemeTextStroke provides themeTextStroke(id)) { content(source) }
        }
    }
}

@Composable
internal fun resolvedThemeSurface(id: String, base: ThemeScriptSurface): ThemeScriptSurface =
    base.forState(LocalThemeSurfaceStates.current[id] ?: "default")

/** 显式选中状态在读取原生容器配色之前建立，正文和装饰使用同一个值。 */
@Composable
@UiComposable
internal fun ThemeSurfaceStateScope(id: String, selected: Boolean, handlesOpacity: Boolean = false, content: @Composable @UiComposable () -> Unit) {
    val states = LocalThemeSurfaceStates.current
    val active = states[id] ?: themeStateName(pressed = false, focused = false, selected = selected, enabled = true, error = false)
    val handled = LocalThemeHandledOpacity.current
    CompositionLocalProvider(
        LocalThemeSurfaceStates provides (states + (id to active)),
        LocalThemeHandledOpacity provides (if (handlesOpacity) handled + id else handled),
    ) {
        ThemeSurfaceVisualScope(id) {
            CompositionLocalProvider(LocalThemeTextStroke provides themeTextStroke(id), content = content)
        }
    }
}
