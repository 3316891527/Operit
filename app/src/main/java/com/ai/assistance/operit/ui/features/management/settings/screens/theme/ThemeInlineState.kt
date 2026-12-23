package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import com.ai.assistance.operit.ui.components.slider.SliderGestureObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.glass.GlassRegion
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchSegments
import com.ai.assistance.operit.ui.features.management.settings.sections.glass.titleRes
import com.ai.assistance.operit.ui.features.management.settings.sections.themeInfoOptions
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

internal enum class Chapter(val label: Int, val title: Int) {
    LOOK(R.string.inline_look, R.string.inline_appearance),
    BACKGROUND(R.string.theme_tab_background, R.string.theme_workbench_background_editor),
    FONT(R.string.inline_font, R.string.inline_fonts),
    MESSAGE(R.string.theme_workbench_tab_messages, R.string.inline_messages),
    IDENTITY(R.string.inline_identity, R.string.theme_workbench_avatar_identity),
    INPUT(R.string.inline_input, R.string.input_style_title),
    GLASS(R.string.inline_glass, R.string.inline_materials),
    LAYOUT(R.string.theme_layout_tab, R.string.theme_layout_global_title),
}

// 消息信息独立锚定，滚动时仍高亮消息章节。
internal enum class EditBlock(val chapter: Chapter) {
    LOOK(Chapter.LOOK), BACKGROUND(Chapter.BACKGROUND), FONT(Chapter.FONT),
    MESSAGE(Chapter.MESSAGE), INFO(Chapter.MESSAGE), IDENTITY(Chapter.IDENTITY),
    INPUT(Chapter.INPUT), GLASS(Chapter.GLASS), LAYOUT(Chapter.LAYOUT);

    val title get() = if (this == INFO) R.string.theme_workbench_message_information else chapter.title
}

internal fun blockOf(key: String): EditBlock = when {
    key in layoutKeys -> EditBlock.LAYOUT
    key.startsWith("glass_") || "navigation_drawer" in key || key.startsWith("package_") -> EditBlock.GLASS
    key.startsWith("chat_input") || key == "input_style" || key == "thinking_particle_color" -> EditBlock.INPUT
    key.startsWith("background_") || key.startsWith("video_background") || key.startsWith("use_background") -> EditBlock.BACKGROUND
    key.startsWith("show_") -> EditBlock.INFO
    key == "bubble_show_avatar" -> EditBlock.MESSAGE
    "avatar" in key || key == THEME_USER_NAME || key == "custom_chat_title" -> EditBlock.IDENTITY
    key.startsWith("bubble_") || key.startsWith("cursor_") || key.endsWith("chat_style") -> EditBlock.MESSAGE
    "font" in key -> EditBlock.FONT
    else -> EditBlock.LOOK
}

internal fun regionOf(key: String): GlassRegion = when (key) {
    "glass_settings_cards" -> GlassRegion.SETTINGS_CARDS
    "glass_package_cards" -> GlassRegion.PACKAGE_CARDS
    "glass_conversation_list" -> GlassRegion.CONVERSATION_LIST
    "custom_navigation_drawer_background_color", "use_custom_navigation_drawer_background_color",
    "navigation_drawer_water_glass" -> GlassRegion.SIDEBAR
    "package_market_button_color", "package_add_button_color" -> GlassRegion.PACKAGE_CARDS
    "custom_navigation_drawer_accent_color", "use_custom_navigation_drawer_accent_color",
    "navigation_drawer_button_liquid_glass" -> GlassRegion.SIDEBAR_BUTTONS
    else -> GlassRegion.values().last { key.startsWith(it.key + "_") || it == GlassRegion.GLOBAL }
}

internal data class InlineDestination(val block: EditBlock, val key: String = "")
internal data class DragSample(val token: Any, val block: EditBlock, val above: Boolean)

internal class InlineEditor(val session: ThemeEditorSession) {
    var user by mutableStateOf(false)
    var region by mutableStateOf(GlassRegion.GLOBAL)
    var destination by mutableStateOf<InlineDestination?>(null)
    var floating by mutableStateOf<DragSample?>(null)
    var viewport: Rect = Rect.Zero
    val fields = mutableMapOf<String, BringIntoViewRequester>()
    val samples = mutableMapOf<EditBlock, Rect>()

    fun go(block: EditBlock, key: String = "") {
        if (block == EditBlock.MESSAGE && key.isNotBlank()) {
            if (key.startsWith("user_") || "_user_" in key || key == "bubble_rounded_corners_enabled" || key.startsWith("bubble_content_padding_")) user = true
            if (key.startsWith("ai_") || "_ai_" in key) user = false
        }
        if (block == EditBlock.GLASS && key.isNotBlank()) region = regionOf(key)
        destination = InlineDestination(block, key)
    }

    fun openGlass(value: GlassRegion) {
        region = value
        go(EditBlock.GLASS)
    }

