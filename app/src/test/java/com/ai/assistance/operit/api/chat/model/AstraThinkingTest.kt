package com.ai.assistance.operit.api.chat.model
import com.ai.assistance.operit.api.chat.protocol.openai.responses.astra.PersistentReasoning
import com.ai.assistance.operit.api.chat.provider.openai.astra.AstraMedia

import com.ai.assistance.operit.data.collects.LegacyThinkingPresets
import com.ai.assistance.operit.data.collects.ModelThinkingConfigDefaults
import com.ai.assistance.operit.ui.features.management.settings.model.parseThinkingRuleEditors
import com.ai.assistance.operit.ui.features.management.settings.model.serializeThinkingRuleEditors
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AstraThinkingTest {
    private val model = "gpt-6.3-astra"
    private val efforts = listOf("low", "medium", "high", "xhigh", "max")
    private val responses = listOf("OPENAI_RESPONSES", "OPENAI_RESPONSES_GENERIC")
    private val chat = listOf("OPENAI", "OPENAI_GENERIC")

    @Test
    fun requestLogUsesSelectedLevelBeforeProtocolSwitch() {
        for (provider in responses) {
            val snapshot = requestEffortSnapshot(provider, model, "", ModelThinkingConfigDefaults.forProvider(provider), "persistent")
            assertEquals("persistent", snapshot(false, null))
            assertEquals("high", snapshot(true, "high")?.lowercase())
            assertEquals("persistent", snapshot(true, null))
        }
    }

    private fun apply(
        provider: String,
        option: String,
        body: JSONObject = JSONObject(),
        name: String = model,
        rules: String = ModelThinkingConfigDefaults.forProvider(provider),
        clock: Boolean = false,
    ) = ThinkingConfigurationApplier.apply(body, provider, name, "", rules, false, option, enablePersistentClock = clock)

    @Test
    fun customAliasUsesTheWinningActionNotTheOptionNameOrVideoMatcher() {
        val provider = "OPENAI_RESPONSES_GENERIC"
        val modelAlias = "Retail-Long"
        val custom = """{"id":"custom","match":{"modelId":["retail-long"]},"control":"levels","required":true,
            "parameterLabel":"reasoning.effort","options":[{"id":"later","path":"reasoning.experimental.persistent.deadline","value":"24h"}]}"""
        val ordinary = """{"id":"regular","match":{"modelId":["retail-long"]},"control":"levels","required":true,
            "parameterLabel":"reasoning.effort","options":[{"id":"persistent","value":"high"}]}"""
        assertFalse(AstraMedia.matches(modelAlias))
        assertTrue(PersistentReasoning.supportsClock(provider, modelAlias, "", "[$custom,$ordinary]"))
        assertFalse(PersistentReasoning.supportsClock(provider, modelAlias, "", "[$ordinary,$custom]"))
        assertFalse(PersistentReasoning.supportsClock("OPENAI", modelAlias, "", custom))
        assertFalse(PersistentReasoning.supportsClock(provider, modelAlias, "", custom.replace("levels", "toggle_only")))
        val body = JSONObject()
        apply(provider, "later", body, name = modelAlias, rules = custom, clock = true)
        assertEquals("clock", body.getJSONArray("tools").getJSONObject(0).getString("type"))
        val notPersistent = JSONObject()
        apply(provider, "persistent", notPersistent, name = modelAlias, rules = ordinary, clock = true)
        assertFalse(notPersistent.has("tools"))
    }

    @Test
    fun versionSeparatorAndCaseDoNotChangeClockOrFutureModels() {
        for (provider in responses) {
            for (alias in listOf("GPT-6.3-ASTRA", "Gpt-6-3-astra", "relay/GPT-6-3-Astra-2026-12-01")) {
                assertTrue(AstraMedia.matches(alias))
                val request = JSONObject()
                apply(provider, "persistent", request, name = alias, clock = true)
                assertEquals("clock", request.getJSONArray("tools").getJSONObject(0).getString("type"))
                val normal = JSONObject()
                apply(provider, "high", normal, name = alias, clock = true)
                assertFalse(normal.has("tools"))
            }
            for (id in listOf("gpt-6-30-astra", "gpt-6-4-astra", "gpt-6-3-sol", "gpt-6-3-astra-pro")) {
                val rules = ModelThinkingConfigDefaults.forProvider(provider)
                assertFalse(AstraMedia.matches(id))
                assertNull(ThinkingQualityMappingRegistry.resolve(provider, id, "", rules).optionFor("persistent"))
            }
        }
    }

    @Test
    fun fixedLevelsUseProtocolSpecificFieldsAndNeverOfferPro() {
        for (provider in responses + chat) for (level in efforts) {
            val body = JSONObject()
            val mapping = apply(provider, level, body)
            assertTrue(mapping.reasoningRequired)
            assertEquals("low", mapping.resolveOptionId("pro-max"))
            assertFalse(body.has("tools"))
            if (provider in responses) {
                assertEquals(efforts + "persistent", mapping.options.map { it.id })
                val reasoning = body.getJSONObject("reasoning")
                assertEquals(level, reasoning.getString("effort"))
                assertFalse(reasoning.has("mode"))
                assertFalse(reasoning.has("experimental"))
            } else {
                assertEquals(efforts, mapping.options.map { it.id })
                assertEquals(level, body.getString("reasoning_effort"))
                assertFalse(body.has("reasoning"))
            }
        }
    }

    @Test
    fun persistentDoesNotDeclareAClockByDefault() {
        for (provider in responses) {
            val body = JSONObject()
            apply(provider, "persistent", body)
            assertFalse(body.has("tools"))
            assertEquals("24h", body.getJSONObject("reasoning").getJSONObject("experimental")
                .getJSONObject("persistent").getString("deadline"))
            assertEquals("reasoning.encrypted_content", body.getJSONArray("include").getString(0))
            val functions = JSONArray().put(JSONObject().put("type", "function").put("name", "lookup"))
            apply(provider, "persistent", body.put("tools", functions))
            assertEquals(1, body.getJSONArray("tools").length())
            assertEquals("lookup", body.getJSONArray("tools").getJSONObject(0).getString("name"))
        }
    }

    @Test
    fun clockOptInDoesNotAffectFixedEffortOrOlderModels() {
        for (provider in responses) {
            val fixed = JSONObject()
            apply(provider, "xhigh", fixed, clock = true)
            assertFalse(fixed.has("tools"))
            val older = JSONObject()
            apply(provider, "pro-high", older, name = "gpt-6.2-astra", clock = true)
            assertFalse(older.has("tools"))
        }
    }

    @Test
    fun persistentMergesClockAndEncryptedContentWithoutFixedEffort() {
        for (provider in responses) {
            val body = JSONObject("""{"tools":[{"type":"function","name":"lookup"}],"include":["message.output_text.logprobs"],"reasoning":{"mode":"pro","effort":"max"},"reasoning_effort":"high","truncation":"auto"}""")
            repeat(2) { apply(provider, "persistent", body, clock = true) }
            val reasoning = body.getJSONObject("reasoning")
            assertEquals("24h", reasoning.getJSONObject("experimental").getJSONObject("persistent").getString("deadline"))
            assertFalse(reasoning.has("effort"))
            assertFalse(reasoning.has("mode"))
            assertFalse(body.has("reasoning_effort"))
            assertFalse(body.has("truncation"))
            assertFalse(body.has("background"))
            val tools = body.getJSONArray("tools")
            assertEquals(2, tools.length())
            assertEquals("lookup", tools.getJSONObject(0).getString("name"))
            assertEquals("clock", tools.getJSONObject(1).getString("type"))
            assertEquals(2, body.getJSONArray("include").length())
            assertEquals("reasoning.encrypted_content", body.getJSONArray("include").getString(1))
        }
    }

    @Test
    fun editorRoundTripPreservesPersistentAction() {
        val rules = ModelThinkingConfigDefaults.forProvider(responses.first())
        val saved = serializeThinkingRuleEditors(parseThinkingRuleEditors(rules), rules)
        ThinkingQualityMappingRegistry.validateConfigurations(saved)
        val body = JSONObject()
        apply(responses.first(), "persistent", body, rules = saved, clock = true)
        assertEquals("clock", body.getJSONArray("tools").getJSONObject(0).getString("type"))
        assertFalse(body.getJSONObject("reasoning").has("effort"))
    }

    @Test
    fun oldGenerationsAndUnrelatedModelsKeepTheirRules() {
        for (name in listOf("gpt-6-astra", "gpt-6.1-sol", "gpt-6.2-astra", "gpt-6.2-sol")) {
            val body = JSONObject()
            val mapping = apply(responses.first(), "pro-max", body, name)
            assertEquals(efforts + efforts.map { "pro-$it" }, mapping.options.map { it.id })
            assertEquals("pro", body.getJSONObject("reasoning").getString("mode"))
        }
        assertEquals(6, apply(responses.first(), "low", name = "openai/$model-2026-12-12").options.size)
        for (name in listOf("$model-pro", "gpt-6.3-sol", "gpt-6x3-astra", "$model-extra")) {
            assertEquals(ThinkingQualityControl.UNSUPPORTED, apply(responses.first(), "low", name = name).control)
        }
    }

    @Test
    fun migrationOnlyChangesUnmodifiedVersionSevenAndNinePresets() {
        for (provider in responses + chat) {
            val current = ModelThinkingConfigDefaults.forProvider(provider)
            val previous = JSONArray(current)
            for (i in previous.length() - 1 downTo 0) {
                val rule = previous.getJSONObject(i)
                when (rule.getString("id").substringAfterLast('-')) {
                    "terra", "luna" -> previous.remove(i)
                }
                if (rule.getString("id").endsWith("latest-optional")) {
                    rule.put("name", "GPT-5.6 Luna / Sol / Terra · GPT-6 Luna / Sol · 6.1 Terra")
                    val ids = listOf("gpt-5.6-luna", "gpt-6-luna", "gpt-5.6-sol", "gpt-5.6-terra", "gpt-6-sol", "gpt-6.1-terra")
                    rule.getJSONObject("match").put("lastSegmentRegex", JSONArray(ids.map {
                        "^(?:" + it.replace(".", "[.]") + "(?:-[0-9]{4}-[0-9]{2}-[0-9]{2})?)$"
                    }))
                }
            }
            assertEquals(current, LegacyThinkingPresets.replacementFromVersionNine(provider, previous.toString()))
            val custom = JSONArray(previous.toString()).apply { getJSONObject(0).put("name", "custom") }
            assertNull(LegacyThinkingPresets.replacementFromVersionNine(provider, custom.toString()))
            val index = (0 until previous.length()).single { previous.getJSONObject(it).getString("id").endsWith("astra-63") }
            previous.remove(index)
            assertEquals(current, LegacyThinkingPresets.replacementFromVersionSeven(provider, previous.toString()))
            previous.getJSONObject(0).put("name", "custom")
            for (untouched in listOf(previous.toString(), current, "[]", "", "invalid")) {
                assertNull(LegacyThinkingPresets.replacementFromVersionSeven(provider, untouched))
            }
        }
    }
}
