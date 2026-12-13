package com.ai.assistance.operit.core.agent

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class SubagentConfigurationCompatibilityTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun legacyConfigurationWithoutSupplementalPromptStillLoads() {
        val legacy = """
            {
              "presets":[{"id":"general","name":"General","description":"Assist","systemPrompt":"预设提示词"}],
              "models":[{"id":"m","configId":"config","modelName":"model","capabilities":"Review code","limitations":"Prefer smaller diffs","enabled":false}],
              "autoArchiveCompleted":false,
              "limits":{"maxRunning":5,"maxPerChat":3,"executionTimeoutMinutes":30,"maxDepth":2}
            }
        """.trimIndent()
        val decoded = json.decodeFromString<SubagentConfiguration>(legacy)
        assertEquals("预设提示词", decoded.presets.single().systemPrompt)
        assertEquals(SubagentModel("m", "config", "model", "Review code", "Prefer smaller diffs", false), decoded.models.single())
        assertEquals(false, decoded.autoArchiveCompleted)
        assertEquals(SubagentLimits(5, 3, 30, 2), decoded.limits)
    }

    @Test
    fun perModelPromptsRoundTripIndependently() {
        val model = SubagentModel(id = "m1", configId = "profile-a", modelName = "shared-name", capabilities = "Review", supplementalPrompt = "提示 A")
        val configuration = SubagentConfiguration(
            presets = listOf(SubagentPreset(id = "p", name = "Review", description = "Review", systemPrompt = "全局预设")),
            models = listOf(
                model,
                model.copy(id = "m2", configId = "profile-b", supplementalPrompt = "提示 B"),
                model.copy(id = "m3", modelName = "different-name", supplementalPrompt = ""),
            ),
        )
        assertEquals(configuration, json.decodeFromString<SubagentConfiguration>(json.encodeToString(configuration)))
    }
}
