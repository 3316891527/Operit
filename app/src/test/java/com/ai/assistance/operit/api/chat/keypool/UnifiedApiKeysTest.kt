package com.ai.assistance.operit.api.chat.keypool

import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedApiKeysTest {
    private val config = ModelConfigData(id = "test", name = "测试配置")
    private val first = ApiKeyInfo("first", "fake-first", "测试条目", usageCount = 17, lastUsed = 13)
    private val unavailable = ApiKeyInfo(
        "second", "fake-second", availabilityStatus = ApiKeyAvailabilityStatus.UNAVAILABLE, errorCount = 2,
    )

    @Test
    fun legacySingleAndEmptyHaveStableDistinctModes() {
        assertTrue(config.apiKeys.isEmpty())
        val legacy = config.copy(apiKey = "fake-single")
        assertEquals(legacy.apiKeys.single(), legacy.copy(name = "新名称").apiKeys.single())
        assertEquals("fake-single", legacy.apiKeys.single().key)
        assertTrue(legacy.apiKeys.single().isEnabled)
        assertFalse(legacy.usesApiKeyPool)
    }

    @Test
    fun inactiveLegacyPoolIsKeptWithoutActivatingItsRecords() {
        val legacy = config.copy(apiKey = "fake-single", apiKeyPool = listOf(first, unavailable))
        val keys = legacy.apiKeys
        assertEquals(listOf("fake-single", first.key, unavailable.key), keys.map { it.key })
        assertEquals(listOf(first.copy(isEnabled = false), unavailable.copy(isEnabled = false)), keys.drop(1))
        assertEquals(listOf(keys.first()), ApiKeyFormatValidator.usableKeys(legacy))
        assertTrue(legacy.usesApiKeyPool)
    }

    @Test
    fun activeLegacyPoolKeepsItsMarksAndDoesNotExposeTheParkedSingleKey() {
        val legacy = config.copy(apiKey = "fake-parked", useMultipleApiKeys = true,
            apiKeyPool = listOf(first.copy(isEnabled = false), unavailable))
        val keys = legacy.apiKeys
        assertEquals(listOf(first.copy(isEnabled = false), unavailable), keys.take(2))
        assertEquals("fake-parked", keys.last().key)
        assertFalse(keys.last().isEnabled)
        assertFalse(ApiKeyFormatValidator.hasUsableKey(legacy))
        assertTrue(legacy.usesApiKeyPool)
    }

    @Test
    fun legacyProviderWithoutPoolCapabilityKeepsItsActualSingleKey() {
        val legacy = config.copy(apiKey = "fake-single", useMultipleApiKeys = true,
            apiProviderTypeId = ApiProviderType.OPENAI_LOCAL.name, apiKeyPool = listOf(first))
        assertEquals(listOf("fake-single"), ApiKeyFormatValidator.usableKeys(legacy).map { it.key })
        assertEquals(first.copy(isEnabled = false), legacy.apiKeys.last())
    }

    @Test
    fun disabledSingleIsSavedButNotPassedToLegacyOrRuntimeReaders() {
        val sole = first.copy(isEnabled = false, availabilityStatus = ApiKeyAvailabilityStatus.AVAILABLE)
        val unified = config.withApiKeys(listOf(sole))
        assertEquals(listOf(sole), unified.apiKeys)
        assertFalse(unified.usesApiKeyPool)
        assertEquals("", unified.apiKey)
        assertEquals(listOf(sole), unified.apiKeyPool)
        assertEquals(emptyList<ApiKeyInfo>(), ApiKeyFormatValidator.usableKeys(unified))
        assertEquals(unified, unified.withLegacyApiKey(""))
    }

    @Test
    fun savedCountDoesNotChangeWhenDisablingAndPoolReturnsNoCredentials() {
        val disabled = listOf(first.copy(isEnabled = false), unavailable.copy(isEnabled = false))
        val configWithDisabledKeys = config.withApiKeys(disabled)
        assertTrue(configWithDisabledKeys.usesApiKeyPool)
        assertFalse(ApiKeyFormatValidator.hasUsableKey(configWithDisabledKeys))
        val pick = ApiKeyPoolSelector.select(
            pool = configWithDisabledKeys.apiKeys,
            currentIndex = 0,
            excludedIds = emptySet(),
            nowMs = 0L,
            model = "fake-model",
            cooldownUntilMs = { _, _ -> 0L },
        )
        assertEquals(ApiKeyPick.Exhausted("empty_or_disabled"), pick)
    }

    @Test
    fun explicitUnifiedEmptyAndUnrelatedCopyCannotResurrectLegacyFields() {
        val stale = config.withApiKeys(emptyList()).copy(apiKey = "fake-legacy", useMultipleApiKeys = true,
            apiKeyPool = listOf(first))
        assertTrue(stale.apiKeys.isEmpty())
        assertTrue(stale.copy(modelName = "fake-model").apiKeys.isEmpty())
        assertEquals("", stale.withApiKeys(stale.apiKeys).apiKey)
    }

    @Test
    fun duplicateCredentialTextDoesNotDiscardDistinctPoolRecords() {
        val duplicate = unavailable.copy(key = first.key)
        val legacy = config.copy(useMultipleApiKeys = true, apiKey = first.key, apiKeyPool = listOf(first, duplicate))
        assertEquals(listOf(first, duplicate), legacy.apiKeys)
        assertEquals(listOf(first, duplicate), legacy.withApiKeys(legacy.apiKeys).apiKeys)
    }

    @Test
    fun legacyWritesInPoolModeKeepExistingSelectionAndDoNotAccumulateDuplicates() {
        val existing = config.withApiKeys(listOf(first, unavailable))
        val updated = existing.withLegacyApiKey("fake-parked")
        assertEquals(existing.apiKeys, updated.apiKeys.take(2))
        assertFalse(updated.apiKeys.last().isEnabled)
        assertEquals(updated, updated.withLegacyApiKey("fake-parked"))
        assertEquals(updated, updated.withLegacyApiKey(""))
    }

    @Test
    fun legacyProviderChangeDoesNotReusePreviousKeysOrHeaders() {
        val original = config.copy(customHeaders = """{"X-Test":"value"}""").withApiKeys(listOf(first, unavailable))
        val changed = original.withLegacyProviderKey(ApiProviderType.OPENAI.name, first.key)
        assertTrue(changed.apiKeys.isEmpty())
        assertEquals("{}", changed.customHeaders)
        val replacement = original.withLegacyProviderKey(ApiProviderType.OPENAI.name, "fake-replacement")
        assertEquals("fake-replacement", replacement.apiKeys.single().key)
        assertEquals(original, original.withLegacyProviderKey(original.apiProviderTypeId, ""))
    }
}
