package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.glass.GlassRegion
import com.ai.assistance.operit.ui.features.management.settings.sections.glass.titleRes
import com.ai.assistance.operit.ui.features.management.settings.sections.themeHex
import com.ai.assistance.operit.ui.features.management.settings.sections.themeInfoOptions
import java.util.Locale

/** 搜索、差异与历史使用相同的字段名称，不把文件路径和内部偏好键作为界面文案。 */
internal class ThemeChangeIndex(private val context: Context) {
    private fun text(id: Int) = context.getString(id)
    private val labels = buildMap<String, String> {
        fun label(key: String, id: Int) { put(key, text(id)) }
        label("theme_mode", R.string.theme_title_mode)
        label("use_system_theme", R.string.theme_follow_system)
        label("use_custom_colors", R.string.theme_custom_color)
        label("custom_primary_color", R.string.theme_primary_color)
        label("custom_secondary_color", R.string.theme_secondary_color)
        label("on_color_mode", R.string.theme_on_color_mode)
        label(ThemePreferenceValues.SCRIPT_URI_KEY, R.string.studio_title)
        label(THEME_RESET, R.string.theme_reset)
        label("background_image_uri", R.string.theme_bg_media)
        label("use_background_image", R.string.theme_use_custom_bg)
        label("background_media_type", R.string.theme_media_type)
        label("background_image_opacity", R.string.theme_workbench_background_opacity)
        label("use_background_blur", R.string.theme_background_blur)
        label("background_blur_radius", R.string.theme_background_blur_radius)
        label("video_background_loop", R.string.inline_loop)
        label("video_background_muted", R.string.theme_mute)
        label("font_scale", R.string.theme_workbench_font_size)
        label("avatar_shape", R.string.avatar_shape_title)
        label("avatar_corner_radius", R.string.avatar_corner_radius)
        label("custom_ai_avatar_uri", R.string.theme_workbench_role_ai_avatar)
        label("custom_user_avatar_uri", R.string.theme_workbench_role_user_avatar)
        label(THEME_USER_NAME, R.string.global_user_name_title)
        label("custom_chat_title", R.string.chat_style_preview_ai_name)
        label("input_style", R.string.input_style_title)
        label("chat_input_floating", R.string.theme_chat_input_floating)
        label("chat_input_transparent", R.string.theme_input_background_transparency)
        label("chat_input_opacity", R.string.theme_input_background_transparency)
        label("thinking_particle_color", R.string.theme_thinking_particle_color_title)
        label("bubble_image_render_mode", R.string.chat_style_bubble_image_render_mode_title)
        label("user_chat_style", R.string.theme_workbench_user_message)
        label("ai_chat_style", R.string.theme_workbench_ai_message)
        label("chat_style", R.string.chat_style_title)
        label("cursor_user_bubble_follow_theme", R.string.theme_workbench_follow_theme)
        label("cursor_user_bubble_color", R.string.chat_style_bubble_user_color)
        label("cursor_user_bubble_opacity", R.string.theme_user_background_transparency)
        label("cursor_ai_bubble_opacity", R.string.theme_ai_background_transparency)
        label("bubble_user_bubble_color", R.string.chat_style_bubble_user_color)
        label("bubble_ai_bubble_color", R.string.chat_style_bubble_ai_color)
        label("bubble_user_text_color", R.string.chat_style_bubble_user_text_color)
        label("bubble_ai_text_color", R.string.chat_style_bubble_ai_text_color)
        label("bubble_user_bubble_opacity", R.string.theme_user_background_transparency)
        label("bubble_ai_bubble_opacity", R.string.theme_ai_background_transparency)
        label("glass_conversation_list", R.string.glass_conversation_list)
        label("glass_settings_cards", R.string.glass_settings_cards)
        label("glass_package_cards", R.string.glass_package_cards)
        label("navigation_drawer_water_glass", R.string.theme_navigation_drawer_water_glass)
        label("navigation_drawer_button_liquid_glass", R.string.theme_navigation_drawer_button_liquid_glass)
        label("package_market_button_color", R.string.glass_market_button_color)
        label("package_add_button_color", R.string.glass_add_button_color)
        for (prefix in listOf("", "use_")) {
            label(prefix + "custom_navigation_drawer_background_color", R.string.glass_sidebar_background)
            label(prefix + "custom_navigation_drawer_accent_color", R.string.glass_sidebar_accent)
        }
        for ((key, title, _) in themeInfoOptions) label(key, title)
        for ((key, field) in layoutKeys) label(key, field.title)
        for (region in GlassRegion.values()) {
            val area = text(region.titleRes) + " · "
            if (region != GlassRegion.GLOBAL) put(region.overrideKey, area + text(R.string.theme_glass_independent))
            for ((key, title) in listOf("glass_blur_radius" to R.string.glass_blur, "glass_edge_width" to R.string.glass_edge,
                "glass_highlight_alpha" to R.string.glass_highlight, "glass_shadow_radius" to R.string.glass_shadow,
                "glass_tint_opacity" to R.string.glass_opacity)) put(region.parameterKey(key), area + text(title))
        }
        for ((prefix, title) in listOf("chat_input" to R.string.input_style_title,
            "cursor_user_bubble" to R.string.chat_style_cursor, "bubble_ai_bubble" to R.string.theme_workbench_ai_message,
            "bubble_user_bubble" to R.string.theme_workbench_user_message)) {
            put(prefix + "_liquid_glass", text(title) + " · " + text(R.string.theme_workbench_liquid_glass))
            put(prefix + "_water_glass", text(title) + " · " + text(R.string.theme_workbench_water_glass))
        }
        for ((prefix, title) in listOf("" to R.string.theme_font_settings, "bubble_user_" to R.string.chat_style_bubble_user_font_title,
            "bubble_ai_" to R.string.chat_style_bubble_ai_font_title)) {
            for ((suffix, detail) in listOf("use_custom_font" to R.string.theme_workbench_custom, "font_type" to R.string.theme_font_settings,
                "system_font_name" to R.string.theme_workbench_system_default, "custom_font_path" to R.string.select_font_file))
                put(prefix + suffix, text(title) + " · " + text(detail))
        }
        for (user in listOf(true, false)) {
            val title = text(if (user) R.string.theme_workbench_user_message else R.string.theme_workbench_ai_message) + " · "
            val prefix = if (user) "bubble_user_" else "bubble_ai_"
            val padding = if (user) "bubble_" else prefix
            put(prefix + "wide_layout_enabled", title + text(R.string.chat_style_bubble_wide_layout))
            put(prefix + "show_avatar", title + text(R.string.chat_style_bubble_show_avatar))
            put(padding + "rounded_corners_enabled", title + text(R.string.chat_style_bubble_rounded_corners))
            put(padding + "content_padding_left", title + text(R.string.chat_style_bubble_padding_left))
            put(padding + "content_padding_right", title + text(R.string.chat_style_bubble_padding_right))
            for ((suffix, id) in listOf("use_image" to R.string.theme_workbench_image_bubble,
                "image_uri" to R.string.chat_style_bubble_pick_image, "image_scale" to R.string.chat_style_bubble_image_scale,
                "image_crop_left" to R.string.chat_style_bubble_crop_left, "image_crop_top" to R.string.chat_style_bubble_crop_top,
                "image_crop_right" to R.string.chat_style_bubble_crop_right, "image_crop_bottom" to R.string.chat_style_bubble_crop_bottom,
                "image_repeat_start" to R.string.chat_style_bubble_repeat_x_start, "image_repeat_end" to R.string.chat_style_bubble_repeat_x_end,
                "image_repeat_y_start" to R.string.chat_style_bubble_repeat_y_start, "image_repeat_y_end" to R.string.chat_style_bubble_repeat_y_end))
                put(prefix + suffix, title + text(id))
        }
    }
    fun label(key: String) = labels[key] ?: text(blockOf(key).title)
    fun value(frame: ThemeEditFrame, key: String): String {
        if (key == THEME_RESET) return text(if (frame.reset) R.string.theme_reset else R.string.theme_workbench_saved)
        if (key == THEME_USER_NAME) return frame.name.ifBlank { text(R.string.theme_workbench_default) }
        layoutKeys[key]?.let { return "${it.value(frame.layout)} ${it.unit}" }
        val theme = frame.theme
        theme.boolean(key)?.let { return text(if (it) R.string.enabled else R.string.disabled) }
        theme.int(key)?.let { return themeHex(it) }
        theme.float(key)?.let { number ->
            if (key.endsWith("_opacity") && !key.startsWith("glass_")) return "${Math.round((1f - number) * 100)}%"
            return String.format(Locale.ROOT, "%.3f", number).trimEnd('0').trimEnd('.')
        }
        val raw = theme.string(key) ?: return text(R.string.theme_workbench_default)
        if (key.endsWith("_uri") || key.endsWith("_path")) return raw.substringAfterLast('/').takeLast(32)
        return raw
    }

