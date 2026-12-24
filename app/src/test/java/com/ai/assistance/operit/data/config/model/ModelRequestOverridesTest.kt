package com.ai.assistance.operit.data.config.model

import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.data.collects.ModelThinkingConfigDefaults
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.formatChatModelContext
import com.ai.assistance.operit.ui.features.management.settings.model.buildModelConfigPreview
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ModelRequestOverridesTest {
    private val astra = "relay/GPT-6-3-Astra"
    private val base = ModelConfigData(id = "profile", name = "Responses", modelName = "plain,$astra",
        apiProviderType = ApiProviderType.OPENAI_RESPONSES, apiEndpoint = "https://example.invalid/v1/responses",
        thinkingConfigurations = ModelThinkingConfigDefaults.forProvider("OPENAI_RESPONSES"),
        enableStreamOutput = true, customHeaders = """{"X-A":"a","X-B":"b"}""")

    @Test fun roundTripKeepsExplicitFalseHeaderTombstoneAndOriginalId() {
        val profile = base.withOverride(astra, RequestOverrides(stream = false, clock = true, threshold = .75f,
            headers = mapOf("x-a" to null, "x-b" to "replacement", "X-C" to "sample-private")))
        val loaded = Json.decodeFromString<ModelConfigData>(Json.encodeToString(profile)).copy(
            modelName = "$astra,plain", contextLength = 256f)
        val actual = loaded.atBinding(1, astra)
        assertEquals(astra, actual.modelName)
        assertFalse(actual.enableStreamOutput)
        assertTrue(actual.modelOverrides.isEmpty())
        assertSame(actual, actual.forModel(astra))
        assertTrue(loaded.forModel("plain").modelOverrides.isEmpty())
        assertTrue(actual.enablePersistentClock)
        assertEquals(256f, actual.contextLength)
        assertEquals(.75f, actual.summaryTokenThreshold)
        assertEquals(mapOf("x-b" to "replacement", "X-C" to "sample-private"), parseRequestHeaders(actual.customHeaders))
        assertFalse(buildModelConfigPreview(loaded).contains("sample-private"))
        assertEquals(base.customHeaders, loaded.forModel("plain").customHeaders)
        assertTrue(loaded.withOverride(astra, RequestOverrides()).modelOverrides.isEmpty())
        assertTrue(loaded.copy(modelName = "plain").normalizeOverrides().modelOverrides.isEmpty())
    }

    @Test fun migrateOnlyExistingMatchedModelsAndDoNotReuseAuthorization() {
        val migrated = base.copy(enablePersistentClock = true).normalizeOverrides()
        assertFalse(migrated.enablePersistentClock)
        assertEquals(setOf(astra), migrated.modelOverrides.keys)
        assertTrue(migrated.forModel(astra).enablePersistentClock)
        val expanded = migrated.copy(modelName = "$astra,plain,gpt-6.3-astra").normalizeOverrides()
        assertFalse(expanded.forModel("gpt-6.3-astra").enablePersistentClock)
        assertFalse(expanded.copy(apiEndpoint = "https://other.invalid").onTargetEdited(expanded).forModel(astra).enablePersistentClock)
        assertFalse(expanded.copy(thinkingConfigurations = "[]").normalizeOverrides().onTargetEdited(expanded).forModel(astra).enablePersistentClock)
        assertFalse(base.copy(apiProviderTypeId = "OPENAI").supportsModelClock(astra))
    }

    @Test fun modelOverridesStayIsolatedAndDisappearWhenTheirTargetChanges() {
        val source = base.copy(walletProtocol = WalletProtocol.SUB2API.name).withOverride(astra, RequestOverrides(
            images = true, audio = false, video = true, tools = false, maximum = 96f,
            summary = true, byCount = true, messages = 7, clock = true,
            headers = mapOf("X-Mode" to "private", "x-b" to null),
        ))
        val selected = source.atBinding(0, astra)
        assertTrue(selected.enableDirectImageProcessing)
        assertFalse(selected.enableDirectAudioProcessing)
        assertTrue(selected.enableDirectVideoProcessing)
        assertFalse(selected.enableToolCall)
        assertTrue(selected.enableSummary && selected.enableSummaryByMessageCount)
        assertEquals(7, selected.summaryMessageCountThreshold)
        assertEquals(96f, selected.contextLength)
        assertEquals(96f, selected.maxContextLength)
        val moved = source.copy(apiEndpoint = "https://new.invalid/v1").onTargetEdited(source)
        assertEquals("", moved.walletProtocol)
        assertTrue(moved.overridesFor(astra).headers.isEmpty())
        assertFalse(moved.forModel(astra).enablePersistentClock)
        assertTrue(moved.forModel(astra).enableDirectVideoProcessing)
        val changed = source.copy(apiProviderTypeId = "OPENAI").onTargetEdited(source)
        assertTrue(changed.modelOverrides.isEmpty())
        assertEquals("", changed.walletProtocol)
        assertTrue(runCatching { RequestOverrides(headers = mapOf("X-Test" to "bad\nvalue")) }.isFailure)
        assertTrue(runCatching { RequestOverrides(headers = mapOf("A" to null, "a" to "1")) }.isFailure)
    }

    @Test fun walletRequestOnlyUsesOneCredentialAndTheSelectedHttpsHost() {
        val profile = base.copy(walletProtocol = WalletProtocol.SUB2API.name,
            apiEndpoint = "https://example.invalid:8443/v1/responses?secret=not-for-wallet#fragment"
        ).withApiKeys(listOf(ApiKeyInfo("empty", " "), ApiKeyInfo("a", "example-a"), ApiKeyInfo("b", "example-b")))
        val request = ProviderWallet.request(profile)
        assertEquals("https://example.invalid:8443/v1/usage", request.url.toString())
        assertEquals("Bearer example-a", request.header("Authorization"))
        assertNull(request.header("X-A"))
        assertTrue(runCatching { ProviderWallet.request(profile.copy(apiEndpoint = "http://example.invalid")) }.isFailure)
        assertTrue(runCatching { ProviderWallet.request(profile.copy(apiEndpoint = "https://other@example.invalid")) }.isFailure)
        assertTrue(runCatching { ProviderWallet.request(profile.withApiKeys(emptyList())) }.isFailure)
    }

    @Test fun selectorHintsResolveEachModelByIdAndKeepExplicitZero() {
        val config = base.copy(contextLength = 500f, maxContextLength = 1200f, enableToolCall = true)
            .withOverride(astra, RequestOverrides(stream = false, tools = false, maximum = 128f))
        val summary = config.copy(modelName = "$astra,plain").toCatalogSummary("group", null)
        assertEquals(0, summary.capabilitiesFor(astra))
        assertEquals(128f, summary.contextKFor(astra), 0f)
        assertEquals(RequestCapability.STREAM or RequestCapability.TOOLS, summary.capabilitiesFor("plain"))
        assertEquals(500f, summary.contextKFor("plain"), 0f)
        assertEquals(setOf(astra), summary.modelContextsK.keys)
        val other = config.copy(id = "other", modelOverrides = emptyMap(), contextLength = 64f)
            .toCatalogSummary("group", null)
        assertEquals(64f, other.contextKFor(astra), 0f)
        assertTrue(other.modelContextsK.isEmpty())
        assertEquals(config.capabilityMask(), other.capabilitiesFor(astra))
        val encoded = Json.encodeToString(summary)
        assertFalse(encoded.contains("modelContextsK") || encoded.contains("defaultContextK"))
    }

    @Test fun selectorUsesActiveWindowNotSummaryThresholdOrUnselectedMaximum() {
        val config = base.copy(contextLength = 128f, maxContextLength = 1500f, summaryTokenThreshold = .5f)
            .withOverride(astra, RequestOverrides(context = 256f, maximum = 1005f, clock = true))
        val normal = config.toCatalogSummary(null, null)
        val maximum = config.copy(enableMaxContextMode = true).toCatalogSummary(null, null)
        assertEquals(256f, normal.contextKFor(astra), 0f)
        assertEquals(1005f, maximum.contextKFor(astra), 0f)
        assertEquals(1500f, maximum.contextKFor("plain"), 0f)
        assertEquals(config.modelCapabilityMasks().getValue(astra), maximum.capabilitiesFor(astra))
        assertTrue(maximum.capabilitiesFor(astra) and RequestCapability.CLOCK != 0)
    }

    @Test fun contextLabelsUseCountsAndLowercaseKOnly() {
        assertEquals("512", formatChatModelContext(.5f))
        assertEquals("1023", formatChatModelContext(1023f / 1024f))
        assertEquals("1k", formatChatModelContext(1f))
        assertEquals("1.25k", formatChatModelContext(1.25f))
        assertEquals("500k", formatChatModelContext(500f))
        assertEquals("1005k", formatChatModelContext(1005f))
        assertEquals("2048k", formatChatModelContext(2048f))
    }

    @Test fun enabledIconsFollowEffectiveSettingsNotTheNumberOfCustomizations() {
        val profile = base.copy(enableStreamOutput = true, enableToolCall = true,
            enableDirectImageProcessing = true, enableDirectAudioProcessing = true, enableDirectVideoProcessing = true)
        val visible = RequestCapability.STREAM or RequestCapability.TOOLS or RequestCapability.IMAGE
        val full = visible or RequestCapability.AUDIO or RequestCapability.VIDEO
        assertEquals(full, profile.capabilityMask())
        assertTrue(profile.modelCapabilityMasks().isEmpty())
        val edited = profile.withOverride(astra, RequestOverrides(audio = false, video = false, messages = 8))
        assertEquals(visible, edited.modelCapabilityMasks().getValue(astra))
        assertEquals(full, edited.modelCapabilityMasks()["plain"] ?: edited.capabilityMask())
        val changed = edited.copy(enableStreamOutput = false, modelName = "$astra,plain")
        assertEquals(RequestCapability.TOOLS or RequestCapability.IMAGE, changed.modelCapabilityMasks().getValue(astra))
        val off = profile.withOverride(astra, RequestOverrides(stream = false, tools = false,
            images = false, audio = false, video = false))
        assertEquals(0, off.modelCapabilityMasks().getValue(astra))
        val clock = edited.withOverride(astra, RequestOverrides(clock = true))
        assertEquals(full or RequestCapability.CLOCK, clock.modelCapabilityMasks().getValue(astra))
        assertEquals(full, clock.capabilityMask())

        // 切换供应商时，只有当前协议适用的专属开关可见。
        fun providerMask(provider: ApiProviderType) = profile.copy(
            apiProviderType = provider, apiProviderTypeId = provider.name,
            enableGoogleSearch = true, enableCodexWebSearch = true, enableClaude1hPromptCache = true,
        ).capabilityMask()
        assertEquals(visible or RequestCapability.CODEX_SEARCH, providerMask(ApiProviderType.OPENAI_CODEX))
        assertEquals(visible, providerMask(ApiProviderType.ANTIGRAVITY))
        assertEquals(full or RequestCapability.GOOGLE_SEARCH, providerMask(ApiProviderType.GEMINI_GENERIC))
        assertEquals(full or RequestCapability.CLAUDE_CACHE, providerMask(ApiProviderType.ANTHROPIC))
    }

    @Test fun walletRoundsOnlyTheDisplayedValueToTwoDecimals() {
        fun wallet(amount: String) = WalletAmount(amount.toBigDecimal(), "USD")
        assertEquals("$0.00", wallet("0").display())
        assertEquals("$1.20", wallet("1.2").display())
        assertEquals("$1.79", wallet("1.7949").display())
        assertEquals("$1.80", wallet("1.795").display())
        assertEquals("−$1.80", wallet("-1.795").display())
        assertEquals("$0.00", wallet("-0.0001").display())
        assertTrue(wallet("0.0001").positive)
        assertFalse(wallet("-0.0001").positive)
        assertEquals("CNY 8.50", WalletAmount("8.5".toBigDecimal(), "CNY").display())
    }

    @Test fun walletReadsAccountRatherThanLimits() {
        fun read(json: String) = ProviderWallet.parse(WalletProtocol.SUB2API, JSONObject(json))
        assertNull(read("""{"mode":"quota_limited","remaining":99,"rate_limits":[{"window":"5h","limit":100}]}"""))
        assertEquals("$1.79", read("""{"balance":1.79,"remaining":20}""")?.display())
        assertEquals(true, read("""{"data":{"balance":"0.0001"}}""")?.positive)
        assertEquals(false, read("""{"balance":0}""")?.positive)
        assertEquals(false, read("""{"balance":-0.02}""")?.positive)
        assertNull(ProviderWallet.parse(WalletProtocol.NEW_API, JSONObject("""{"data":{"total_available":500000}}""")))
        assertEquals("$2.00", ProviderWallet.parse(WalletProtocol.NEW_API,
            JSONObject("""{"data":{"user_quota":{"total_available":1000000}}}"""))?.display())
        assertNull(ProviderWallet.parse(WalletProtocol.CREDIT_GRANTS, JSONObject("""{"hard_limit_usd":100}""")))
        assertNull(ProviderWallet.parse(WalletProtocol.CREDIT_GRANTS, JSONObject("""{"total_available":99}""")))
        assertEquals("$2.50", ProviderWallet.parse(WalletProtocol.CREDIT_GRANTS,
            JSONObject("""{"object":"credit_summary","total_available":"2.5"}"""))?.display())
        assertNull(read("""{"balance":100,"unit":"TOKEN"}"""))
        assertEquals("$7.25", read("""{"mode":"unrestricted","remaining":7.25}""")?.display())
        assertEquals("−$0.02", read("""{"balance":-0.02}""")?.display())
        assertTrue(runCatching { read("""{"data":{"success":false,"balance":0}}""") }.isFailure)
        assertTrue(runCatching { read("""{"success":false,"balance":0}""") }.isFailure)
    }

    @Test fun onlyFirstEnabledCredentialDeterminesTheWallet() {
        val a = ApiKeyInfo("a", "example-a")
        val b = ApiKeyInfo("b", "example-b")
        val source = base.copy(walletProtocol = WalletProtocol.SUB2API.name)
        assertNull(source.withApiKeys(listOf(a.copy(isEnabled = false))).walletIdentity())
        val single = source.withApiKeys(listOf(a)).walletIdentity()
        assertNotNull(single)
        assertEquals(single, source.withApiKeys(listOf(a, b)).walletIdentity())
        assertEquals(single, source.withApiKeys(listOf(b.copy(isEnabled = false), a)).walletIdentity())
        assertNotEquals(single, source.withApiKeys(listOf(b, a)).walletIdentity())
    }
}
