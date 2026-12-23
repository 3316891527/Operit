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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalHapticFeedback
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ChatTapRecorder
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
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

    private data class HeaderCase(
        val width: Int = 360,
        val scale: Float = 1f,
        val gap: Float = 2f,
        val name: String = "小满",
        val model: String = "chat-model",
        val direction: LayoutDirection = LayoutDirection.Ltr,
    )

    private fun renderHeader(taps: MutableList<String> = mutableListOf()): (HeaderCase) -> Unit {
        val input = mutableStateOf(HeaderCase())
        render {
            val state = input.value
            // 固定密度并复用聊天页的左右留白，使字号与分屏宽度不依赖测试设备。
            CompositionLocalProvider(
                LocalDensity provides Density(1f, state.scale),
                LocalLayoutDirection provides state.direction,
            ) {
                Box(Modifier.width(state.width.dp).testTag("header")) {
                    MainChatControlsContent(
                        title = "会话标题", runningTaskCount = 0, isFloatingMode = false, isWorkspacePreparing = false,
                        workspacePage = WorkspaceHubPage.CHAT, hasWorkspace = false,
                        onOpenSidebar = { taps.add("menu") }, onLaunchFloatingWindow = { taps.add("float") },
                        onOpenWorkspace = { taps.add("workspace") }, modifier = Modifier.padding(horizontal = 6.dp),
                        classic = ClassicHeader(state.name, state.model, 512, 1024, state.gap,
                            onModel = { taps.add("model") }, onUsage = { taps.add("usage") }, onSettings = { taps.add("settings") }),
                    )
                }
            }
        }
        return { value -> compose.runOnIdle { input.value = value } }
    }

    private fun headerBounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
        .assertIsDisplayed().fetchSemanticsNode().boundsInRoot

    private fun assertSingleRow(rtl: Boolean = false) {
        val menu = headerBounds("classic.menu")
        val title = headerBounds("classic.identity")
        val usage = headerBounds("classic.usage")
        val settings = headerBounds("classic.settings")
        // 只判断水平居中会把旧的双排布局也当成成功，必须比较整组标题与按钮的纵向中心。
        for (button in listOf(menu, usage, settings)) assertEquals(button.center.y, title.center.y, 1f)
        if (rtl) {
            assertTrue(usage.right <= title.left && title.right <= menu.left)
        } else {
            assertTrue(menu.right <= title.left && title.right <= usage.left)
        }
    }

    @Test fun shortTitleCentersAndLongerModelMovesOnlyAsFarAsNeeded() {
        val update = renderHeader()
        val short = HeaderCase(scale = 1.2f, model = "M")
        update(short)
        assertSingleRow()
        val center = headerBounds("header").center.x
        assertEquals(center, headerBounds("classic.identity").center.x, 1f)
        for (scale in listOf(1.15f, 1.2f, 1.5f)) {
            val state = HeaderCase(scale = scale)
            update(state)
            assertSingleRow()
            val title = headerBounds("classic.identity")
            val name = compose.onNodeWithText(state.name, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val model = compose.onNodeWithText(state.model, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(title.top <= name.top && name.bottom <= model.top && model.bottom <= title.bottom)
            assertEquals(title.center.x, name.center.x, 1f)
            assertTrue(title.center.x < center)
            assertEquals(headerBounds("classic.usage").left, title.right, 1f)
            assertTrue(title.left > headerBounds("classic.menu").right)
        }
        update(short)
        assertEquals(center, headerBounds("classic.identity").center.x, 1f)
    }

    @Test fun narrowHeaderAndLargeFontsKeepAllActionsOnTheSameRow() {
        val taps = mutableListOf<String>()
        val update = renderHeader(taps)
        val long = HeaderCase(name = "海边旅行与创作记录 · 角色组", model = "very-long-model-name".repeat(3))
        val cases = listOf(
            long.copy(width = 430), long, long.copy(width = 320, scale = 1.3f),
            long.copy(width = 240, scale = 2f, gap = 50f),
        )
        for (state in cases) {
            update(state)
            assertSingleRow()
            val title = headerBounds("classic.identity")
            assertEquals(headerBounds("classic.menu").right, title.left, 1f)
            assertEquals(headerBounds("classic.usage").left, title.right, 1f)
            assertTrue(title.width > 0f)
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithContentDescription(context.getString(R.string.menu)).performClick()
        compose.onNodeWithTag("classic.identity").performClick()
        compose.onNodeWithTag("classic.usage").performClick()
        compose.onNodeWithTag("classic.settings").performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.open_floating_window)).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.workspace_hub_entry)).performClick()
        compose.runOnIdle { assertEquals(listOf("menu", "model", "usage", "settings", "float", "workspace"), taps) }
    }

    @Test fun wideHeaderCentersAndRtlMirrorsTheConstrainedPosition() {
        val update = renderHeader()
        update(HeaderCase(width = 520, model = "M"))
        assertSingleRow()
        assertEquals(headerBounds("header").center.x, headerBounds("classic.identity").center.x, 1f)
        update(HeaderCase(scale = 1.2f, direction = LayoutDirection.Rtl))
        assertSingleRow(rtl = true)
        val title = headerBounds("classic.identity")
        assertTrue(title.center.x > headerBounds("header").center.x)
        assertEquals(headerBounds("classic.usage").right, title.left, 1f)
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
