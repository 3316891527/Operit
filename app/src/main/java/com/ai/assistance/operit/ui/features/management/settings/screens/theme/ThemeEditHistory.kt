package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import com.ai.assistance.operit.data.preferences.ThemeDraftMerge
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.layout.ChatLayoutSettings
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.layout.ThemeLayoutField
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 只保留不可变参数和文件地址；草稿、布局和全局名字在同一步中恢复。 */
internal data class ThemeEditFrame(
    val theme: ThemePreferenceValues,
    val name: String,
    val layout: ChatLayoutSettings,
    val reset: Boolean = false,
)

internal data class ThemeSteps(val frames: List<ThemeEditFrame>, val index: Int) {
    val current get() = frames[index]
    val canUndo get() = index > 0
    val canRedo get() = index < frames.lastIndex
}

internal class ThemeEditHistory(initial: ThemeEditFrame) {
    private val state = MutableStateFlow(ThemeSteps(listOf(initial), 0))
    val steps = state.asStateFlow()
    private var gesture: Any? = null
    private var start: ThemeSteps? = null
    private var submitted: ThemeEditFrame? = null

    fun beginSave() {
        end()
        submitted = state.value.current
    }

    fun cancelSave() {
        submitted = null
    }

    // 第一个已落盘阶段只移除提交点之前的记录。保存中新增的记录和手势起点一起合并，
    // 这样撤销不会把同一时间由其他入口写入的字段改回去。
    fun advance(transform: (ThemeEditFrame) -> ThemeEditFrame) {
        val pivot = submitted
        fun rebase(steps: ThemeSteps): ThemeSteps {
            val first = if (pivot == null) 0 else steps.frames.indexOfFirst { it === pivot }.coerceAtLeast(0)
            val frames = steps.frames.subList(first, steps.index + 1).map(transform)
            return ThemeSteps(frames, frames.lastIndex)
        }
        start = start?.let(::rebase)
        state.value = rebase(state.value)
        submitted = null
    }

    fun confirmTheme(submission: ThemePreferenceValues, saved: ThemePreferenceValues) {
        val pivot = submitted
        advance { frame ->
            frame.copy(
                theme = ThemeDraftMerge.rebaseAfterSave(submission, frame.theme, saved),
                reset = frame.reset && pivot?.reset != true,
            )
        }
    }

    fun begin(token: Any) {
        if (gesture === token) return
        gesture = token
        start = state.value
    }

    fun end(token: Any? = gesture) {
        if (token !== gesture) return
        gesture = null
        start = null
    }

    fun record(frame: ThemeEditFrame) {
        if (frame == state.value.current) return
        val from = start ?: state.value
        // 滑回原点不丢弃原来的重做分支。
        if (frame == from.current) {
            state.value = from
            return
        }
        val frames = from.frames.subList((from.index - 71).coerceAtLeast(0), from.index + 1) + frame
        state.value = ThemeSteps(frames, frames.lastIndex)
    }

    fun move(index: Int): ThemeEditFrame {
        end()
        val current = state.value
        require(index in current.frames.indices)
        state.value = current.copy(index = index)
        return state.value.current
    }

    fun clear(frame: ThemeEditFrame) {
        end()
        submitted = null
        state.value = ThemeSteps(listOf(frame), 0)
    }

    fun addReferences(to: MutableSet<String>) {
        state.value.frames.forEach { to.addAll(it.theme.strings.values) }
        start?.frames?.forEach { to.addAll(it.theme.strings.values) }
    }
}

internal const val THEME_USER_NAME = "global_user_name"
internal const val THEME_RESET = "reset_visual"
internal val layoutKeys = ThemeLayoutField.values().associateBy { "layout:${it.name}" }

/** 同一控件的互斥开关、媒体地址与格式必须一起恢复；其余字段保持独立。 */
private val coupledSettings = buildList {
    add(setOf("use_system_theme", "theme_mode"))
    add(setOf("background_image_uri", "use_background_image", "background_media_type"))
    add(setOf("chat_input_transparent", "chat_input_opacity", "chat_input_liquid_glass", "chat_input_water_glass"))
    for (type in listOf("background", "accent")) {
        val color = "custom_navigation_drawer_${type}_color"
        add(setOf(color, "use_$color"))
    }
    for (prefix in listOf("", "bubble_ai_", "bubble_user_")) {
        add(setOf("use_custom_font", "font_type", "custom_font_path", "system_font_name").map { prefix + it }.toSet())
    }
    add(setOf("cursor_user_bubble_liquid_glass", "cursor_user_bubble_water_glass"))
    for (prefix in listOf("bubble_user", "bubble_ai")) {
        add(setOf("${prefix}_use_image", "${prefix}_image_uri", "${prefix}_bubble_liquid_glass", "${prefix}_bubble_water_glass"))
        for (axis in listOf("", "y_")) {
            val range = "${prefix}_image_repeat_$axis"
            add(setOf(range + "start", range + "end"))
        }
    }
}

private fun <V> MutableSet<String>.addDiff(a: Map<String, V>, b: Map<String, V>) {
    if (a === b) return
    for (k in a.keys) if (a[k] != b[k]) add(k)
    for (k in b.keys) if (k !in a) add(k)
}

internal fun ThemeEditFrame.differences(other: ThemeEditFrame): Set<String> = buildSet {
    addDiff(theme.strings, other.theme.strings)
    addDiff(theme.ints, other.theme.ints)
    addDiff(theme.floats, other.theme.floats)
    addDiff(theme.booleans, other.theme.booleans)
    if (name != other.name) add(THEME_USER_NAME)
    for ((key, field) in layoutKeys) if (field.value(layout) != field.value(other.layout)) add(key)
    if (reset != other.reset && theme == other.theme) add(THEME_RESET)
}

private fun <T> Map<String, T>.restore(keys: Set<String>, baseline: Map<String, T>): Map<String, T> =
    (this - keys) + baseline.filterKeys { it in keys }

internal fun ThemeEditFrame.restore(key: String, saved: ThemeEditFrame): ThemeEditFrame {
    if (key == THEME_USER_NAME) return copy(name = saved.name)
    if (key == THEME_RESET) return copy(reset = saved.reset)
    layoutKeys[key]?.let { return copy(layout = it.change(layout, it.value(saved.layout))) }
    val keys = coupledSettings.firstOrNull { key in it } ?: setOf(key)
    return copy(theme = ThemePreferenceValues(
        strings = theme.strings.restore(keys, saved.theme.strings),
        booleans = theme.booleans.restore(keys, saved.theme.booleans),
        ints = theme.ints.restore(keys, saved.theme.ints),
        floats = theme.floats.restore(keys, saved.theme.floats),
    ), reset = false)
}
