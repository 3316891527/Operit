package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.classic
import androidx.activity.compose.BackHandler
import com.ai.assistance.operit.core.chat.voice.VoiceHoldPhase
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.LocalVoiceRecordingGesture
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.Stop
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

import com.ai.assistance.operit.ui.theme.LocalIsThemePagePreview
import kotlinx.coroutines.flow.StateFlow
import com.ai.assistance.operit.core.chat.attachment.ImageAttachmentEditTarget

import com.ai.assistance.operit.ui.theme.script.text.themeTextStroke
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.rememberComposerMenuMotion
import com.ai.assistance.operit.ui.theme.script.ThemeScriptActionButton
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ChatInputRuntime
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ChatProcessingStatusText
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ComposerMenu
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ComposerMenuButton
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.rememberChatInputRuntime
import com.ai.assistance.operit.ui.theme.script.themeScriptTextStyle
import com.ai.assistance.operit.ui.theme.script.themeScriptInputPlaceholder
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptAlertDialog as AlertDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIcon
import com.ai.assistance.operit.ui.theme.script.themeScriptShape
import com.ai.assistance.operit.ui.theme.script.themeScriptFill
import com.ai.assistance.operit.ui.theme.script.themeScriptContentColor
import com.ai.assistance.operit.ui.theme.script.themeScriptBorder
import com.ai.assistance.operit.ui.theme.script.ThemeInteractionScope
import com.ai.assistance.operit.ui.theme.script.themeSurface
import com.ai.assistance.operit.ui.theme.script.themeScriptDecoration
import com.ai.assistance.operit.api.speech.stt.LiveDictation
import com.ai.assistance.operit.core.chat.voice.canStartVoiceMessage
import com.ai.assistance.operit.data.preferences.glass.GlassRegion
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import com.ai.assistance.operit.ui.theme.script.text.ThemeBasicTextField as BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.voiceMessageHoldGesture
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import com.ai.assistance.operit.core.chat.attachment.AttachmentInfo
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.core.tools.runtime.ToolProgressBus
import com.ai.assistance.operit.ui.common.animations.SimpleAnimatedVisibility
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.AttachmentChip
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.AttachmentMenuPlacement
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.AttachmentSelector
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.inputPopupContainerColor
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.attachmentPopupAnchor
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.rememberAttachmentStrip
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.FullscreenInputDialog
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.rememberMentionVisualTransformation
import com.ai.assistance.operit.ui.features.conversation.chat.foundation.progress.SimpleLinearProgressIndicator
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.PendingMessageQueuePanel
import com.ai.assistance.operit.ui.features.conversation.chat.foundation.model.PendingQueueMessageItem
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel
import com.ai.assistance.operit.ui.theme.isLiquidGlassSupported
import com.ai.assistance.operit.ui.theme.isWaterGlassSupported
import com.ai.assistance.operit.ui.theme.liquidGlass
import com.ai.assistance.operit.ui.theme.waterGlass
import com.ai.assistance.operit.core.chat.context.ChatUtils
import androidx.compose.ui.res.stringResource
import android.net.Uri