    private val terms = EditBlock.values().associateWith { block ->
        val supplemental = when (block) {
            EditBlock.LOOK -> listOf(R.string.theme_light, R.string.theme_dark, R.string.inline_trial, R.string.theme_script_title)
            EditBlock.BACKGROUND -> listOf(R.string.inline_sample, R.string.theme_crop_image, R.string.theme_media_image, R.string.theme_media_video)
            EditBlock.FONT -> listOf(R.string.language_settings, R.string.studio_content_color)
            EditBlock.MESSAGE -> listOf(R.string.chat_style_cursor, R.string.chat_style_bubble, R.string.chat_style_bubble_image_render_mode_tiled)
            EditBlock.IDENTITY -> listOf(R.string.global_user_avatar_label, R.string.avatar_shape_square)
            EditBlock.INPUT -> listOf(R.string.input_style_agent, R.string.input_style_classic)
            EditBlock.INFO -> themeInfoOptions.map { it.third }
            else -> emptyList()
        }
        (listOf(text(block.title), text(block.chapter.label)) + supplemental.map(::text) +
            labels.filterKeys { blockOf(it) == block }.values).joinToString(" ").lowercase().filterNot(Char::isWhitespace)
    }
    fun match(block: EditBlock, query: String): String {
        if (query.isBlank()) return ""
        val words = query.lowercase().trim().split(Regex("\\s+"))
        return labels.entries.firstOrNull { (key, label) ->
            blockOf(key) == block && words.all { it in label.lowercase() }
        }?.key.orEmpty()
    }

    fun search(query: String): List<EditBlock> {
        val tokens = query.lowercase().trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        return EditBlock.values().filter { block -> tokens.all { it in terms.getValue(block) } }
    }
}
