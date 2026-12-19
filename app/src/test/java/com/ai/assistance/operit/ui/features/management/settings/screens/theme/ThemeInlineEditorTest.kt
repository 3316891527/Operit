package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.data.preferences.glass.GlassRegion
import com.ai.assistance.operit.data.preferences.layout.ChatLayoutSettings
import com.ai.assistance.operit.ui.features.management.settings.sections.withPair
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class ThemeInlineEditorTest {
    private val initial = ThemePreferenceValues.defaultVisual()
    private val layout = ChatLayoutSettings()
    private val first = ThemeEditFrame(initial, "原名字", layout)

    private fun editor(values: ThemePreferenceValues = initial): ThemeEditorSession {
        val preferences = mock<UserPreferencesManager>()
        whenever(preferences.recentColorsFlow).thenReturn(flowOf(emptyList()))
        return ThemeEditorSession(preferences, values, first.name, layout)
    }

    @Test
    fun dragCoalescesAndNextEditIsIndependent() {
        val session = editor()
        val token = Any()
        session.beginGesture(token)
        session.setFloat("font_scale", 1.1f)
        session.beginGesture(token)
        session.setFloat("font_scale", 1.3f)
        session.finishGesture(token)
        session.finishGesture(token)
        session.setGlobalUserName("新名字")
        assertEquals(2, session.steps.value.index)
        session.jumpTo(1)
        assertEquals(first.name, session.currentGlobalUserName)
        assertEquals(1.3f, session.currentValues.requiredFloat("font_scale"), 0f)
        session.jumpTo(0)
        assertFalse(session.hasUnsavedChanges)
        assertTrue(session.steps.value.canRedo)
    }

    @Test
    fun returningToOriginKeepsRedoButBranchingDropsIt() {
        val history = ThemeEditHistory(first)
        val picture = first.copy(theme = initial.withString("background_image_uri", "file:///A"))
        history.record(picture)
        history.move(0)
        val token = Any()
        history.begin(token)
        history.record(first.copy(name = "临时"))
        val during = mutableSetOf<String>()
        history.addReferences(during)
        assertTrue("file:///A" in during)
        history.record(first)
        history.end(token)
        assertTrue(history.steps.value.canRedo)
        assertEquals(picture, history.move(1))
        history.move(0)
        history.record(first.copy(name = "新分支"))
        val after = mutableSetOf<String>()
        history.addReferences(after)
        assertFalse("file:///A" in after)
        assertFalse(history.steps.value.canRedo)
    }

    @Test
    fun partialSaveRebasesUnsavedEditsAndUndoPreservesExternalChanges() {
        val session = editor()
        session.setInt("custom_primary_color", 1)
        session.setGlobalUserName("提交名字")
        val submitted = session.currentValues
        session.beginSave(submitted)
        session.setInt("custom_primary_color", 2)
        val merged = submitted.withString("background_image_uri", "file:///external")
        session.markThemeSaved(merged)
        session.setGlobalUserName("继续输入")
        session.markGlobalUserNameSaved("提交名字", "提交名字")
        session.updateLayout { it.copy(chatAreaHorizontalPadding = 27f) }
        session.markSaved(merged, "提交名字", layout)
        assertEquals(3, session.steps.value.index)
        assertEquals(2, session.currentValues.int("custom_primary_color"))
        assertEquals("继续输入", session.currentGlobalUserName)
        assertTrue(session.hasLayoutChanges)
        session.jumpTo(0)
        assertEquals(merged, session.currentValues)
        assertEquals("提交名字", session.currentGlobalUserName)
        assertFalse(session.hasUnsavedChanges)
        session.jumpTo(3)
        assertEquals("file:///external", session.currentValues.string("background_image_uri"))
        assertTrue(session.hasUnsavedChanges)
    }

    @Test
    fun gestureAcrossSaveCanStillReturnToTheMergedOrigin() {
        val session = editor()
        session.setInt("custom_primary_color", 1)
        val submitted = session.currentValues
        session.beginSave(submitted)
        val token = Any()
        session.beginGesture(token)
        session.setFloat("font_scale", 1.4f)
        val merged = submitted.withInt("custom_secondary_color", 2)
        session.markSaved(merged, first.name, layout)
        session.setFloat("font_scale", initial.requiredFloat("font_scale"))
        session.finishGesture(token)
        assertFalse(session.hasUnsavedChanges)
        assertEquals(merged, session.steps.value.current.theme)
        assertEquals(0, session.steps.value.index)
    }

    @Test
    fun cancelledSaveKeepsHistoryAndPartialSuccessKeepsItsNewBaseline() {
        val session = editor()
        session.setInt("custom_secondary_color", 3)
        session.beginSave(session.currentValues)
        session.cancelSave()
        assertTrue(session.steps.value.canUndo)
        session.beginSave(session.currentValues)
        session.markThemeSaved(session.currentValues)
        session.setGlobalUserName("未提交")
        session.cancelSave()
        assertFalse(session.hasThemeChanges)
        assertTrue(session.hasGlobalUserNameChanges)
        session.jumpTo(0)
        assertEquals(3, session.currentValues.int("custom_secondary_color"))
        assertFalse(session.hasUnsavedChanges)
    }

    @Test
    fun restoreIsLimitedToLinkedFieldsAndSupportsUndo() {
        val session = editor()
        session.update { it.withString("background_image_uri", "file:///video")
            .withString("background_media_type", UserPreferencesManager.MEDIA_TYPE_VIDEO)
            .withBoolean("use_background_image", true) }
        session.setGlobalUserName("保留")
        session.setFloat("font_scale", 1.5f)
        session.restoreSetting("background_image_uri")
        assertNull(session.currentValues.string("background_image_uri"))
        assertEquals(initial.requiredString("background_media_type"), session.currentValues.requiredString("background_media_type"))
        assertEquals(setOf(THEME_USER_NAME, "font_scale"), session.steps.value.current.differences(first))
        session.jumpTo(session.steps.value.index - 1)
        assertEquals("file:///video", session.currentValues.string("background_image_uri"))
        assertEquals("保留", session.currentGlobalUserName)
    }

    @Test
    fun restoreRangeAndInputMaterialAsConsistentGroups() {
        val session = editor()
        session.update { it.withFloat("bubble_user_image_repeat_start", .1f)
            .withFloat("bubble_user_image_repeat_end", .2f) }
        session.setBoolean("chat_input_liquid_glass", true)
        session.setBoolean("chat_input_water_glass", true)
        session.restoreSetting("chat_input_water_glass")
        assertFalse(session.currentValues.requiredBoolean("chat_input_liquid_glass"))
        session.restoreSetting("bubble_user_image_repeat_start")
        assertEquals(initial, session.currentValues)
        assertFalse(session.hasUnsavedChanges)
    }

    @Test
    fun layoutAndNameDoNotBecomeRoleThemeFields() {
        val session = editor()
        session.updateLayout { it.copy(chatAreaHorizontalPadding = 29f, aiMarkdownLetterSpacing = 2f) }
        session.setGlobalUserName("草稿名字")
        session.restoreSetting("layout:HORIZONTAL")
        assertEquals(layout.chatAreaHorizontalPadding, session.currentLayout.chatAreaHorizontalPadding, 0f)
        assertEquals(2f, session.currentLayout.aiMarkdownLetterSpacing, 0f)
        assertFalse(session.hasThemeChanges)
        session.discard()
        assertEquals(first, session.steps.value.current)
        assertFalse(session.steps.value.canUndo)
        assertFalse(session.steps.value.canRedo)
    }

    @Test
    fun regionAndSideNavigationDoesNotMutateDraft() {
        val session = editor()
        val ui = InlineEditor(session)
        for (region in GlassRegion.values()) {
            val key = region.parameterKey("glass_blur_radius")
            ui.go(blockOf(key), key)
            assertEquals(region, ui.region)
        }
        ui.go(EditBlock.MESSAGE, "bubble_content_padding_right")
        assertTrue(ui.user)
        ui.go(EditBlock.MESSAGE, "bubble_ai_custom_font_path")
        assertFalse(ui.user)
        assertEquals(EditBlock.INFO, blockOf("show_message_timestamp"))
        assertEquals(EditBlock.LAYOUT, blockOf("layout:LINE_HEIGHT"))
        assertFalse(session.hasUnsavedChanges)
    }

    @Test
    fun candidateColorsIgnoreTransparentPixelsAndLimitNearDuplicates() {
        val red = 0xffff0000.toInt()
        val blue = 0xff0000ff.toInt()
        assertEquals(listOf(red, blue), themeCandidates(intArrayOf(0x00ffffff, red, red, blue, 0xffdf0000.toInt())))
        assertTrue(themeCandidates(IntArray(10)).isEmpty())
        assertEquals(6, themeCandidates(IntArray(8) { 0xff000000.toInt() or (it * 32 shl 16) or (it * 32) }).size)
    }

    @Test
    fun trialIsImmutableAndApplyIsASingleChange() {
        val session = editor()
        val trial = initial.withPair(1 to 2)
        assertEquals(initial, session.currentValues)
        session.update { trial }
        assertEquals(1, session.steps.value.index)
        assertTrue(session.currentValues.requiredBoolean("use_custom_colors"))
        session.jumpTo(0)
        assertEquals(initial, session.currentValues)
    }

    @Test
    fun historyIsBoundedAndEvictionReleasesOldReferences() {
        val history = ThemeEditHistory(first)
        history.record(first.copy(theme = initial.withString("background_image_uri", "file:///old")))
        repeat(90) { history.record(first.copy(name = "名字$it")) }
        val live = mutableSetOf<String>()
        history.addReferences(live)
        assertEquals(73, history.steps.value.frames.size)
        assertFalse("file:///old" in live)
        assertEquals("名字89", history.steps.value.current.name)
    }
}
