package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import com.ai.assistance.operit.api.speech.emptySttConfig
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.api.speech.stt.SttServiceFactory.SpeechServiceType
import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory.VoiceServiceType
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SpeechServicesV1Test {
    private fun draft(type: VoiceServiceType) = (newSpeechForm(true, type.name, "语音") as SpeechForm.Read).draft

    @Test fun legacyProfilesDecodeWithoutNamesAndKeepDuplicateExpressions() {
        val old = draft(VoiceServiceType.SIMPLE_TTS).toProfile()
        val raw = Json.encodeToString(old)
        assertFalse(raw.contains("cleanerNames"))
        val profile = Json.decodeFromString<TtsProfile>(raw)
        assertEquals(old.cleanerRegexs, profile.namedRules().map { it.pattern })
        val rules = listOf(SpeechRule("甲", "[0-9]"), SpeechRule("乙", "[0-9]"))
        val restored = Json.decodeFromString<TtsProfile>(Json.encodeToString(profile.withRules(rules)))
        assertEquals(rules, restored.namedRules())
        assertEquals(listOf("乙"), restored.withRules(restored.namedRules().drop(1)).cleanerNames)
    }

    @Test fun blankLegacyRowsDoNotShiftNames() {
        val old = draft(VoiceServiceType.SIMPLE_TTS).profile.copy(
            cleanerNames = listOf("删除", "保留"), cleanerRegexs = listOf(" ", "a+", "b"),
        )
        val saved = TtsProfileDraft(old).toProfile()
        assertEquals(listOf(SpeechRule("保留", "a+"), SpeechRule("", "b")), saved.namedRules())
    }

    @Test fun replacingProviderDoesNotReuseStructuredTextOrConnectionSettings() {
        val old = draft(VoiceServiceType.HTTP_TTS).profile
        val before = TtsProfileDraft(old.copy(speechRate = 2f,
            httpConfig = old.httpConfig.copy(apiKey = "example", urlTemplate = "https://example.org/", requestBody = "body")),
            headers = """{"X-Test":"do not copy"}""", options = """{"a":"1"}""", responsePipeline = """[{"type":"parse_json"}]""")
        assertSame(before, before.withProvider(VoiceServiceType.HTTP_TTS))
        val after = before.withProvider(VoiceServiceType.INWORLD_TTS).toProfile()
        assertEquals(draft(VoiceServiceType.INWORLD_TTS).profile.httpConfig, after.httpConfig)
        assertTrue(after.vitsConfig.options.isEmpty())
        assertEquals(old.cleanerRegexs, after.cleanerRegexs)
        assertEquals(1.5f, after.speechRate, 0f)
        assertEquals("example", before.toProfile().httpConfig.apiKey)
    }

    @Test fun openAIRequiresModelAndKeyEvenForLoopback() {
        val initial = draft(VoiceServiceType.OPENAI_TTS).profile
        val config = initial.httpConfig.copy(urlTemplate = "http://127.0.0.1:9000/v1/audio/speech", voiceId = "test")
        assertFalse(initial.copy(httpConfig = config.copy(apiKey = "example")).readyForSpeech())
        assertFalse(initial.copy(httpConfig = config.copy(modelName = "example")).readyForSpeech())
        assertTrue(initial.copy(httpConfig = config.copy(apiKey = "example", modelName = "example")).readyForSpeech())
    }

    @Test fun newCloudModelsAreBlankAndDeepgramDoesNotRequireSeparateVoice() {
        VoiceServiceType.values().forEach { assertTrue(draft(it).profile.httpConfig.modelName.isEmpty()) }
        val deepgram = draft(VoiceServiceType.DEEPGRAM_TTS).profile
        val config = deepgram.httpConfig.copy(modelName = "aura-2-thalia-en", apiKey = "example")
        assertTrue(deepgram.copy(httpConfig = config).readyForSpeech())
        assertFalse(deepgram.copy(serviceType = VoiceServiceType.ELEVENLABS_TTS, httpConfig = config).readyForSpeech())
        assertFalse(deepgram.copy(serviceType = VoiceServiceType.AZURE_TTS, httpConfig = config.copy(voiceId = "test")).readyForSpeech())
    }

    @Test fun dictationModeAndEmptySttConfigurationComeFromTheSelectedEngine() {
        val local = setOf(SpeechServiceType.SHERPA_NCNN, SpeechServiceType.SHERPA_ONNX)
        SpeechServiceType.values().forEach { type ->
            val config = emptySttConfig(type)
            assertEquals(type in local, type.onDevice)
            assertEquals(type in local, config.endpointUrl.isBlank())
            assertTrue(config.apiKey.isEmpty() && config.modelName.isEmpty())
        }
    }

    @Test fun deepSeekDefaultsAreIsolatedAndNeitherServiceNeedsAModel() {
        val initial = draft(VoiceServiceType.DEEPSEEK_TTS)
        val profile = initial.profile
        assertEquals("stella", profile.httpConfig.voiceId)
        assertFalse(profile.readyForSpeech())
        assertEquals(TtsAdjustmentControls(false, false), initial.adjustmentControls())
        val config = profile.httpConfig.copy(apiKey = "test", voiceId = "tide")
        val active = profile.copy(httpConfig = config)
        assertTrue(active.readyForSpeech())
        assertFalse(active.copy(httpConfig = config.copy(voiceId = "alloy")).readyForSpeech())
        val restored = Json.decodeFromString<TtsProfile>(Json.encodeToString(active))
        assertEquals(config, restored.httpConfig)
        val changed = TtsProfileDraft(restored).withProvider(VoiceServiceType.OPENAI_TTS)
        assertTrue(changed.profile.httpConfig.apiKey.isBlank())
        assertEquals(profile.httpConfig, changed.withProvider(VoiceServiceType.DEEPSEEK_TTS).profile.httpConfig)
        val listen = newSpeechForm(false, "DEEPSEEK_STT", "识别") as SpeechForm.Listen
        assertFalse(listen.ready())
        val audio = listen.profile.httpConfig.copy(apiKey = "test")
        assertTrue(listen.copy(profile = listen.profile.copy(httpConfig = audio)).ready())
        assertFalse(listen.profile.serviceType.onDevice)
    }

    @Test fun wakeInputWritesBothRuntimeKeysAndRejectsInvalidExpressionBeforeMutation() {
        val phrase = stringPreferencesKey("wake_phrase")
        val regex = booleanPreferencesKey("wake_phrase_regex_enabled")
        val prefs = mutablePreferencesOf(phrase to "旧口令")
        WakeWordPreferences.writeWakeInput(prefs, "^新口令$", true)
        assertEquals("旧口令", prefs[stringPreferencesKey("wake_literal_draft")])
        assertEquals("^新口令$", prefs[phrase])
        assertEquals(true, prefs[regex])
        WakeWordPreferences.writeWakeInput(prefs, "旧口令", false)
        assertThrows(IllegalArgumentException::class.java) { WakeWordPreferences.writeWakeInput(prefs, "[", true) }
        assertEquals("^新口令$", prefs[stringPreferencesKey("wake_pattern_draft")])
        assertEquals("旧口令", prefs[phrase])
        assertEquals(false, prefs[regex])
    }

    @Test fun profileSearchIncludesModelAndKeepsNameAllocationIndependent() {
        val entry = SpeechEntry("id", "朗读", "OPENAI_TTS", "voice · 1.00×", true, "read-model")
        assertTrue(entry.matches("MODEL"))
        assertTrue(entry.matches("voice"))
        assertFalse(entry.matches("missing"))
        assertEquals("朗读 3", uniqueSpeechName(entry.name, listOf("朗读", "朗读 2")))
    }
}
