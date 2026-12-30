package com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio

import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments.LocalAdornmentStatus
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments.AdornmentStatus
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import com.ai.assistance.operit.data.theme.script.ATTACHMENT_CHIP_ID
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.chat.attachment.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.preferences.transparency.ThemeTransparencyPreferences
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.agent.AgentChatInputContent
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.classic.ClassicChatInputContent
import com.ai.assistance.operit.ui.features.conversation.chat.modules.sidebar.ClassicHeader
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ChatInputRuntime
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.chatMessageAppearance
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.MessageFooterBar
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.style.bubble.BubbleStyleChatMessage
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.style.cursor.CursorStyleChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.ui.features.conversation.chat.modules.usage.ChatContextUsageEntryContent
import com.ai.assistance.operit.ui.theme.LocalIsolatedThemeCapture
import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot
import kotlinx.coroutines.flow.MutableStateFlow

/** 两种消息风格直接使用正式消息，字体、头像、图片气泡和元信息随草稿变化。 */
@Composable
internal fun StudioNativeMessage(state: ThemeStudioState, user: Boolean, content: String) {
    NativeMessageSample(user, content, state.targetName, variants = state.target.id == "status")
}

@Composable
internal fun NativeMessageSample(
    user: Boolean,
    content: String,
    role: String,
    variants: Boolean = false,
    footer: Boolean = true,
    expanded: Boolean = false,
    body: @Composable (@Composable () -> Unit) -> Unit = { it() },
    status: @Composable (@Composable () -> Unit) -> Unit = { it() },
) {
    val snapshot = LocalThemePreferenceSnapshot.current
    val values = snapshot.values
    val sampleTime = if (LocalIsolatedThemeCapture.current) 34_860_000L else remember { System.currentTimeMillis() }
    val model = stringResource(R.string.theme_workbench_example_model)
    val message = remember(user, content, role, variants, sampleTime, model) {
        ChatMessage(
            sender = if (user) "user" else "ai", content = content, timestamp = if (user) sampleTime - 2000L else sampleTime,
            roleName = if (user) "" else role,
            modelName = if (user) "" else model,
            provider = if (user) "" else "Operit",
            variantCount = if (!user && variants) 2 else 1,
            inputTokens = if (user) 0L else 128L, outputTokens = if (user) 0L else 64L,
            sentAt = sampleTime - 2000L, completedAt = if (user) 0L else sampleTime,
            outputDurationMs = 1500L, waitDurationMs = 500L,
        )
    }
    Column {
        body {
            CompositionLocalProvider(LocalAdornmentStatus provides AdornmentStatus(reply = if (user) "read" else null)) {
                with(chatMessageAppearance()) {
                    if (values.requiredString(if (user) "user_chat_style" else "ai_chat_style") == "cursor") {
                        CursorStyleChatMessage(
                            message = message,
                            userMessageColor = userMessageColor,
                            aiMessageColor = aiMessageColor,
                            userTextColor = userTextColor,
                            aiTextColor = aiTextColor,
                            systemMessageColor = systemMessageColor,
                            systemTextColor = systemTextColor,
                            thinkingBackgroundColor = thinkingBackgroundColor,
                            thinkingTextColor = thinkingTextColor,
                            userMessageLiquidGlassEnabled = values.requiredBoolean("cursor_user_bubble_liquid_glass"),
                            userMessageWaterGlassEnabled = values.requiredBoolean("cursor_user_bubble_water_glass"),
                            enableDialogs = false,
                        )
                    } else {
                        BubbleStyleChatMessage(
                            message = message,
                            userMessageColor = userMessageColor,
                            aiMessageColor = aiMessageColor,
                            userTextColor = userTextColor,
                            aiTextColor = aiTextColor,
                            systemMessageColor = systemMessageColor,
                            systemTextColor = systemTextColor,
                            userMessageLiquidGlassEnabled = values.requiredBoolean("bubble_user_bubble_liquid_glass"),
                            userMessageWaterGlassEnabled = values.requiredBoolean("bubble_user_bubble_water_glass"),
                            aiMessageLiquidGlassEnabled = values.requiredBoolean("bubble_ai_bubble_liquid_glass"),
                            aiMessageWaterGlassEnabled = values.requiredBoolean("bubble_ai_bubble_water_glass"),
                            userBubbleImageStyle = bubbleUserImageStyle,
                            aiBubbleImageStyle = bubbleAiImageStyle,
                            bubbleUserRoundedCornersEnabled = values.requiredBoolean("bubble_rounded_corners_enabled"),
                            bubbleAiRoundedCornersEnabled = values.requiredBoolean("bubble_ai_rounded_corners_enabled"),
                            // 与正式消息共用类型化偏好；用户气泡的历史键名不带 user 前缀。
                            bubbleUserContentPaddingLeft = snapshot.bubbleUserContentPaddingLeft,
                            bubbleUserContentPaddingRight = snapshot.bubbleUserContentPaddingRight,
                            bubbleAiContentPaddingLeft = snapshot.bubbleAiContentPaddingLeft,
                            bubbleAiContentPaddingRight = snapshot.bubbleAiContentPaddingRight,
                            enableDialogs = false,
                        )
                    }
                }
            }
        }
        if (!user && footer) status {
            MessageFooterBar(
                message, snapshot.showMessageTokenStats, snapshot.showMessageTimingStats,
                snapshot.showMessageTokenSpeed, snapshot.showMessageTimestamp, {},
                expandDetails = expanded,
            )
        }
    }
}

