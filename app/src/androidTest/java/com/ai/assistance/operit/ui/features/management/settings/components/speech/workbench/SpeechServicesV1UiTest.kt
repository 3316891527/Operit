package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpeechServicesV1UiTest {
    @get:Rule val compose = createComposeRule()
    private fun label(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)
    private val first = SpeechEntry("a", "Alpha", "SIMPLE_TTS", "", true, "")
    private val second = SpeechEntry("b", "Beta", "SIMPLE_TTS", "", true, "")

    @Test fun transparentContentUsesOnSurfaceEvenWhenTheParentSuppliesBlack() {
        val dark = darkColorScheme(primary = Color(0xFFA797FA), onSurface = Color(0xFFF3F2F5))
        val light = lightColorScheme(primary = Color(0xFF3254A5), onSurface = Color(0xFF202124))
        val scheme = mutableStateOf(dark)
        compose.setContent {
            MaterialTheme(colorScheme = scheme.value) {
                CompositionLocalProvider(LocalContentColor provides Color.Black) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SpeechHomeHeader(0, true, {}, {})
                        SpeechWorkbenchRow("row", "", {})
                        SpeechTransport(mic = true, active = false, enabled = true, onClick = {})
                    }
                }
            }
        }
        for (colors in listOf(dark, light)) {
            compose.runOnIdle { scheme.value = colors }
            for (title in listOf(label(R.string.sv_title), "row", label(R.string.sv_say))) {
                val layouts = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText(title, useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
                assertEquals(colors.onSurface, layouts.single().layoutInput.style.color)
            }
        }
    }

    @Test fun deepSeekOffersTwoVoicesWithoutModelOrLanguageFields() {
        val read = newSpeechForm(true, "DEEPSEEK_TTS", "TTS") as SpeechForm.Read
        val listen = newSpeechForm(false, "DEEPSEEK_STT", "STT") as SpeechForm.Listen
        val draft = mutableStateOf(read.draft)
        compose.setContent {
            CompositionLocalProvider(LocalSpeechDialogs provides true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    TtsProfileEditor(draft.value, emptySet()) { draft.value = it }
                    SttProfileEditor(listen.profile, emptySet()) {}
                }
            }
        }
        compose.onNodeWithText(label(R.string.model)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.speech_services_openai_model)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.sv_rate)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.sv_deepseek_asr_hint)).assertExists()
        compose.onNodeWithText(label(R.string.sv_deepseek_stella)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.sv_deepseek_tide)).performClick()
        compose.runOnIdle { assertEquals("tide", draft.value.profile.httpConfig.voiceId) }
    }

    @Test fun openingInactiveProfileDoesNotTriggerSwitch() {
        var opened: String? = null
        var switched = false
        // 未配置的云端档案不初始化麦克风或发起网络请求。
        val current = first.copy(tts = false, type = "OPENAI_STT")
        val other = second.copy(tts = false, type = "DEEPGRAM_STT")
        val form = newSpeechForm(false, current.type, current.name)
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SpeechHome(current, listOf(current, other), form, { opened = it.id }, { switched = true }, {}, {})
            }
        }
        compose.onNodeWithText("Beta").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("b", opened); assertFalse(switched) }
    }

    @Test fun activeDeletionNeedsAnExplicitReplacement() {
        var replacement: String? = null
        val form = newSpeechForm(true, first.type, first.name) as SpeechForm.Read
        val active = SpeechForm.Read(form.draft.copy(profile = form.draft.profile.copy(id = first.id)))
        compose.setContent {
            CompositionLocalProvider(LocalSpeechDialogs provides true) {
                SpeechDelete(active, listOf(first, second), first.id, false, null, {}) { replacement = it }
            }
        }
        compose.onNodeWithText(label(R.string.delete)).assertIsNotEnabled()
        compose.onNodeWithText("Beta").performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.delete)).performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(second.id, replacement) }
    }
}
