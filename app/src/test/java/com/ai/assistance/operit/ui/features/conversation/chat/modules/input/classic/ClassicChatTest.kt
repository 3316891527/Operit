package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.classic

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
}
