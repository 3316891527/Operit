package com.ai.assistance.operit.api.chat.model

import com.ai.assistance.operit.api.chat.protocol.gemini.applyGeminiThinkingConfiguration
import com.ai.assistance.operit.data.collects.ModelThinkingConfigDefaults
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderReasoningLevelsTest {
    private val base = listOf("low", "medium", "high")
    private val full = base + listOf("xhigh", "max")

    private fun mapping(provider: String, model: String, endpoint: String = "") =
        ThinkingQualityMappingRegistry.resolve(provider, model, endpoint, ModelThinkingConfigDefaults.forProvider(provider))

    private fun body(provider: String, model: String, option: String, enabled: Boolean = true, endpoint: String = "") =
        JSONObject().also {
            ThinkingConfigurationApplier.apply(
                it, provider, model, endpoint, ModelThinkingConfigDefaults.forProvider(provider), enabled, option,
            )
        }

    private fun required(provider: String, model: String, levels: List<String>, endpoint: String = "") {
        val rule = mapping(provider, model, endpoint)
        assertTrue(model, rule.reasoningRequired)
        assertEquals(model, levels, rule.options.map { it.id })
        for (level in levels) {
            val request = body(provider, model, level, enabled = false, endpoint = endpoint)
            assertEquals(model, level, request.getString("reasoning_effort"))
            assertFalse(request.has("reasoning"))
        }
    }

    @Test
    fun openAiDirectModelsKeepAllStandardLevelsAndExplicitOff() {
        for (model in listOf("gpt-5.6-sol", "gpt-5.6-terra", "gpt-5.6-luna", "gpt-6-luna", "gpt-6.1-terra")) {
            for (provider in listOf("OPENAI", "OPENAI_GENERIC", "OPENAI_RESPONSES", "OPENAI_RESPONSES_GENERIC")) {
                val rule = mapping(provider, model)
                assertFalse(rule.reasoningRequired)
                assertEquals(full, rule.options.map { it.id }.filterNot { it.startsWith("pro-") })
                for (level in full + "none") {
                    val request = body(provider, model, level, enabled = level != "none")
                    if (provider.startsWith("OPENAI_RESPONSES")) {
                        assertEquals(level, request.getJSONObject("reasoning").getString("effort"))
                        assertFalse(request.has("reasoning_effort"))
                    } else {
                        assertEquals(level, request.getString("reasoning_effort"))
                    }
                }
            }
        }
    }

    @Test
    fun heliumUsesNamedLevelsIncludingMinimalAndXhighButNotBudgetOrOff() {
        val levels = listOf("MINIMAL", "LOW", "MEDIUM", "HIGH", "XHIGH")
        for (provider in listOf("GOOGLE", "GEMINI_GENERIC")) {
            val rule = mapping(provider, "models/gemini-helium")
            assertTrue(rule.reasoningRequired)
            assertEquals(levels, rule.options.map { it.id })
            for (level in levels) {
                val request = JSONObject()
                applyGeminiThinkingConfiguration(
                    request, provider, "gemini-helium", "", ModelThinkingConfigDefaults.forProvider(provider), true, level,
                )
                val thinking = request.getJSONObject("generationConfig").getJSONObject("thinkingConfig")
                assertEquals(level, thinking.getString("thinkingLevel"))
                assertTrue(thinking.getBoolean("includeThoughts"))
                assertFalse(thinking.has("thinkingBudget"))
            }
            assertEquals(ThinkingQualityControl.UNSUPPORTED, mapping(provider, "gemini-4-helium").control)
            assertFalse(mapping(provider, "gemini-4-neon").options.any { it.id == "MINIMAL" })
        }
    }

    @Test
    fun mistralFiveAliasesDoNotChangeLargeFourOrMatchUnknownVariants() {
        for (size in listOf("flash", "nano")) {
            for (prefix in listOf("mistral-5", "mistral-5-0")) {
                required("MISTRAL", "$prefix-$size", listOf("low", "high", "max"))
            }
        }
        required("MISTRAL", "mistral-large-4", base)
        assertEquals(0, body("MISTRAL", "mistral-5-nano-other", "max").length())
    }

    @Test
    fun stepPlanAndMeteredAccessDistinguishPreviewFromStepFive() {
        for (host in listOf("api.stepfun.com", "api.stepfun.ai")) {
            val pay = "https://$host/v1/chat/completions"
            val plan = "https://$host/step_plan/v1/chat/completions"
            for (endpoint in listOf(pay, plan)) {
                required("STEPFUN", "step-5", full, endpoint)
                required("STEPFUN", "step-3.7-flash", base, endpoint)
                for (model in listOf("step-3.5-flash", "step-3.5-flash-2603")) {
                    required("STEPFUN", model, listOf("low", "high"), endpoint)
                }
            }
            required("STEPFUN", "step-5-preview", base, pay)
            assertEquals(0, body("STEPFUN", "step-5-preview", "high", endpoint = plan).length())
        }
        assertEquals(0, body("STEPFUN", "step-5-other", "high").length())
    }

    @Test
    fun longCatOnlyTogglesThinkingWithoutInventingBudgets() {
        for (model in listOf("LongCat-2.5", "LongCat-2.6-Flash-Preview")) {
            assertEquals(ThinkingQualityControl.TOGGLE_ONLY, mapping("LONGCAT", model).control)
            for (enabled in listOf(false, true)) {
                val request = body("LONGCAT", model, "", enabled)
                assertEquals(if (enabled) "enabled" else "disabled", request.getJSONObject("thinking").getString("type"))
                assertFalse(request.has("reasoning_effort"))
                assertFalse(request.has("thinking_budget"))
            }
        }
    }

    @Test
    fun hostedModelsUseTheirOwnCatalogAndNamespace() {
        for (size in listOf("20b", "120b")) {
            required("GROQ", "openai/gpt-oss-$size", base)
            required("OLLAMA_CLOUD", "gpt-oss:$size", base)
        }
        required("GROQ", "meta-models/muse-spark-open", base + "xhigh")
        val qwen = "qwen/qwen3.8-27b"
        assertEquals(base, mapping("GROQ", qwen).options.map { it.id })
        assertEquals("none", body("GROQ", qwen, "high", enabled = false).getString("reasoning_effort"))
        assertEquals("medium", body("GROQ", qwen, "medium").getString("reasoning_effort"))
        assertEquals(0, body("GROQ", "other/gpt-oss-20b", "medium").length())
        assertEquals(0, body("OLLAMA_CLOUD", "gpt-oss:custom", "medium").length())
        assertEquals(0, body("GROQ", "step-5", "max").length())
    }
}
