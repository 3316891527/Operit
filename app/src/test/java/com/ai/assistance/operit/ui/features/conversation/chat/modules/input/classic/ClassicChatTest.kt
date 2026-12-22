package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.classic

import com.ai.assistance.operit.api.speech.stt.DictationSegments
import com.ai.assistance.operit.api.speech.stt.DictationTranscript
import com.ai.assistance.operit.api.speech.stt.SttService.RecognitionResult
import com.ai.assistance.operit.data.theme.script.ThemeAppearanceMode
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeScriptSurface
import com.ai.assistance.operit.data.theme.script.forMode
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.InputMenuToggleDefinition
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.InputMenuToggleSlots
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.pluginMenuItems
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio.withSharedInputPlaceholder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import org.junit.Assert.assertEquals
import org.junit.Test

class ClassicChatTest {
    @Test fun explicitIdSurvivesReorderButNeverSelectsAnUnrelatedModel() {
        val binding = FunctionConfigMapping("config", 0, modelId = "B")
        assertEquals(1, binding.classicModelIndex(listOf("A", "B")))
        assertEquals(-1, binding.classicModelIndex(listOf("A")))
        assertEquals(-1, binding.classicModelIndex(emptyList()))
        assertEquals(1, FunctionConfigMapping("config", 1).classicModelIndex(listOf("A", "B")))
    }

    @Test fun dictationReplacesReversedSelectionAndPositionsCursorAfterText() {
        val draft = TextFieldValue("去哪里呀", TextRange(3, 1))
        val result = draft.insertDictation("海边散步")
        assertEquals("去海边散步呀", result.text)
        assertEquals(TextRange(5), result.selection)
    }

    @Test fun dictationKeepsExistingLinesAndSurrogatePairs() {
        val draft = TextFieldValue("🌊\n明天", TextRange(2))
        val result = draft.insertDictation("出发")
        assertEquals("🌊出发\n明天", result.text)
        assertEquals(TextRange(4), result.selection)
    }

    @Test fun successiveHypothesesReplaceOnlyOriginalSelectionAndRejectNewEdits() {
        val draft = DictationDraft(TextFieldValue("去哪里呀", TextRange(3, 1)))
        assertEquals("去海呀", draft.replace("海").text)
        val result = draft.replace("海边散步")
        assertEquals("去海边散步呀", result.text)
        assertTrue(draft.matches(result))
        assertFalse(draft.matches(result.copy(selection = TextRange.Zero)))
        assertFalse(draft.matches(TextFieldValue("手动输入")))
    }

    @Test fun segmentedAndCumulativeRecognitionDoNotRepeatCompletedSentences() {
        for (cumulative in listOf(false, true)) {
            val transcript = DictationTranscript(cumulative)
            transcript.update(RecognitionResult("今天"))
            transcript.update(RecognitionResult("今天去", isFinal = true))
            transcript.update(RecognitionResult(if (cumulative) "今天去玩" else "玩"))
            transcript.update(RecognitionResult(if (cumulative) "今天去海边" else "海边", isFinal = true))
            transcript.update(RecognitionResult("", isFinal = true))
            assertEquals("今天去海边", transcript.text)
        }
    }

    @Test fun audioSegmentsDropSilenceAndEmitEachSpeechSampleOnlyOnce() {
        val parts = mutableListOf<FloatArray>()
        val splitter = DictationSegments { parts.add(it) }
        val speech = ShortArray(512) { 16384 }
        val silence = ShortArray(512)
        repeat(40) { splitter.accept(silence, false) }
        splitter.flush()
        assertTrue(parts.isEmpty())
        repeat(32) { splitter.accept(speech, true) }
        repeat(8) { splitter.accept(silence, false) }
        assertEquals(1, parts.size)
        repeat(130) { splitter.accept(speech, true) }
        assertEquals(2, parts.size)
        splitter.flush()
        splitter.flush()
        assertEquals(3, parts.size)
        assertEquals(162 * 512, parts.sumOf { part -> part.count { it == .5f } })
    }

    @Test fun pluginMenuNeedsAnEntryButNotACheckedFeature() {
        fun item(id: String) = InputMenuToggleDefinition(id = id, isChecked = false, onToggle = {})
        val other = mapOf(InputMenuToggleSlots.TOOLS to listOf(item("tool")))
        assertTrue(other.pluginMenuItems().isEmpty())
        val toggles = other + mapOf(
            InputMenuToggleSlots.DEFAULT to listOf(item("default")),
            InputMenuToggleSlots.GENERAL to listOf(item("general")),
        )
        assertEquals(listOf("general", "default"), toggles.pluginMenuItems().map { it.id })
    }

    @Test fun sharedPlaceholderPreservesEachPaletteAndDistinguishesBlankFromReset() {
        val dark = ThemeScriptSurface(fillColor = "#121212", placeholder = "原文")
        val original = ThemeScriptAppearance(1, modes = mapOf("dark" to ThemeAppearanceMode(surfaces = mapOf("input" to dark))))
        val shared = original.withSharedInputPlaceholder("想聊点什么？")
        for (mode in listOf("light", "dark")) {
            assertEquals("想聊点什么？", shared.forMode(mode).surfaces.getValue("input").placeholder)
            assertEquals("", shared.withSharedInputPlaceholder("").forMode(mode).surfaces.getValue("input").placeholder)
            assertNull(shared.withSharedInputPlaceholder(null).forMode(mode).surfaces.getValue("input").placeholder)
        }
        assertEquals(dark.copy(placeholder = "想聊点什么？"), shared.forMode("dark").surfaces.getValue("input"))
    }
}
