package com.ai.assistance.operit.data.preferences.messagestyle

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageStylePreferencesTest {
    @Test
    fun oldAvatarAndWidthSettingsMigrateIndependentlyWithoutOverwritingExplicitValues() {
        val avatar = BubbleSideSetting.AVATAR
        val width = BubbleSideSetting.WIDE
        for (visible in listOf(false, true)) for (wide in listOf(false, true)) {
            val stored = mapOf(avatar.legacy to visible, width.legacy to wide, "show_role_name" to true)
            val expected = mapOf(avatar.user to visible, avatar.ai to visible, width.user to wide,
                width.ai to wide, "show_role_name" to true)
            assertEquals(expected, BubbleSideSetting.expandLegacy(stored))
            for (side in listOf(false, true)) {
                val explicit = mapOf(avatar.key(side) to !visible, width.key(!side) to !wide)
                val partial = BubbleSideSetting.expandLegacy(stored + explicit)
                assertEquals(expected + explicit, partial)
                assertEquals(partial, BubbleSideSetting.expandLegacy(partial))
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