/** 预览使用固定会话状态，点击由外层选择罩接收，不发送请求或修改角色绑定。 */
@Composable
internal fun StudioNativeInput(state: ThemeStudioState) {
    // 编辑输入区域时展示真实占位符，避免固定样例文字遮住变化。
    val text = TextFieldValue(
        when {
            state.target.id in setOf("input", "composer.stop", "composer.microphone") -> ""
            // 预览全屏按钮时提供真实换行，宽屏下也走正式输入框的多行布局。
            state.target.id == "composer.fullscreen" && LocalThemePreferenceSnapshot.current.inputStyle == "classic" ->
                stringResource(R.string.studio_preview_user_message) + "\n"
            else -> stringResource(R.string.studio_preview_input)
        }
    )
    val processing = state.target.id in setOf("composer.stop", "composer.queue")
    val attachments = if (state.target.id == ATTACHMENT_CHIP_ID) remember {
        listOf(
            AttachmentInfo("README.md", "README.md", "text/markdown", 0L),
            AttachmentInfo("Kong-Theme-Reference.pdf", "Kong-Theme-Reference.pdf", "application/pdf", 0L),
        )
    } else emptyList()
    NativeInputSample(text, processing, attachments = attachments)
}

@Composable
internal fun NativeInputSample(
    text: TextFieldValue,
    processing: Boolean,
    attachments: List<AttachmentInfo> = emptyList(),
    input: @Composable (@Composable () -> Unit) -> Unit = { it() },
) {
    val snapshot = LocalThemePreferenceSnapshot.current
    val values = snapshot.values
    val runtime = rememberStudioChatInputRuntime()
    val inputStyle = values.requiredString("input_style")
    val attachmentPanelState = remember(inputStyle) { MutableStateFlow(false) }
    val updateAttachmentPanelState: (Boolean) -> Unit = { attachmentPanelState.value = it }
    val inputState = if (processing) {
        InputProcessingState.Processing(stringResource(R.string.theme_workbench_example_generating))
    } else InputProcessingState.Idle
    if (inputStyle == "agent") {
        input {
            AgentChatInputContent(
                inputState = inputState, showInputProcessingStatus = snapshot.showInputProcessingStatus,
                runtime = runtime, userMessage = text, onUserMessageChange = {}, attachments = attachments,
                onSendMessage = {}, onRecordVoiceMessage = {}, onContinueGeneration = {}, continueGenerationEnabled = false,
                onQueueMessage = {}, onCancelMessage = {}, isLoading = processing, onTakePhoto = {}, currentChatId = null,
                inputMenuRuntime = "theme-preview",
                hasBackgroundImage = values.requiredBoolean("use_background_image"),
                chatInputTransparent = snapshot.chatInputTransparent,
                chatInputOpacity = values.float(ThemeTransparencyPreferences.INPUT),
                chatInputFloating = snapshot.chatInputFloating,
                chatInputLiquidGlass = snapshot.chatInputLiquidGlass,
                chatInputWaterGlass = snapshot.chatInputWaterGlass,
                externalAttachmentPanelState = attachmentPanelState,
                onAttachmentPanelStateChange = updateAttachmentPanelState,
            )
        }
    } else {
        input {
            ClassicChatInputContent(
                inputState = inputState, showInputProcessingStatus = snapshot.showInputProcessingStatus,
                runtime = runtime, userMessage = text, onUserMessageChange = {}, attachments = attachments,
                onSendMessage = {}, onRecordVoiceMessage = {}, onContinueGeneration = {}, continueGenerationEnabled = false,
                onQueueMessage = {}, onCancelMessage = {}, isLoading = processing, onTakePhoto = {},
                hasBackgroundImage = values.requiredBoolean("use_background_image"),
                chatInputTransparent = snapshot.chatInputTransparent,
                chatInputOpacity = values.float(ThemeTransparencyPreferences.INPUT),
                chatInputFloating = snapshot.chatInputFloating,
                chatInputLiquidGlass = snapshot.chatInputLiquidGlass,
                chatInputWaterGlass = snapshot.chatInputWaterGlass,
                externalAttachmentPanelState = attachmentPanelState,
                onAttachmentPanelStateChange = updateAttachmentPanelState,
            )
        }
    }
}

@Composable
internal fun previewClassicHeader(title: String, gap: Float = 2f): ClassicHeader? {
    if (LocalThemePreferenceSnapshot.current.inputStyle != "classic") return null
    val runtime = rememberStudioChatInputRuntime()
    return ClassicHeader(
        character = title, model = runtime.modelName,
        tokens = runtime.currentWindowSize, capacity = (runtime.maxWindowSizeInK * 1024f).toLong(),
        settingsEndPadding = gap, onModel = {}, onUsage = {}, onSettings = {},
    )
}

/** 固定样例会话只提供展示，不触发发送、语音和统计明细业务。 */
@Composable
internal fun rememberStudioChatInputRuntime(): ChatInputRuntime = remember {
    ChatInputRuntime(
        currentWindowSize = 0L,
        maxWindowSizeInK = 128f,
        modelName = "Operit",
        onVoiceCall = {},
        contextUsageEntry = { onClick -> ChatContextUsageEntryContent(0L, 128f, 0L, 0L, false, .8f, onClick) },
        contextUsageDialog = {},
    )
}