@Composable
fun ClassicChatInputSection(
    actualViewModel: ChatViewModel,
    userMessage: TextFieldValue,
    onUserMessageChange: (TextFieldValue) -> Unit,
    onDictationChange: (TextFieldValue) -> Unit = onUserMessageChange,
    enableEnterToSend: Boolean = false,
    onSendMessage: () -> Unit,
    onRecordVoiceMessage: (() -> Unit)? = null,
    onContinueGeneration: () -> Unit,
    continueGenerationEnabled: Boolean,
    onQueueMessage: () -> Unit,
    onCancelMessage: () -> Unit,
    isLoading: Boolean,
    inputState: InputProcessingState = InputProcessingState.Idle,
    allowTextInputWhileProcessing: Boolean = false,
    onAttachmentRequest: (String) -> Unit = {},
    attachments: List<AttachmentInfo> = emptyList(),
    onRemoveAttachment: (String) -> Unit = {},
    onInsertAttachment: (AttachmentInfo) -> Unit = {},
    onAttachScreenContent: () -> Unit = {},
    onAttachNotifications: () -> Unit = {},
    onAttachLocation: () -> Unit = {},
    onAttachMemory: () -> Unit = {},
    onAttachPackage: (String) -> Unit = {},
    onTakePhoto: (Uri) -> Unit,
    hasBackgroundImage: Boolean = false,
    chatInputTransparent: Boolean = false,
    chatInputOpacity: Float? = null,
    chatInputFloating: Boolean = false,
    chatInputLiquidGlass: Boolean = false,
    chatInputWaterGlass: Boolean = false,
    modifier: Modifier = Modifier,
    externalAttachmentPanelState: StateFlow<Boolean>,
    onAttachmentPanelStateChange: (Boolean) -> Unit,
    showInputProcessingStatus: Boolean = true,
    enableTools: Boolean = true,
    replyToMessage: ChatMessage? = null, // 回复目标消息
    onClearReply: (() -> Unit)? = null, // 清除回复状态的回调
    isWorkspaceOpen: Boolean = false,
    pendingQueueMessages: List<PendingQueueMessageItem> = emptyList(),
    isPendingQueueExpanded: Boolean = true,
    onPendingQueueExpandedChange: (Boolean) -> Unit = {},
    onDeletePendingQueueMessage: (Long) -> Unit = {},
    onEditPendingQueueMessage: (Long) -> Unit = {},
    onSteerPendingQueueMessage: (Long) -> Unit = {}
) {
    val runtime = rememberChatInputRuntime(actualViewModel)
    val dictation = rememberClassicDictation(actualViewModel, onDictationChange)
    ClassicChatInputContent(
        dictation = dictation,
        runtime = runtime,
        userMessage = userMessage,
        onUserMessageChange = onUserMessageChange,
        enableEnterToSend = enableEnterToSend,
        onSendMessage = onSendMessage,
        onRecordVoiceMessage = onRecordVoiceMessage,
        onContinueGeneration = onContinueGeneration,
        continueGenerationEnabled = continueGenerationEnabled,
        onQueueMessage = onQueueMessage,
        onCancelMessage = onCancelMessage,
        isLoading = isLoading,
        inputState = inputState,
        allowTextInputWhileProcessing = allowTextInputWhileProcessing,
        onAttachmentRequest = onAttachmentRequest,
        attachments = attachments,
        onRemoveAttachment = onRemoveAttachment,
        onInsertAttachment = onInsertAttachment,
        onEditImage = actualViewModel::createImageAttachmentEditTarget,
        onAttachScreenContent = onAttachScreenContent,
        onAttachNotifications = onAttachNotifications,
        onAttachLocation = onAttachLocation,
        onAttachMemory = onAttachMemory,
        onAttachPackage = onAttachPackage,
        onTakePhoto = onTakePhoto,
        hasBackgroundImage = hasBackgroundImage,
        chatInputTransparent = chatInputTransparent,
        chatInputOpacity = chatInputOpacity,
        chatInputFloating = chatInputFloating,
        chatInputLiquidGlass = chatInputLiquidGlass,
        chatInputWaterGlass = chatInputWaterGlass,
        modifier = modifier,
        externalAttachmentPanelState = externalAttachmentPanelState,
        onAttachmentPanelStateChange = onAttachmentPanelStateChange,
        showInputProcessingStatus = showInputProcessingStatus,
        enableTools = enableTools,
        replyToMessage = replyToMessage,
        onClearReply = onClearReply,
        isWorkspaceOpen = isWorkspaceOpen,
        pendingQueueMessages = pendingQueueMessages,
        isPendingQueueExpanded = isPendingQueueExpanded,
        onPendingQueueExpandedChange = onPendingQueueExpandedChange,
        onDeletePendingQueueMessage = onDeletePendingQueueMessage,
        onEditPendingQueueMessage = onEditPendingQueueMessage,
        onSteerPendingQueueMessage = onSteerPendingQueueMessage,
    )
}

