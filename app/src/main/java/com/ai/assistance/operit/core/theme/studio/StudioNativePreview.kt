package com.ai.assistance.operit.core.theme.studio

import android.graphics.Bitmap
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.ThemeScriptViewport
import kotlin.math.roundToInt

/** 版本由工程层生成；环境变化或目标切换后，交付前须再次核验。 */
internal data class StudioFrameInput(
    val revision: String,
    val targetRevision: String,
    val environmentId: String,
    val bundle: ThemeScriptBundle,
    val preferences: ThemePreferenceValues,
    val viewport: ThemeScriptViewport,
    val mode: String,
    val inputStyle: String,
    val scene: String,
    val options: StudioScene? = null,
) {
    @Volatile var area: StudioArea? = null
    val widthPx = (viewport.widthDp * viewport.density).roundToInt()
    val heightPx = (viewport.heightDp * viewport.density).roundToInt()

    init {
        if (scene !in StudioNativePreview.scenes || scene == "pages" && options?.page !in StudioScene.pages) reject("SCENE_UNAVAILABLE", "No isolated scene")
        if (mode !in setOf("light", "dark") || inputStyle !in setOf("classic", "agent")) {
            reject("INVALID_ARGUMENT", "Invalid preview mode")
        }
        if (viewport.widthDp !in 240f..1600f || viewport.heightDp !in 320f..2400f ||
            viewport.fontScale !in 0.5f..3f || viewport.density !in 0.5f..6f ||
            widthPx > 4096 || heightPx > 4096 || widthPx.toLong() * heightPx > 6_000_000L
        ) reject("RESOURCE_LIMIT", "Preview exceeds native viewport limits")
    }

    /** 预览只使用工程内素材。私有头像、标题、背景、气泡图片与外部字体均不传入合成场景。 */
    fun isolatedValues(): ThemePreferenceValues = preferences.copy(
        strings = preferences.strings.filterKeys {
            !it.endsWith("_uri") && !it.endsWith("_path") && it != "custom_chat_title"
        } + mapOf("input_style" to inputStyle, "theme_mode" to mode),
        booleans = preferences.booleans + mapOf(
            "use_system_theme" to false, "use_background_image" to false,
            "bubble_user_use_image" to false, "bubble_ai_use_image" to false,
            "use_custom_font" to false, "bubble_user_use_custom_font" to false, "bubble_ai_use_custom_font" to false,
        ),
    )
}

internal object StudioNativePreview {
    @Volatile var runtime: StudioScriptRuntime? = null
    private val viewports = mutableMapOf<Any, ThemeScriptViewport>()
    @Synchronized fun setViewport(lease: Any, viewport: ThemeScriptViewport) { viewports[lease] = viewport }
    @Synchronized fun clearViewport(lease: Any) { viewports.remove(lease) }
    @Synchronized fun viewport(): ThemeScriptViewport? = queue.currentHost?.let(viewports::get)
    val scenes = StudioScene.targets.keys
    val queue = StudioCaptureQueue<StudioFrameInput, Bitmap> { it.recycle() }
}
