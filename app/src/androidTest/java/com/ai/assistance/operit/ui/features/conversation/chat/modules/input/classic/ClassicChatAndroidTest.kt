package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.classic

import com.ai.assistance.operit.api.chat.model.ThinkingQualityMapping
import com.ai.assistance.operit.api.speech.stt.LiveDictation
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeScriptSurface
import com.ai.assistance.operit.data.theme.script.ThemeTextDecorators
import com.ai.assistance.operit.ui.theme.script.LocalThemeScriptState
import com.ai.assistance.operit.ui.theme.script.ThemeScriptState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ChatTapRecorder
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width as rectWidth
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.chat.attachment.AttachmentInfo
import com.ai.assistance.operit.data.config.model.ModelConfigGroup
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ChatInputRuntime
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ThinkingQualitySlider
import com.ai.assistance.operit.ui.features.conversation.chat.modules.sidebar.ClassicHeader
import com.ai.assistance.operit.ui.features.conversation.chat.modules.sidebar.MainChatControlsContent
import com.ai.assistance.operit.ui.features.conversation.workspace.hub.WorkspaceHubPage
import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClassicChatAndroidTest {
    @get:Rule val compose = createComposeRule()

    private fun render(content: @Composable () -> Unit) {
        val snapshot = ThemePreferenceSnapshot(source = "classic-test", values = ThemePreferenceValues.defaultVisual())
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalThemePreferenceSnapshot provides snapshot, content = content)
            }
        }
    }

    @Test fun fullscreenFollowsRenderedLinesAndSharesTheMicrophoneColumn() {
        val panel = MutableStateFlow(false)
        val draft = mutableStateOf(TextFieldValue())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        render {
            Box(Modifier.width(320.dp)) {
                ClassicChatInputContent(
                    runtime = ChatInputRuntime(0L, 128f, "Operit", {}, {}, {}),
                    userMessage = draft.value, onUserMessageChange = { draft.value = it },
                    onSendMessage = {}, onRecordVoiceMessage = {}, onContinueGeneration = {},
                    continueGenerationEnabled = false, onQueueMessage = {}, onCancelMessage = {}, isLoading = false,
                    onTakePhoto = {}, externalAttachmentPanelState = panel, onAttachmentPanelStateChange = { panel.value = it },
                )
            }
        }
        val full = compose.onNodeWithContentDescription(context.getString(R.string.chat_fullscreen_input), useUnmergedTree = true)
        val mic = compose.onNodeWithContentDescription(context.getString(R.string.voice_message_transcribe), useUnmergedTree = true)
        val card = compose.onNodeWithTag("classic.composer")
        full.assertDoesNotExist()
        mic.assertIsDisplayed()
        compose.runOnIdle { draft.value = TextFieldValue("好") }
        full.assertDoesNotExist()
        val height = card.fetchSemanticsNode().boundsInRoot.height
        val columnX = mic.fetchSemanticsNode().boundsInRoot.center.x
        for (text in listOf("好\n", "第一行\n第二行", "自动换行".repeat(12))) {
            compose.runOnIdle { draft.value = TextFieldValue(text) }
            val top = full.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val bottom = mic.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals(columnX, top.center.x, 1f)
            assertEquals(columnX, bottom.center.x, 1f)
            assertTrue(top.bottom <= bottom.top)
            compose.runOnIdle { draft.value = TextFieldValue("好") }
            full.assertDoesNotExist()
            assertEquals(height, card.fetchSemanticsNode().boundsInRoot.height, 1f)
        }
    }

    @Test fun attachmentRowSitsAboveComposerWithoutChangingItsHeight() {
        val files = mutableStateOf(emptyList<AttachmentInfo>())
        val panel = MutableStateFlow(false)
        render {
            ClassicChatInputContent(
                runtime = ChatInputRuntime(0L, 128f, "Operit", {}, {}, {}), userMessage = TextFieldValue(),
                onUserMessageChange = {}, onSendMessage = {}, onRecordVoiceMessage = {}, onContinueGeneration = {},
                continueGenerationEnabled = false, onQueueMessage = {}, onCancelMessage = {}, isLoading = false,
                onTakePhoto = {}, externalAttachmentPanelState = panel, onAttachmentPanelStateChange = { panel.value = it },
                attachments = files.value,
            )
        }
        val card = compose.onNodeWithTag("classic.composer")
        val before = card.fetchSemanticsNode().boundsInRoot.height
        compose.runOnIdle { files.value = listOf(AttachmentInfo("sample.txt", "sample.txt", "text/plain", 8L)) }
        val row = compose.onNodeWithTag("classic.attachments").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val after = card.fetchSemanticsNode().boundsInRoot
        assertTrue(row.bottom <= after.top)
        assertEquals(before, after.height, 1f)
        compose.runOnIdle { files.value = emptyList() }
        compose.onNodeWithTag("classic.attachments").assertDoesNotExist()
    }

    @Test fun longTitleStaysCenteredAndBothCapsuleActionsRemainIndependent() {
        val taps = mutableListOf<String>()
        val title = "海边旅行与创作记录 · 角色组"
        val width = mutableStateOf(320.dp)
        render {
            Box(Modifier.width(width.value).testTag("header")) {
                MainChatControlsContent(
                    title = "会话标题", runningTaskCount = 0, isFloatingMode = false, isWorkspacePreparing = false,
                    workspacePage = WorkspaceHubPage.CHAT, hasWorkspace = false, onOpenSidebar = {},
                    onLaunchFloatingWindow = {}, onOpenWorkspace = {},
                    classic = ClassicHeader(title, "very-long-model-name", 512, 1024, 2f,
                        onModel = { taps.add("model") }, onUsage = { taps.add("usage") }, onSettings = { taps.add("settings") }),
                )
            }
        }
        for (size in listOf(320.dp, 360.dp, 430.dp)) {
            compose.runOnIdle { width.value = size }
            val header = compose.onNodeWithTag("header").fetchSemanticsNode().boundsInRoot
            val name = compose.onNodeWithText(title, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals(header.center.x, name.center.x, 2f)
        }
        compose.onNodeWithText(title).performClick()
        compose.onNodeWithTag("classic.usage").performClick()
        compose.onNodeWithTag("classic.settings").performClick()
        compose.runOnIdle { assertEquals(listOf("model", "usage", "settings"), taps) }
    }

    @Test fun bothModelEntrancesKeepTheCompactSettingsWidth() {
        val page = mutableStateOf(ClassicPanel.Settings)
        render {
            ClassicPanelDialog(page.value, 0.dp, onBack = {}, onClose = {}) {
                Box(Modifier.fillMaxWidth().height(8.dp).testTag("panel-body"))
            }
        }
        fun bounds() = compose.onNodeWithTag("panel-body").getUnclippedBoundsInRoot()
        val settings = bounds()
        // 弹窗最大宽度 312 dp，内容左右各有 8 dp 内边距；小屏可以继续缩小。
        assertTrue(settings.rectWidth.value in 1f..297f)
        compose.runOnIdle { page.value = ClassicPanel.SettingsModel }
        val nested = bounds()
        assertEquals(settings.rectWidth.value, nested.rectWidth.value, 1f)
        assertEquals(settings.right.value, nested.right.value, 1f)
        compose.runOnIdle { page.value = ClassicPanel.Model }
        assertEquals(settings.rectWidth.value, bounds().rectWidth.value, 1f)
    }

    @Test fun narrowModelPanelLeavesTheFullRowForThinkingGestures() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val off = context.getString(R.string.thinking_type_off)
        render {
            Box(Modifier.width(240.dp).testTag("thinking-area")) {
                ThinkingQualitySlider(
                    label = "Reasoning", mapping = ThinkingQualityMapping.toggleOnly("thinking"),
                    enabled = false, onEnabledChange = {}, value = "", onValueChange = {},
                    onInfoClick = {}, labelAboveTrack = true,
                )
            }
        }
        val area = compose.onNodeWithTag("thinking-area").getUnclippedBoundsInRoot()
        val label = compose.onNodeWithText("Reasoning").getUnclippedBoundsInRoot()
        val track = compose.onNodeWithContentDescription("Reasoning: $off").getUnclippedBoundsInRoot()
        assertTrue(label.bottom <= track.top)
        assertEquals(area.rectWidth.value, track.rectWidth.value, 1f)
    }

    @Test fun onlyCurrentGroupIsSelectableAndExpansionNeverCommits() {
        val selections = mutableListOf<FunctionConfigMapping>()
        val catalog = ModelConfigSelection(
            groups = listOf(ModelConfigGroup("a", "A"), ModelConfigGroup("b", "B")), selectedGroupId = "a",
            allConfigs = listOf(
                ModelConfigSummary("first", "First", "a", "Shared"),
                ModelConfigSummary("empty", "Empty", "a", ""),
                ModelConfigSummary("next", "Next", "a", "Shared"),
                ModelConfigSummary("other", "Hidden", "b", "Secret"),
                ModelConfigSummary("loose", "Loose", null, "Other"),
            ),
        )
        val taps = ChatTapRecorder()
        render {
            CompositionLocalProvider(LocalHapticFeedback provides taps) {
                ClassicModelSelector(catalog, FunctionConfigMapping("first", 0), "Shared", false,
                    onSelect = { selections.add(it) })
            }
        }
        compose.onNodeWithText("B").assertDoesNotExist()
        compose.onNodeWithText("Hidden").assertDoesNotExist()
        compose.onNodeWithText("Loose").assertDoesNotExist()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithContentDescription(context.getString(R.string.model_config)).assertDoesNotExist()
        compose.onNodeWithText("Empty").performClick()
        compose.onNodeWithText("Next").performClick()
        compose.runOnIdle { assertTrue(selections.isEmpty()); taps.assertTicks(2) }
        compose.onNodeWithText("Shared").performClick()
        compose.runOnIdle {
            assertEquals(listOf(FunctionConfigMapping("next", 0, modelId = "Shared")), selections)
            taps.assertTicks(3)
        }
    }

    @Test fun microphoneStaysInsideFocusedEditorAndSecondTapEndsDictation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val active = mutableStateOf<LiveDictation?>(null)
        val text = mutableStateOf(TextFieldValue("原文"))
        val panel = MutableStateFlow(false)
        render {
            ClassicChatInputContent(
                runtime = ChatInputRuntime(0L, 128f, "Operit", {}, {}, {}),
                dictation = ClassicDictation(active.value, { active.value = LiveDictation() }, { active.value = null }),
                userMessage = text.value, onUserMessageChange = { text.value = it },
                onSendMessage = { error("不应自动发送") }, onContinueGeneration = {},
                continueGenerationEnabled = false, onQueueMessage = {}, onCancelMessage = {}, isLoading = false,
                onTakePhoto = {}, externalAttachmentPanelState = panel, onAttachmentPanelStateChange = { panel.value = it },
            )
        }
        val editor = compose.onNode(hasSetTextAction())
        editor.performClick().assertIsFocused()
        compose.onNodeWithContentDescription(context.getString(R.string.voice_message_transcribe)).performClick()
        editor.assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText(context.getString(R.string.voice_message_recording)).assertDoesNotExist()
        compose.runOnIdle {
            requireNotNull(active.value).level.value = .6f
            text.value = TextFieldValue("原文和听写")
        }
        editor.assertTextContains("原文和听写")
        compose.onNodeWithContentDescription(context.getString(R.string.voice_message_done)).performClick()
        compose.runOnIdle { assertTrue(requireNotNull(active.value).stopping.value) }
    }

    @Test fun classicEditorObservesThemePlaceholderChangesAndReset() {
        val hint = mutableStateOf<String?>(null)
        val panel = MutableStateFlow(false)
        val default = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.classic_message_hint)
        render {
            val appearance = ThemeScriptAppearance(1, surfaces = mapOf("input" to ThemeScriptSurface(placeholder = hint.value)))
            CompositionLocalProvider(LocalThemeScriptState provides ThemeScriptState.Ready(appearance, emptyMap(), ThemeTextDecorators.Empty)) {
                ClassicChatInputContent(
                    runtime = ChatInputRuntime(0L, 128f, "Operit", {}, {}, {}),
                    userMessage = TextFieldValue(), onUserMessageChange = {}, onSendMessage = {}, onContinueGeneration = {},
                    continueGenerationEnabled = false, onQueueMessage = {}, onCancelMessage = {}, isLoading = false,
                    onTakePhoto = {}, externalAttachmentPanelState = panel, onAttachmentPanelStateChange = { panel.value = it },
                )
            }
        }
        compose.onNodeWithText(default, useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { hint.value = "想聊点什么？" }
        compose.onNodeWithText("想聊点什么？", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { hint.value = "" }
        compose.onNodeWithText("想聊点什么？", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText(default, useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { hint.value = null }
        compose.onNodeWithText(default, useUnmergedTree = true).assertIsDisplayed()
    }
}