/** 正式页面和主题预览共用输入布局，业务动作由 runtime 提供。 */
@Composable
internal fun ClassicChatInputContent(
    runtime: ChatInputRuntime,
    dictation: ClassicDictation? = null,
    userMessage: TextFieldValue,
    onUserMessageChange: (TextFieldValue) -> Unit,
    enableEnterToSend: Boolean = false,
    onSendMessage: () -> Unit,
    onRecordVoiceMessage: (() -> Unit)? = null,
    onContinueGeneration: () -> Unit,
    continueGenerationEnabled: Boolean,
    onQueueMessage: () -> Unit,
    onCancelMessage: () -> Unit,
    isLoading: Boolean,
    inputState: InputProcessingState = InputProcessingState.Idle,
    allowTextInputWhileProcessing: Boolean = false,
    onAttachmentRequest: (String) -> Unit = {},
    attachments: List<AttachmentInfo> = emptyList(),
    onRemoveAttachment: (String) -> Unit = {},
    onInsertAttachment: (AttachmentInfo) -> Unit = {},
    onEditImage: ((AttachmentInfo) -> ImageAttachmentEditTarget)? = null,
    onAttachScreenContent: () -> Unit = {},
    onAttachNotifications: () -> Unit = {},
    onAttachLocation: () -> Unit = {},
    onAttachMemory: () -> Unit = {},
    onAttachPackage: (String) -> Unit = {},
    onTakePhoto: (Uri) -> Unit,
    hasBackgroundImage: Boolean = false,
    chatInputTransparent: Boolean = false,
    chatInputOpacity: Float? = null,
    chatInputFloating: Boolean = false,
    chatInputLiquidGlass: Boolean = false,
    chatInputWaterGlass: Boolean = false,
    modifier: Modifier = Modifier,
    externalAttachmentPanelState: StateFlow<Boolean>,
    onAttachmentPanelStateChange: (Boolean) -> Unit,
    showInputProcessingStatus: Boolean = true,
    enableTools: Boolean = true,
    replyToMessage: ChatMessage? = null, // 回复目标消息
    onClearReply: (() -> Unit)? = null, // 清除回复状态的回调
    isWorkspaceOpen: Boolean = false,
    pendingQueueMessages: List<PendingQueueMessageItem> = emptyList(),
    isPendingQueueExpanded: Boolean = true,
    onPendingQueueExpandedChange: (Boolean) -> Unit = {},
    onDeletePendingQueueMessage: (Long) -> Unit = {},
    onEditPendingQueueMessage: (Long) -> Unit = {},
    onSteerPendingQueueMessage: (Long) -> Unit = {},
) {
    val showTokenLimitDialog = remember { mutableStateOf(false) }
    val showFullscreenInput = remember { mutableStateOf(false) }
    val context = LocalContext.current
    val isProcessing =
        isLoading ||
            inputState is InputProcessingState.Connecting ||
            inputState is InputProcessingState.ExecutingTool ||
            inputState is InputProcessingState.ToolProgress ||
            inputState is InputProcessingState.Processing ||
            inputState is InputProcessingState.ProcessingToolResult ||
            inputState is InputProcessingState.Summarizing ||
            inputState is InputProcessingState.Receiving ||
            inputState is InputProcessingState.ExecutingPlan

    if (showTokenLimitDialog.value) {
        AlertDialog(
            onDismissRequest = {
                showTokenLimitDialog.value = false
            },
            title = { Text(context.getString(R.string.token_limit_warning)) },
            text = { Text(context.getString(R.string.token_limit_warning_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showTokenLimitDialog.value = false
                        onSendMessage()
                    }
                ) { Text(context.getString(R.string.continue_send)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showTokenLimitDialog.value = false
                    },
                ) {
                    Text(context.getString(R.string.cancel))
                }
            }
        )
    }
    val modernTextStyle = TextStyle(fontSize = 16.sp, lineHeight = 23.sp)
    val mentionVisualTransformation = rememberMentionVisualTransformation(modernTextStyle)
    val colorScheme = MaterialTheme.colorScheme

    val toolProgressEvent = if (LocalIsThemePagePreview.current) null else ToolProgressBus.progress.collectAsState().value

    // Token limit calculation
    val currentWindowSize = runtime.currentWindowSize
    val maxWindowSizeInK = runtime.maxWindowSizeInK
    val maxTokens = (maxWindowSizeInK * 1024).toLong().coerceAtLeast(0L)
    val userMessageTokens = remember(userMessage.text) { ChatUtils.estimateTokenCount(userMessage.text) }
    val projectedTokens = userMessageTokens.toLong() + currentWindowSize

    val isOverTokenLimit =
        if (maxTokens > 0) {
            projectedTokens > maxTokens
        } else {
            false
        }

    val hasDraftText = userMessage.text.isNotBlank()
    val canSendMessage = hasDraftText || attachments.isNotEmpty()
    val showQueueAction = isProcessing && canSendMessage
    val showCancelAction = isProcessing && !showQueueAction
    val finishingDictation = dictation?.session?.stopping?.collectAsState()?.value == true
    val showVoiceRecordAction = dictation?.active != true && onRecordVoiceMessage != null &&
        canStartVoiceMessage(userMessage.text, attachments.size, isProcessing, replyToMessage != null)


    val attachmentExpanded by externalAttachmentPanelState.collectAsState()
    val attachmentMenu = rememberComposerMenuMotion(attachmentExpanded) { externalAttachmentPanelState.value }

    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var holdMode by remember(showVoiceRecordAction) { mutableStateOf(false) }
    var restoreKeyboard by remember { mutableStateOf(false) }
    val gesture = LocalVoiceRecordingGesture.current
    BackHandler(enabled = holdMode && dictation != null && gesture?.state?.phase == VoiceHoldPhase.IDLE) {
        holdMode = false
    }
    LaunchedEffect(attachmentExpanded) { if (attachmentExpanded) holdMode = false }
    LaunchedEffect(holdMode, restoreKeyboard) {
        if (!holdMode && restoreKeyboard && dictation?.active != true) {
            restoreKeyboard = false
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }
    fun hideKeyboard() {
        focusManager.clearFocus()
        keyboard?.hide()
    }
    fun handleEnterSendAction() {
        if (!canSendMessage || finishingDictation) return
        dictation?.detach?.invoke()
        if (showQueueAction) {
            onQueueMessage()
            onAttachmentPanelStateChange(false)
            return
        }
        if (isOverTokenLimit) {
            showTokenLimitDialog.value = true
            return
        }
        onSendMessage()
        onAttachmentPanelStateChange(false)
    }

    val hasTransparentBackground = chatInputOpacity?.let { it < 1f } ?: chatInputTransparent
    // 图片边框与原生填色分别合成，透明填色不应隐藏装饰素材。
    val inputDecorationOpacity = chatInputOpacity?.coerceIn(0f, 1f) ?: when {
        chatInputTransparent -> 0f
        hasBackgroundImage -> 0.85f
        else -> 1f
    }
    val surfaceColor = themeScriptFill("composer", MaterialTheme.colorScheme.surface, inputDecorationOpacity)
    val queueContainerColor = when {
        hasTransparentBackground -> MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
        else -> surfaceColor
    }
    val queueItemColor = when {
        hasTransparentBackground -> MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
        hasBackgroundImage -> MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
        else -> MaterialTheme.colorScheme.surface
    }
    val inputLiquidGlassEnabled =
        hasTransparentBackground && chatInputOpacity != 0f && chatInputLiquidGlass && !chatInputWaterGlass && isLiquidGlassSupported()
    val inputWaterGlassEnabled =
        hasTransparentBackground && chatInputOpacity != 0f && chatInputWaterGlass && isWaterGlassSupported()
    val containerShape = if (chatInputFloating) RoundedCornerShape(22.dp) else RoundedCornerShape(0.dp)
    // 附件计入底栏总高度，但不进入输入卡片的裁剪、玻璃或脚本背景。
    Column(modifier.fillMaxWidth().attachmentPopupAnchor(attachmentMenu)) {
        if (attachments.isNotEmpty()) {
            LazyRow(
                state = rememberAttachmentStrip(attachments),
                modifier =
                    Modifier.testTag("classic.attachments")
                        .fillMaxWidth()
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = 0.dp,
                            bottom = 6.dp
                        ),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                items(attachments) { attachment ->
                    AttachmentChip(
                        attachmentInfo = attachment,
                        attachments = attachments,
                        onEditImage = onEditImage,
                        onRemove = {
                            onRemoveAttachment(
                                attachment.filePath
                            )
                        },
                        onInsert = {
                            onInsertAttachment(attachment)
                        }
                    )
                }
            }
        }
        val containerModifier = if (chatInputFloating) {
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        } else Modifier
        Column(
            modifier =
                containerModifier.testTag("classic.composer")
                    .then(
                        if (chatInputFloating && chatInputOpacity != 0f && !inputLiquidGlassEnabled && !inputWaterGlassEnabled) {
                            Modifier.shadow(4.dp, containerShape, clip = false)
                        } else {
                            Modifier
                        }
                    )
                    .waterGlass(
                        enabled = inputWaterGlassEnabled,
                        shape = themeScriptShape("composer", containerShape),
                        containerColor = MaterialTheme.colorScheme.surface,
                        backgroundOpacity = chatInputOpacity,
                        region = GlassRegion.INPUT,
                    )
                    .liquidGlass(
                        enabled = inputLiquidGlassEnabled,
                        shape = themeScriptShape("composer", containerShape),
                        containerColor = MaterialTheme.colorScheme.surface,
                        backgroundOpacity = chatInputOpacity,
                        // 保留输入框原有透镜，避免共享默认值变化移除折射。
                        enableLens = true,
                        region = GlassRegion.INPUT,
                    )
                    .clip(themeScriptShape("composer", containerShape))
                    .background(
                        if (inputLiquidGlassEnabled || inputWaterGlassEnabled) {
                            Color.Transparent
                        } else {
                            surfaceColor
                        }
                    )
                    .themeScriptDecoration("composer", inputDecorationOpacity, drawFill = false, originalShape = containerShape),
        ) {
            replyToMessage?.let { message ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .padding(8.dp)
                            .fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Reply,
                            contentDescription = context.getString(R.string.reply_message),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )

                        Spacer(modifier = Modifier.width(8.dp))

                        val previewText = message.content
                            .replace(Regex("<[^>]*>"), "") // 移除XML标签
                            .trim()
                            .let { if (it.length > 50) it.take(50) + "..." else it }
                        Text(
                            text = "${stringResource(R.string.reply_message)}: $previewText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        IconButton(
                            onClick = { onClearReply?.invoke() },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = context.getString(R.string.cancel_reply),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            PendingMessageQueuePanel(
                queuedMessages = pendingQueueMessages,
                expanded = isPendingQueueExpanded,
                onExpandedChange = onPendingQueueExpandedChange,
                onDeleteMessage = onDeletePendingQueueMessage,
                onEditMessage = onEditPendingQueueMessage,
                onSteerMessage = onSteerPendingQueueMessage,
                containerColor = queueContainerColor,
                itemColor = queueItemColor,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            // Input processing indicator
            SimpleAnimatedVisibility(
                visible =
                    showInputProcessingStatus &&
                        inputState !is InputProcessingState.Idle &&
                        inputState !is InputProcessingState.Completed &&
                        inputState !is InputProcessingState.Error
            ) {
                val (progressColor, baseMessage) = when (inputState) {
                    is InputProcessingState.Connecting -> MaterialTheme.colorScheme.tertiary to inputState.message
                    is InputProcessingState.ExecutingTool -> MaterialTheme.colorScheme.secondary to context.getString(R.string.executing_tool, inputState.toolName)
                    is InputProcessingState.ToolProgress -> MaterialTheme.colorScheme.secondary to inputState.message
                    is InputProcessingState.Processing -> MaterialTheme.colorScheme.primary to inputState.message
                    is InputProcessingState.ProcessingToolResult -> MaterialTheme.colorScheme.tertiary.copy(
                        alpha = 0.8f
                    ) to context.getString(R.string.processing_tool_result, inputState.toolName)
                    is InputProcessingState.Summarizing -> MaterialTheme.colorScheme.tertiary to inputState.message
                    is InputProcessingState.Receiving -> MaterialTheme.colorScheme.secondary to inputState.message
                    else -> MaterialTheme.colorScheme.primary to ""
                }

                var message = baseMessage
                var progressValue = when (inputState) {
                    is InputProcessingState.Processing -> 0.3f
                    is InputProcessingState.Connecting -> 0.6f
                    is InputProcessingState.Summarizing -> 0.05f
                    is InputProcessingState.ToolProgress -> inputState.progress
                    else -> 1f
                }

                if (inputState is InputProcessingState.ExecutingTool) {
                    val event = toolProgressEvent
                    if (event != null && inputState.toolName.contains(event.toolName)) {
                        progressValue = event.progress
                        if (event.message.isNotBlank()) {
                            message = "$baseMessage · ${event.message}"
                        }
                    }
                }

                if (inputState is InputProcessingState.Summarizing) {
                    val event = toolProgressEvent
                    if (event != null && event.toolName == ToolProgressBus.SUMMARY_PROGRESS_TOOL_NAME) {
                        progressValue = event.progress
                        if (event.message.isNotBlank()) {
                            message = event.message
                        }
                    }
                }

                SimpleLinearProgressIndicator(
                    progress = progressValue,
                    modifier = Modifier.fillMaxWidth(),
                    color = progressColor
                )

                if (message.isNotBlank()) {
                    Row(
                        modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = 16.dp,
                                vertical = 4.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChatProcessingStatusText(
                            message = message,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ComposerMenuButton(
                    menu = ComposerMenu.Attachment,
                    motion = attachmentMenu,
                    modifier = Modifier.padding(vertical = 4.dp),
                    onClick = {
                        holdMode = false
                        dictation?.detach?.invoke()
                        if (!attachmentMenu.expanded) hideKeyboard()
                        onAttachmentPanelStateChange(!attachmentMenu.expanded)
                    },
                    classic = true,
                )
                val classicInputEnabled = !isProcessing || allowTextInputWhileProcessing
                if (holdMode) {
                    val classicInputShape = themeScriptShape("input", RoundedCornerShape(17.dp))
                    val fieldFill = themeScriptFill("input", MaterialTheme.colorScheme.onSurface.copy(alpha = .055f))
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp).clip(classicInputShape).background(fieldFill)
                            .voiceMessageHoldGesture(showVoiceRecordAction, slideUpCancels = true) { onRecordVoiceMessage?.invoke() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(stringResource(R.string.floating_hold_to_speak), fontWeight = FontWeight.Medium)
                    }
                } else {
                    ClassicEditor(
                        value = userMessage, enabled = classicInputEnabled,
                        onChange = { edited ->
                            if (edited.annotatedString != userMessage.annotatedString || edited.selection != userMessage.selection) {
                                dictation?.detach?.invoke()
                            }
                            onUserMessageChange(edited)
                        },
                        workspace = isWorkspaceOpen, enterToSend = enableEnterToSend, onSend = ::handleEnterSendAction,
                        modifier = Modifier.weight(1f).focusRequester(focusRequester).onFocusChanged {
                            if (it.isFocused && attachmentExpanded) onAttachmentPanelStateChange(false)
                        },
                        onFullScreen = { dictation?.detach?.invoke(); showFullscreenInput.value = true },
                        session = dictation?.session,
                        onDictate = {
                            onAttachmentPanelStateChange(false)
                            dictation?.start?.invoke()
                        },
                    )
                }
                if (holdMode) {
                    IconButton(
                        onClick = { holdMode = false; restoreKeyboard = true }, modifier = Modifier.size(44.dp),
                    ) { Icon(Icons.Default.Keyboard, stringResource(R.string.input_text)) }
                } else {
                    ClassicPrimaryButton(
                        action = when {
                            showCancelAction -> ClassicAction.Stop
                            showQueueAction -> ClassicAction.Queue
                            showVoiceRecordAction -> ClassicAction.Voice
                            else -> ClassicAction.Send
                        },
                        enabled = showCancelAction || (!finishingDictation && (canSendMessage || showVoiceRecordAction)),
                        overLimit = isOverTokenLimit,
                        onHold = { onRecordVoiceMessage?.invoke() },
                        onClick = {
                            when {
                                showCancelAction -> onCancelMessage()
                                showVoiceRecordAction -> {
                                    hideKeyboard()
                                    onAttachmentPanelStateChange(false)
                                    holdMode = true
                                }
                                else -> handleEnterSendAction()
                            }
                        },
                    )
                }
            }
            if (isOverTokenLimit && canSendMessage && !showQueueAction) {
                Text(
                    text =
                    context.getString(R.string.token_limit_exceeded_message, projectedTokens, maxTokens),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 4.dp)
                )
            }
            AttachmentSelector(
                menuMotion = attachmentMenu,
                onRecordAudio = runtime.onRecordAudio,
                placement = AttachmentMenuPlacement(
                    inputPopupContainerColor(hasBackgroundImage, chatInputTransparent, chatInputOpacity),
                    alignStart = true,
                ),
                onContinueGeneration = onContinueGeneration,
                continueGenerationEnabled = continueGenerationEnabled && !isProcessing,
                onAttachImage = { filePath ->
                    onAttachmentRequest(filePath)
                },
                onAttachFile = { filePath ->
                    onAttachmentRequest(filePath)
                },
                onAttachScreenContent = onAttachScreenContent,
                onAttachNotifications = onAttachNotifications,
                onAttachLocation = onAttachLocation,
                onVoiceCall = {
                    runtime.onVoiceCall()
                },
                onAttachMemory = onAttachMemory,
                onAttachPackage = onAttachPackage,
                onTakePhoto = onTakePhoto,
                onDismiss = { onAttachmentPanelStateChange(false) }
            )

            if (showFullscreenInput.value) {
                FullscreenInputDialog(
                    value = userMessage,
                    onValueChange = onUserMessageChange,
                    onDismiss = { showFullscreenInput.value = false },
                    onConfirm = { showFullscreenInput.value = false }
                )
            }

        }
    }
}

@Composable
private fun ClassicEditor(
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    enabled: Boolean,
    workspace: Boolean,
    enterToSend: Boolean,
    onSend: () -> Unit,
    modifier: Modifier,
    onFullScreen: () -> Unit,
    session: LiveDictation?,
    onDictate: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val style = TextStyle(fontSize = 16.sp, lineHeight = 23.sp)
    var multiline by remember { mutableStateOf(false) }
    val actionWidth = 36.dp
    ThemeInteractionScope("input", interactionSource = null, enabled = enabled) { interaction ->
        val shape = themeScriptShape("input", RoundedCornerShape(17.dp))
        val border = themeScriptBorder("input", null)
        val fill = themeScriptFill("input", colors.onSurface.copy(alpha = .055f))
        val textStyle = themeScriptTextStyle("composer", style.copy(color = themeScriptContentColor("composer", colors.onSurface)))
        BasicTextField(
            value = value, onValueChange = onChange, enabled = enabled, interactionSource = interaction,
            modifier = modifier.alpha(themeSurface("input")?.opacity ?: 1f).heightIn(min = 44.dp)
                .onPreviewKeyEvent { event ->
                    if (enterToSend && event.type == KeyEventType.KeyDown && event.key == Key.Enter && !event.isShiftPressed) {
                        onSend()
                        true
                    } else false
                },
            textStyle = themeScriptTextStyle("input", textStyle),
            cursorBrush = SolidColor(colors.primary),
            visualTransformation = rememberMentionVisualTransformation(style),
            maxLines = 5, minLines = 1,
            onTextLayout = { multiline = it.lineCount > 1 },
            keyboardOptions = KeyboardOptions(imeAction = if (enterToSend) ImeAction.Send else ImeAction.Default),
            keyboardActions = if (enterToSend) KeyboardActions(onSend = { onSend() }) else KeyboardActions(),
            textStroke = themeTextStroke("input", "composer"),
            decorationBox = { innerTextField ->
                Box(
                    Modifier.fillMaxWidth().clip(shape).background(fill, shape)
                        .then(if (border == null) Modifier else Modifier.border(border, shape))
                        .themeScriptDecoration("input", enabled = enabled, drawFill = false, drawStroke = false, originalShape = shape)
                        .padding(start = 14.dp, end = 4.dp),
                ) {
                    // 两种状态都只预留一列，避免全屏按钮出现后挤窄正文、删回单行时无法收起。
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = if (multiline) 70.dp else 44.dp)
                            .padding(end = actionWidth, top = 10.dp, bottom = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.text.isEmpty()) {
                            Text(
                                themeScriptInputPlaceholder(stringResource(if (workspace) R.string.input_question_with_workspace else R.string.classic_message_hint)),
                                style = themeScriptTextStyle("input", style), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = themeScriptContentColor("input", colors.onSurfaceVariant), textStroke = themeTextStroke("input", "composer"),
                            )
                        }
                        innerTextField()
                    }
                    if (multiline) {
                        IconButton(
                            actionId = "composer.fullscreen", onClick = onFullScreen,
                            modifier = Modifier.align(Alignment.TopEnd).size(actionWidth, 34.dp),
                        ) {
                            ThemeScriptIcon(
                                "composer.fullscreen", Icons.Default.Fullscreen, stringResource(R.string.chat_fullscreen_input),
                                modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant,
                            )
                        }
                    }
                    DictationMicrophone(
                        session = session, onStart = onDictate, enabled = enabled,
                        modifier = Modifier.align(Alignment.BottomEnd).size(actionWidth, if (multiline) 34.dp else 44.dp),
                    )
                }
            },
        )
    }
}

private val voiceWave by lazy {
    ImageVector.Builder("ClassicVoice", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.3f, strokeLineCap = StrokeCap.Round) {
            moveTo(3f, 10f); lineTo(3f, 14f)
            moveTo(7.5f, 6f); lineTo(7.5f, 18f)
            moveTo(12f, 3f); lineTo(12f, 21f)
            moveTo(16.5f, 7f); lineTo(16.5f, 17f)
            moveTo(21f, 10f); lineTo(21f, 14f)
        }
    }.build()
}

