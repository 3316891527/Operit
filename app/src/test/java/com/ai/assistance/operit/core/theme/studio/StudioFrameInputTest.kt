package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.*
import org.junit.Assert.*
import org.junit.Test

class StudioFrameInputTest {
    private val input = StudioFrameInput("R1", "T1", "E1",
        ThemeScriptBundle(ThemeScriptManifest(1, "assets/entry.js"), ThemeScriptDefaults.SOURCE, emptyMap()),
        ThemePreferenceValues(strings = mapOf("custom_user_avatar_uri" to "private", "custom_chat_title" to "private",
            "bubble_ai_custom_font_path" to "private", "user_chat_style" to "bubble"),
            booleans = mapOf("use_background_image" to true)),
        ThemeScriptViewport(360f, 720f, 2f, 1f), "dark", "classic", "chat")

    @Test fun isolatesPersonalInputsWithoutModifyingOriginal() {
        val sample = input.isolatedValues()
        assertFalse(sample.strings.containsValue("private"))
        assertEquals("bubble", sample.strings["user_chat_style"])
        assertEquals("dark", sample.strings["theme_mode"])
        assertEquals(false, sample.booleans["use_background_image"])
        assertEquals(true, input.preferences.booleans["use_background_image"])
        assertEquals(720, input.widthPx)
    }

    @Test fun noRealPagesOrUnboundedLayers() {
        assertEquals("SCENE_UNAVAILABLE", assertThrows(StudioFailure::class.java) { input.copy(scene = "pages") }.code)
        assertEquals("RESOURCE_LIMIT", assertThrows(StudioFailure::class.java) {
            input.copy(viewport = ThemeScriptViewport(1600f, 2000f, 2f, 1f))
        }.code)
    }
}