    fun change(token: Any, block: EditBlock?, slider: Rect) {
        session.beginGesture(token)
        if (block == null || viewport.height <= 0f || !slider.overlaps(viewport)) return
        val sample = samples[block] ?: return
        if (sample.height > 0 && sample.overlaps(viewport)) return
        floating = DragSample(token, block, slider.center.y > viewport.center.y)
    }

    fun finish(token: Any) {
        if (floating?.token === token) floating = null
        session.finishGesture(token)
    }
}

internal val LocalInlineEditor = staticCompositionLocalOf<InlineEditor> { error("主题编辑器未初始化") }
internal val LocalThemeFieldEditor = staticCompositionLocalOf<InlineEditor?> { null }

// 只有主题页需要将一次调节合并为一条历史，并按所在章节决定是否显示浮动样张。
@Composable
internal fun rememberThemeSliderObserver(editor: InlineEditor, block: EditBlock? = null): SliderGestureObserver =
    remember(editor, block) {
        SliderGestureObserver(
            onChange = { token, bounds -> editor.change(token, block, bounds) },
            onFinish = editor::finish,
        )
    }

// 列表以章节为复用单位，先滚入章节，再用控件的真实坐标定位，隐藏项不改动启用状态。
@Composable
internal fun ThemeFieldAnchor(vararg keys: String) {
    val editor = LocalThemeFieldEditor.current ?: return
    val target = remember { BringIntoViewRequester() }
    DisposableEffect(editor, keys.toList()) {
        for (key in keys) editor.fields[key] = target
        onDispose {
            for (key in keys) if (editor.fields[key] === target) editor.fields.remove(key)
        }
    }
    Spacer(Modifier.fillMaxWidth().bringIntoViewRequester(target))
}

@Composable
internal fun ThemeSampleAnchor(block: EditBlock, content: @Composable () -> Unit) {
    val editor = LocalInlineEditor.current
    DisposableEffect(editor, block) { onDispose { editor.samples.remove(block) } }
    Box(Modifier.fillMaxWidth().onGloballyPositioned { editor.samples[block] = it.boundsInWindow() }) { content() }
}

@Composable
private fun GridCell(label: String, selected: Boolean, modifier: Modifier, check: Boolean,
                     custom: Boolean = false, onChoose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val action = if (check) Modifier.toggleable(selected, role = Role.Checkbox) { onChoose() }
        else Modifier.selectable(selected, role = Role.RadioButton, onClick = onChoose)
    Box(modifier.heightIn(min = 44.dp).clip(shape)
        .background(if (selected) colors.primary.copy(alpha = 0.09f) else colors.surfaceContainerLow)
        .border(1.dp, if (selected) colors.primary else colors.outlineVariant.copy(alpha = 0.45f), shape)
        .then(action).padding(horizontal = 5.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        val textColor = if (selected) colors.primary else colors.onSurfaceVariant
        if (check) {
            // 两种状态占用同样的空间，选择与取消时长标签不重新换行。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center, color = textColor)
                Icon(
                    if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (selected) colors.primary else colors.outline,
                )
            }
        } else {
            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, color = textColor)
        }
        if (custom) Box(Modifier.align(Alignment.TopEnd).size(5.dp).background(colors.primary, CircleShape))
    }
}

@Composable
internal fun ThemeRegionGrid(region: GlassRegion, values: ThemePreferenceValues, onRegion: (GlassRegion) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GlassRegion.values().toList().chunked(3).forEach { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                line.forEach { item ->
                    GridCell(stringResource(item.titleRes), item == region, Modifier.weight(1f),
                        check = false, custom = item.isCustom(values)) { onRegion(item) }
                }
            }
        }
    }
}

private val infoSets = listOf(
    R.string.inline_minimal to setOf("show_role_name"),
    R.string.inline_daily to setOf("show_role_name", "show_message_timestamp", "show_status_tags",
        "show_input_processing_status", "show_chat_floating_dots_animation"),
    R.string.inline_detailed to themeInfoOptions.map { it.first }.toSet(),
)

@Composable
internal fun ThemeInfoPanel(session: ThemeEditorSession) {
    val values by session.values.collectAsState()
    val active = themeInfoOptions.filter { values.requiredBoolean(it.first) }.map { it.first }.toSet()
    Text(stringResource(R.string.theme_workbench_enabled_count, active.size, themeInfoOptions.size),
        Modifier.padding(horizontal = 16.dp, vertical = 5.dp), style = MaterialTheme.typography.bodySmall)
    ThemeWorkbenchSegments(infoSets.mapIndexed { i, item -> i.toString() to stringResource(item.first) },
        infoSets.indexOfFirst { it.second == active }.toString()) { selected ->
        val keys = infoSets[selected.toInt()].second
        session.update { before ->
            before.copy(booleans = before.booleans + themeInfoOptions.associate { it.first to (it.first in keys) })
        }
    }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        themeInfoOptions.chunked(3).forEach { line ->
            ThemeFieldAnchor(*line.map { it.first }.toTypedArray())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                line.forEach { (key, title, _) ->
                    GridCell(stringResource(title), key in active, Modifier.weight(1f), check = true) {
                        session.setBoolean(key, key !in active)
                    }
                }
            }
        }
    }
}