private enum class ClassicAction(val id: String, val label: Int) {
    Voice("composer.microphone", R.string.voice_message_hold_to_record),
    Send("composer.send", R.string.send),
    Stop("composer.stop", R.string.cancel),
    Queue("composer.queue", R.string.chat_queue_add_message),
}

@Composable
private fun ClassicPrimaryButton(
    action: ClassicAction, enabled: Boolean, overLimit: Boolean, onHold: () -> Unit, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (fill, ink) = when {
        !enabled -> colors.onSurface.copy(alpha = .12f) to colors.onSurface.copy(alpha = .38f)
        action == ClassicAction.Stop -> colors.error to colors.onError
        action == ClassicAction.Queue -> colors.tertiary to colors.onTertiary
        action == ClassicAction.Send && overLimit -> colors.secondary to colors.onSecondary
        else -> colors.primary to colors.onPrimary
    }
    ThemeScriptActionButton(
        actionId = action.id, enabled = enabled, color = fill, onClick = onClick,
        modifier = Modifier.size(44.dp).voiceMessageHoldGesture(action == ClassicAction.Voice, slideUpCancels = true, onStart = onHold),
    ) {
        ThemeScriptIcon(
            id = action.id,
            imageVector = when (action) {
                ClassicAction.Voice -> voiceWave
                ClassicAction.Send -> Icons.Default.ArrowUpward
                ClassicAction.Stop -> Icons.Default.Stop
                ClassicAction.Queue -> Icons.Default.Queue
            },
            contentDescription = stringResource(action.label), tint = ink, modifier = Modifier.size(22.dp),
        )
    }
}
