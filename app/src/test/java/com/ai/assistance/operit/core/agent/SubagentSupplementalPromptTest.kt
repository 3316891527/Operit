package com.ai.assistance.operit.core.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SubagentSupplementalPromptTest {
    private val preset = SubagentPreset(id = "research", name = "Research", description = "Review sources", systemPrompt = "全局预设")
    private val model = SubagentModel(id = "model-a", configId = "profile-a", modelName = "shared-name", capabilities = "Analyze documents")

    @Test
    fun blankPromptPreservesLegacyTemplate() {
        assertEquals("全局预设\n\n执行规则", composeSubagentSystemPrompt(preset, model, "执行规则"))
        assertEquals("全局预设\n\n执行规则", composeSubagentSystemPrompt(preset, model.copy(supplementalPrompt = " \n\t"), "执行规则"))
    }

    @Test
    fun promptFollowsSelectedPresetInWorkAndReport() {
        val selected = model.copy(supplementalPrompt = "先给结论。\n再列证据。")
        assertEquals("全局预设\n\n先给结论。\n再列证据。\n\n执行规则", composeSubagentSystemPrompt(preset, selected, "执行规则"))
        assertEquals("全局预设\n\n先给结论。\n再列证据。\n\n报告规则", composeSubagentSystemPrompt(preset, selected, "报告规则"))
        val secondPreset = preset.copy(id = "code", systemPrompt = "代码审阅预设")
        assertEquals("代码审阅预设\n\n先给结论。\n再列证据。\n\n执行规则", composeSubagentSystemPrompt(secondPreset, selected, "执行规则"))
        assertEquals("全局预设", preset.systemPrompt)
    }

    @Test
    fun promptIsScopedToTheSpecificModelEntry() {
        val selected = model.copy(supplementalPrompt = "仅配置 A 的这个型号可见")
        val sameNameInAnotherProfile = model.copy(id = "model-b", configId = "profile-b", supplementalPrompt = "配置 B 的提示词")
        val differentNameInSameProfile = model.copy(id = "model-c", modelName = "another-name")
        assertEquals("全局预设\n\n仅配置 A 的这个型号可见\n\n执行规则", composeSubagentSystemPrompt(preset, selected, "执行规则"))
        assertEquals("全局预设\n\n配置 B 的提示词\n\n执行规则", composeSubagentSystemPrompt(preset, sameNameInAnotherProfile, "执行规则"))
        assertEquals("全局预设\n\n执行规则", composeSubagentSystemPrompt(preset, differentNameInSameProfile, "执行规则"))
    }

    @Test
    fun promptAcceptsTheInclusiveLengthLimit() {
        model.copy(supplementalPrompt = "a".repeat(MAX_SUBAGENT_SUPPLEMENTAL_PROMPT_LENGTH)).validate()
        assertThrows(IllegalArgumentException::class.java) {
            model.copy(supplementalPrompt = "a".repeat(MAX_SUBAGENT_SUPPLEMENTAL_PROMPT_LENGTH + 1)).validate()
        }
    }
}
