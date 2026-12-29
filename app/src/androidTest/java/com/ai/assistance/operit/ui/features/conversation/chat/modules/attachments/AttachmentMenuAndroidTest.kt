package com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments

import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ChatTapRecorder
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.theme.script.ThemeAppearanceIcon
import com.ai.assistance.operit.data.theme.script.ThemeAppearanceShape
import com.ai.assistance.operit.data.theme.script.ThemeAppearanceState
import com.ai.assistance.operit.data.theme.script.ThemeAttachmentChip
import com.ai.assistance.operit.data.theme.script.ThemeMenuIndicator
import com.ai.assistance.operit.data.theme.script.ThemeMenuRing
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeScriptSurface
import com.ai.assistance.operit.data.theme.script.ThemeTextDecorators
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.preview.ChatAttachment
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ComposerMenu
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ComposerMenuButton
import com.ai.assistance.operit.ui.theme.script.LocalThemeScriptState
import com.ai.assistance.operit.ui.theme.script.LocalThemeSurfaceStates
import com.ai.assistance.operit.ui.theme.script.ThemeScriptImage
import com.ai.assistance.operit.ui.theme.script.ThemeScriptState
import com.ai.assistance.operit.ui.theme.script.rememberComposerMenuMotion
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AttachmentMenuAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun customChipLimitsOnlyTheLabelAndKeepsTheNativeRemoveAction() {
        val name = "Kong-Theme-Reference-2026.pdf"
        var removed = 0
        val style = ThemeScriptSurface(chip = ThemeAttachmentChip(labelMaxWidth = 48f), minHeight = 36f)
        val theme = ThemeScriptState.Ready(
            ThemeScriptAppearance(1, surfaces = mapOf("composer.attachment.chip" to style)),
            emptyMap(), ThemeTextDecorators.Empty,
        )
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalThemeScriptState provides theme) {
                    FileAttachmentChip(name) { removed++ }
                }
            }
        }
        compose.onNodeWithText(name).assertIsDisplayed().assertWidthIsEqualTo(48.dp)
        compose.onNodeWithContentDescription(label(R.string.remove_attachment)).performClick()
        compose.runOnIdle { assertEquals(1, removed) }
    }

    @Test
    fun sentFileSharesChipStyleButKeepsPreviewInsteadOfRemove() {
        val file = ChatAttachment("note", "Kong-Theme-Reference-2026.md", "text/markdown", content = "正文")
        val enabled = mutableStateOf(true)
        val opened = mutableListOf<ChatAttachment>()
        val style = ThemeScriptSurface(
            shape = ThemeAppearanceShape("cut", 6f),
            chip = ThemeAttachmentChip(labelMaxWidth = 48f),
            minHeight = 42f,
        )
        val theme = ThemeScriptState.Ready(
            ThemeScriptAppearance(1, surfaces = mapOf("composer.attachment.chip" to style)),
            emptyMap(), ThemeTextDecorators.Empty,
        )
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalThemeScriptState provides theme) {
                    SentAttachmentTags(
                        listOf(file), MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.surface,
                        Alignment.End, enabled.value,
                    ) { opened.add(it) }
                }
            }
        }
        compose.onNodeWithContentDescription(label(R.string.remove_attachment)).assertDoesNotExist()
        compose.onNodeWithText(file.filename, useUnmergedTree = true).assertWidthIsEqualTo(48.dp)
        compose.onNodeWithText(file.filename).assertHeightIsAtLeast(42.dp).performClick()
        compose.runOnIdle {
            assertEquals(listOf(file), opened)
            enabled.value = false
        }
        compose.onNodeWithText(file.filename).assertIsNotEnabled()
    }

    @Test
    fun sentFileIconAloneKeepsNativeLabelWidthAndFitsTheAsset() {
        val file = ChatAttachment("/demo.txt", "Kong-Theme-Reference-2026.txt", "text/plain")
        val icons = mapOf("composer.attachment.chip.file" to ThemeAppearanceIcon("stamp", size = 36f))
        val theme = ThemeScriptState.Ready(
            ThemeScriptAppearance(1, icons = icons),
            mapOf("stamp" to ThemeScriptImage.Bitmap(ImageBitmap(4, 4))), ThemeTextDecorators.Empty,
        )
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalThemeScriptState provides theme) {
                    SentAttachmentTags(
                        listOf(file), MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.surface,
                        Alignment.Start, enabled = true,
                    ) {}
                }
            }
        }
        compose.onNodeWithText(file.filename).assertIsDisplayed().assertHeightIsAtLeast(36.dp)
        compose.onNodeWithText(file.filename, useUnmergedTree = true).assertWidthIsEqualTo(120.dp)
    }

    @Test
    fun selectedMenuPreviewDoesNotChangeTheActualPanelState() {
        val selected = mutableStateOf(true)
        val button = "composer.attachment"
        val style = ThemeScriptSurface(menuIndicator = ThemeMenuIndicator(0f, ThemeMenuRing(0f)))
        val theme = ThemeScriptState.Ready(
            ThemeScriptAppearance(1, surfaces = mapOf(button to style)),
            emptyMap(), ThemeTextDecorators.Empty,
        )
        compose.setContent {
            MaterialTheme {
                val states = if (selected.value) mapOf(button to "selected") else emptyMap()
                CompositionLocalProvider(LocalThemeScriptState provides theme, LocalThemeSurfaceStates provides states) {
                    ComposerMenuButton(ComposerMenu.Attachment, rememberComposerMenuMotion(false), onClick = {})
                }
            }
        }
        compose.onNodeWithContentDescription(label(R.string.close)).assertIsSelected()
        compose.runOnIdle { selected.value = false }
        compose.onNodeWithContentDescription(label(R.string.add_attachment)).assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun menuButtonsTickOncePerUserOpening() {
        val attachmentExpanded = mutableStateOf(false)
        val settingsExpanded = mutableStateOf(false)
        val haptics = ChatTapRecorder()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                    Row {
                        ComposerMenuButton(
                            menu = ComposerMenu.Settings,
                            motion = rememberComposerMenuMotion(settingsExpanded.value) { settingsExpanded.value },
                            onClick = { settingsExpanded.value = !settingsExpanded.value },
                        )
                        ComposerMenuButton(
                            menu = ComposerMenu.Attachment,
                            motion = rememberComposerMenuMotion(attachmentExpanded.value) { attachmentExpanded.value },
                            onClick = { attachmentExpanded.value = !attachmentExpanded.value },
                        )
                    }
                }
            }
        }

        compose.runOnIdle { attachmentExpanded.value = true }
        compose.onNodeWithContentDescription(label(R.string.close)).performClick()
        compose.runOnIdle { haptics.assertTicks(0) }

        compose.onNodeWithContentDescription(label(R.string.add_attachment)).performClick()
        compose.onNodeWithContentDescription(label(R.string.close)).performClick()
        compose.runOnIdle { haptics.assertTicks(1) }

        compose.onNodeWithContentDescription(label(R.string.settings_options)).performClick()
        compose.onNodeWithContentDescription(label(R.string.close)).performClick()
        compose.runOnIdle {
            haptics.assertTicks(2)
        }
    }

    @Test
    fun popupIgnoresSecondClickBeforeCompositionAndTheBackdropUntilOpen() {
        val requested = MutableStateFlow(false)
        val requests = mutableListOf<Boolean>()
        compose.mainClock.autoAdvance = false
        setAttachmentMenu(requested, popup = true) { expanded ->
            requests += expanded
            requested.value = expanded
        }
        val button = compose.onNodeWithContentDescription(label(R.string.add_attachment))
        val openAction = checkNotNull(button.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle {
            openAction()
            openAction()
            assertEquals(listOf(true), requests)
        }
        compose.mainClock.advanceTimeBy(64)
        val popup = compose.onNode(isPopup(), useUnmergedTree = true)
        popup.performTouchInput { click(Offset(2f, 2f)) }
        compose.runOnIdle { assertEquals(listOf(true), requests) }

        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText(label(R.string.attachment_menu_direct_input)).assertIsDisplayed()
        popup.performTouchInput { click(Offset(2f, 2f)) }
        compose.mainClock.advanceTimeBy(64)
        popup.assertExists()
        popup.performTouchInput { click(Offset(2f, 2f)) }
        compose.runOnIdle { assertEquals(listOf(true, false), requests) }
        compose.mainClock.advanceTimeBy(1_000)
        popup.assertDoesNotExist()
        button.assertIsEnabled()
    }

    @Test
    fun classicGatesBothTransitionsWithoutSelectingTheDisabledThemeAppearance() {
        val requested = MutableStateFlow(false)
        val requests = mutableListOf<Boolean>()
        compose.mainClock.autoAdvance = false
        setAttachmentMenu(requested, popup = false) { expanded ->
            requests += expanded
            requested.value = expanded
        }
        val openButton = compose.onNodeWithContentDescription(label(R.string.add_attachment))
        val closeButton = compose.onNodeWithContentDescription(label(R.string.close))
        openButton.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(64)
        closeButton.assertIsNotEnabled().performTouchInput { click() }
        val image = closeButton.captureToImage().toPixelMap()
        assertEquals(Color.Green, image[image.width / 2, image.height / 6])
        compose.runOnIdle { assertEquals(listOf(true), requests) }

        compose.mainClock.advanceTimeBy(1_000)
        closeButton.assertIsEnabled()
        compose.onNodeWithText(label(R.string.attachment_menu_direct_input)).assertIsDisplayed()
        compose.onNode(isPopup(), useUnmergedTree = true).performTouchInput { click(Offset(2f, 2f)) }
        compose.mainClock.advanceTimeBy(64)
        openButton.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf(true, false), requests) }
        compose.mainClock.advanceTimeBy(1_000)
        openButton.assertIsEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf(true, false, true), requests) }
    }

    @Test
    fun classicRecordsFromDevicePageOnlyAndDismissesOnce() {
        val requested = MutableStateFlow(true)
        var recordings = 0
        var dismissals = 0
        setAttachmentMenu(requested, popup = false, record = { recordings++ }) {
            if (!it) dismissals++
            requested.value = it
        }
        compose.onNodeWithText(label(R.string.attachment_record_audio)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.attachment_menu_device_perception)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.attachment_record_audio)).performScrollTo().performClick()
        compose.onNode(isPopup(), useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, recordings)
            assertEquals(1, dismissals)
        }
    }

    @Test
    fun recordingRequiresSamplesAndSeparatesFinishFromCancel() {
        val duration = mutableStateOf(0L)
        var finished = 0
        var cancelled = 0
        compose.setContent {
            MaterialTheme {
                AudioAttachmentOverlay(emptyList(), duration.value, false, { cancelled++ }, { finished++ })
            }
        }
        compose.onNodeWithText(label(R.string.done)).assertIsNotEnabled()
        compose.runOnIdle { duration.value = 65_000L }
        compose.onNodeWithText("01:05").assertIsDisplayed()
        compose.onNodeWithText(label(R.string.done)).assertIsEnabled().performClick()
        compose.onNodeWithText(label(R.string.cancel)).performClick()
        compose.runOnIdle { assertEquals(1, finished); assertEquals(1, cancelled) }
    }

    private fun setAttachmentMenu(
        requested: MutableStateFlow<Boolean>,
        popup: Boolean,
        record: () -> Unit = {},
        onRequest: (Boolean) -> Unit,
    ) {
        val theme = ThemeScriptState.Ready(
            ThemeScriptAppearance(apiVersion = 1, surfaces = mapOf("composer.attachment" to ThemeScriptSurface(
                fillColor = "#00FF00",
                states = mapOf("disabled" to ThemeAppearanceState(fillColor = "#777777")),
            ))),
            emptyMap(), ThemeTextDecorators.Empty,
        )
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalThemeScriptState provides theme) {
                    val motion = rememberComposerMenuMotion(requested.collectAsState().value) { requested.value }
                    Column(Modifier.fillMaxSize()) {
                        ComposerMenuButton(ComposerMenu.Attachment, motion, onClick = { onRequest(!motion.expanded) }, classic = !popup)
                        AttachmentSelector(
                            menuMotion = motion,
                            placement = AttachmentMenuPlacement(MaterialTheme.colorScheme.surface, classic = !popup),
                            onContinueGeneration = {}, continueGenerationEnabled = false,
                            onAttachImage = {}, onAttachFile = {}, onAttachScreenContent = {}, onTakePhoto = {},
                            onRecordAudio = { record() },
                            onDismiss = { onRequest(false) },
                        )
                    }
                }
            }
        }
    }

    @Test
    fun deviceContextCanReturnToInputAndSelectionClosesThePopup() {
        val visible = mutableStateOf(true)
        var locations = 0
        var memory = 0
        val taps = ChatTapRecorder()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalHapticFeedback provides taps) {
                    AttachmentSelector(
                        menuMotion = rememberComposerMenuMotion(visible.value) { visible.value },
                        placement = AttachmentMenuPlacement(MaterialTheme.colorScheme.surface),
                        onContinueGeneration = { error("禁用时不应继续生成") },
                        continueGenerationEnabled = false,
                        onAttachImage = {},
                        onAttachFile = {},
                        onAttachScreenContent = {},
                        onAttachLocation = { locations++ },
                        onAttachMemory = { memory++ },
                        onTakePhoto = {},
                        onDismiss = { visible.value = false },
                    )
                }
            }
        }

        compose.onNodeWithText(label(R.string.chat_continue_generation)).assertIsNotEnabled()
            .performScrollTo().performTouchInput { click() }
        compose.runOnIdle { taps.assertTicks(0) }
        compose.onNodeWithText(label(R.string.attachment_menu_device_perception)).performClick()
        compose.onNodeWithText(label(R.string.attachment_record_audio)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.attachment_screen_content)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.attachment_notifications)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.back)).performClick()
        compose.onNodeWithText(label(R.string.attachment_menu_direct_input)).assertIsDisplayed()

        compose.onNodeWithText(label(R.string.attachment_menu_device_perception)).performClick()
        compose.onNodeWithText(label(R.string.attachment_location)).performClick()
        compose.onNodeWithText(label(R.string.attachment_location)).assertDoesNotExist()
        compose.runOnIdle {
            taps.assertTicks(4)
            assertEquals(1, locations)
            visible.value = true
        }
        compose.onNodeWithText(label(R.string.attachment_memory)).performClick()
        compose.runOnIdle { assertEquals(1, memory); taps.assertTicks(5) }
    }

    @Test
    fun classicQuickActionsTickOnlyOncePerAction() {
        val taps = ChatTapRecorder()
        var actions = 0
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalHapticFeedback provides taps) {
                    AttachmentSelector(
                        menuMotion = rememberComposerMenuMotion(true) { true },
                        placement = AttachmentMenuPlacement(MaterialTheme.colorScheme.surface, classic = true),
                        onContinueGeneration = { actions++ }, continueGenerationEnabled = true,
                        onVoiceCall = { actions++ }, onAttachImage = {}, onAttachFile = {},
                        onAttachScreenContent = {}, onTakePhoto = {}, onDismiss = {},
                    )
                }
            }
        }
        compose.onNodeWithText(label(R.string.chat_continue_generation)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.floating_voice_call)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(2, actions); taps.assertTicks(2) }
    }

    @Test
    fun packageSearchUsesDisplayNameIdAndDescriptionAndReturnsTheOriginalId() {
        val options = listOf(
            AttachmentPackageOption("paper_tools", "Paper Tools", "Bibliography lookup", AttachmentPackageKind.PACKAGE),
            AttachmentPackageOption("photo_sorter", "Photo Sorter", "Album organization", AttachmentPackageKind.SKILL),
            AttachmentPackageOption("server_a", "Remote Index", "Remote queries", AttachmentPackageKind.MCP),
        )
        var selected: String? = null
        val taps = ChatTapRecorder()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalHapticFeedback provides taps) {
                    AttachmentPackageList(options, onPackageSelected = { selected = it })
                }
            }
        }

        val search = compose.onNode(hasSetTextAction())
        search.performTextReplacement("  paper_TOOLS ")
        compose.onNodeWithText("Paper Tools").assertIsDisplayed()
        compose.onNodeWithText("Photo Sorter").assertDoesNotExist()
        search.performTextReplacement("REMOTE INDEX")
        compose.onNodeWithText("Remote Index").assertIsDisplayed()
        search.performTextReplacement("unmatched")
        compose.onNodeWithText(label(R.string.attachment_package_search_empty)).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.clear_search)).performClick()
        compose.onNodeWithText("Paper Tools").assertIsDisplayed()
        search.performTextReplacement("organization")
        compose.onNodeWithText("Photo Sorter").performClick()
        compose.runOnIdle { assertEquals("photo_sorter", selected); taps.assertTicks(2) }
    }

    private fun label(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)
}
