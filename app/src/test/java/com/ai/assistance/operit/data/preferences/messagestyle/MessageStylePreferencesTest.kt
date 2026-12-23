package com.ai.assistance.operit.data.preferences.messagestyle

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageStylePreferencesTest {
    @Test
    fun sharedWidthIsExpandedBeforeDefaultsAndNeverOverridesAnExplicitSide() {
        val keys = BubbleWideLayoutPreferences
        for (shared in listOf(false, true)) {
            val stored = mapOf(keys.LEGACY to shared, "bubble_show_avatar" to true)
            assertEquals(mapOf(keys.USER to shared, keys.AI to shared, "bubble_show_avatar" to true),
                keys.expandLegacy(stored))
            for (side in listOf(keys.USER, keys.AI)) {
                val partial = keys.expandLegacy(stored + (side to !shared))
                assertEquals(!shared, partial[side])
                assertEquals(shared, partial[if (side == keys.USER) keys.AI else keys.USER])
                assertEquals(partial, keys.expandLegacy(partial))
            }
        }
    }

    @Test
    fun legacyBubblePreservesBothSides() {
        val expanded = MessageStylePreferences.expandLegacy(mapOf("chat_style" to "bubble"))
        assertEquals("bubble", expanded[MessageStylePreferences.USER])
        assertEquals("bubble", expanded[MessageStylePreferences.AI])
    }

    @Test
    fun legacyCommandAndFreshThemeKeepCommandDefaults() {
        for (stored in listOf(emptyMap(), mapOf("chat_style" to "cursor"))) {
            val expanded = MessageStylePreferences.expandLegacy(stored)
            assertEquals("cursor", expanded[MessageStylePreferences.USER])
            assertEquals("cursor", expanded[MessageStylePreferences.AI])
        }
    }

    @Test
    fun explicitMixedStylesAreNotOverwrittenByLegacyValue() {
        val expanded = MessageStylePreferences.expandLegacy(mapOf(
            "chat_style" to "cursor",
            "user_chat_style" to "bubble",
            "ai_chat_style" to "cursor",
            "custom_chat_title" to "Echo",
        ))
        assertEquals("bubble", expanded[MessageStylePreferences.USER])
        assertEquals("cursor", expanded[MessageStylePreferences.AI])
        assertEquals("Echo", expanded["custom_chat_title"])
    }

    @Test
    fun onlyMissingSideIsExpanded() {
        val expanded = MessageStylePreferences.expandLegacy(mapOf(
            "chat_style" to "bubble",
            "user_chat_style" to "cursor",
        ))
        assertEquals("cursor", expanded[MessageStylePreferences.USER])
        assertEquals("bubble", expanded[MessageStylePreferences.AI])
    }
}