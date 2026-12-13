package com.ai.assistance.operit.ui.features.management.settings.model

import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton

import com.ai.assistance.operit.ui.common.oktoast.OKToast

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.management.settings.functional.FunctionThinkingControls
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.util.AssetCopyUtils
import com.ai.assistance.operit.api.chat.AIServiceFactory
import com.ai.assistance.operit.api.chat.model.MediaCapabilityProbe
import com.ai.assistance.operit.core.chat.media.MediaLinkBuilder
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestOutcome
import com.ai.assistance.operit.ui.features.management.settings.components.ExpandableStatusText
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.embedding.MemoryEmbeddingModelResolver
import com.ai.assistance.operit.services.CloudEmbeddingService
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.data.config.model.getModelByIndex
import com.ai.assistance.operit.data.config.model.getValidModelIndex
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.core.config.FunctionalPrompts
import com.ai.assistance.operit.util.media.ImagePoolManager
import com.ai.assistance.operit.util.media.MediaPoolManager
import com.ai.assistance.operit.util.android.LocaleUtils
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelFunctionEditor(
    functionType: FunctionType,
    currentConfig: ModelConfigSummary,
    currentModelIndex: Int,
    currentMapping: FunctionConfigMapping,
    onThinkingChanged: (Boolean, String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val modelConfigManager = remember { ModelConfigManager(context) }
    var isTestingConnection by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<FunctionTestDisplay?>(null) }
    var mediaSupportWarningResId by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(functionType, currentConfig.id) {
        mediaSupportWarningResId = null
        if (
            functionType != FunctionType.IMAGE_RECOGNITION &&
            functionType != FunctionType.AUDIO_RECOGNITION &&
            functionType != FunctionType.VIDEO_RECOGNITION
        ) {
            return@LaunchedEffect
        }

        val configId = currentConfig.id
        val fullConfig: ModelConfigData = try {
            modelConfigManager.getModelConfigFlow(configId).first()
        } catch (e: Exception) {
            return@LaunchedEffect
        }

        val isSupported = when (functionType) {
            FunctionType.IMAGE_RECOGNITION -> fullConfig.enableDirectImageProcessing
            FunctionType.AUDIO_RECOGNITION -> fullConfig.enableDirectAudioProcessing
            FunctionType.VIDEO_RECOGNITION -> fullConfig.enableDirectVideoProcessing
            else -> true
        }

        if (!isSupported) {
            mediaSupportWarningResId = when (functionType) {
                FunctionType.IMAGE_RECOGNITION -> R.string.functional_config_warning_image_unsupported
                FunctionType.AUDIO_RECOGNITION -> R.string.functional_config_warning_audio_unsupported
                FunctionType.VIDEO_RECOGNITION -> R.string.functional_config_warning_video_unsupported
                else -> null
            }
        }
    }
    Text(getFunctionDescription(functionType), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(getModelByIndex(currentConfig.modelName, currentModelIndex), style = MaterialTheme.typography.titleSmall)
    if (functionType != FunctionType.CHAT && functionType != FunctionType.MEMORY_EMBEDDING) {
        FunctionThinkingControls(
                currentConfig = currentConfig,
                currentModelIndex = currentModelIndex,
                currentMapping = currentMapping,
                onThinkingChanged = onThinkingChanged
        )
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = mediaSupportWarningResId != null
    ) {
        val warningResId = mediaSupportWarningResId
        if (warningResId != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(id = warningResId),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }

    // 测试结果显示
    androidx.compose.animation.AnimatedVisibility(
        visible = testResult != null,
        enter = fadeIn() + slideInHorizontally(),
        exit = fadeOut() + slideOutHorizontally()
    ) {
        testResult?.let { result ->
            val color =
                    when (result.outcome) {
                        ModelConnectionTestOutcome.PASSED ->
                            MaterialTheme.colorScheme.primary
                        ModelConnectionTestOutcome.UNVERIFIED ->
                            MaterialTheme.colorScheme.tertiary
                        ModelConnectionTestOutcome.FAILED ->
                            MaterialTheme.colorScheme.error
                    }
            val icon =
                    when (result.outcome) {
                        ModelConnectionTestOutcome.PASSED ->
                            Icons.Default.CheckCircle
                        ModelConnectionTestOutcome.UNVERIFIED ->
                            Icons.Default.Info
                        ModelConnectionTestOutcome.FAILED ->
                            Icons.Default.Warning
                    }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp).fillMaxWidth()
            ) {
                Icon(
                        icon,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                ExpandableStatusText(
                        text = result.message,
                        color = color,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                )
            }
        }
    }
    // 测试按钮
    OutlinedButton(
        onClick = {
            scope.launch {
                isTestingConnection = true
                testResult = null
                val cleanupTasks = mutableListOf<() -> Unit>()
                try {
                    val configId = currentConfig.id
                    val fullConfig =
                            modelConfigManager.getModelConfigFlow(configId).first()

                    // 根据 modelIndex 选择具体的模型
                    val actualIndex = getValidModelIndex(fullConfig.modelName, currentModelIndex)
                    val selectedModelName = getModelByIndex(fullConfig.modelName, actualIndex)
                    val configWithSelectedModel = fullConfig.copy(modelName = selectedModelName)

                    val service by lazy {
                            AIServiceFactory.createService(
                                    config = configWithSelectedModel,
                                    modelConfigManager = modelConfigManager,
                                    context = context
                            )
                    }

                    val useEnglish = !LocaleUtils.usesChineseContent(context)
                    val result = when (functionType) {
                        FunctionType.MEMORY_EMBEDDING -> {
                            val model = MemoryEmbeddingModelResolver(context).resolve()
                            val vector = CloudEmbeddingService(context).generateEmbeddingOrThrow(
                                model, context.getString(R.string.memory_embedding_function_probe)
                            )
                            context.getString(R.string.memory_embedding_function_test_success,
                                requireNotNull(model).modelName, vector.vector.size)
                        }
                        FunctionType.SUMMARY -> {
                            val enhancedService = EnhancedAIService.getInstance(context)
                            val sampleMessages =
                                listOf(
                                    "user" to "Connection test: summarize this short dialog.",
                                    "assistant" to "Sure, I can help with summaries."
                                )
                            enhancedService.generateSummary(
                                sampleMessages,
                                recordTokenUsage = false,
                                onNonFatalError = { error ->
                                    OKToast.requestError(context,
                                        context.getString(R.string.chat_summarize_generation_failed, error) + "\n" +
                                            context.getString(R.string.enhanced_retrying_request)
                                    ).show()
                                },
                            )
                        }
                        FunctionType.TITLE_GENERATION -> {
                            val enhancedService = EnhancedAIService.getInstance(context)
                            enhancedService.generateConversationTitle(
                                userText = context.getString(R.string.functional_config_test_title_generation_user_text),
                                recordTokenUsage = false,
                            )
                        }
                        FunctionType.TRANSLATION -> {
                            val enhancedService = EnhancedAIService.getInstance(context)
                            enhancedService.translateText(
                                "Connection test: translate me.",
                                recordTokenUsage = false,
                            )
                        }
                        FunctionType.IMAGE_RECOGNITION -> {
                            val imageFile =
                                AssetCopyUtils.copyAssetToCache(
                                    context,
                                    MediaCapabilityProbe.IMAGE_ASSET_PATH
                                )
                            val imageId = ImagePoolManager.addImage(imageFile.absolutePath)
                            if (imageId == "error") {
                                throw IllegalStateException("Failed to create test image")
                            }
                            cleanupTasks.add {
                                ImagePoolManager.removeImage(imageId)
                                runCatching { imageFile.delete() }
                            }
                            val prompt =
                                buildString {
                                    append(MediaLinkBuilder.image(context, imageId))
                                    append("\n")
                                    append(MediaCapabilityProbe.IMAGE_PROMPT)
                                }
                            val parameters =
                                modelConfigManager.getModelParametersForConfig(configWithSelectedModel.id)
                            val buffer = StringBuilder()
                            service.sendMessage(
                                context,
                                listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
                                parameters,
                                stream = false,
                                enableRetry = false,
                                recordTokenUsage = false,
                            )
                                .collect { chunk -> buffer.append(chunk) }
                            buffer.toString()
                        }
                        FunctionType.AUDIO_RECOGNITION -> {
                            val audioFile =
                                AssetCopyUtils.copyAssetToCache(
                                    context,
                                    MediaCapabilityProbe.AUDIO_ASSET_PATH
                                )
                            val audioId = MediaPoolManager.addMedia(audioFile.absolutePath, "audio/mpeg")
                            if (audioId == "error") {
                                throw IllegalStateException("Failed to create test audio")
                            }
                            cleanupTasks.add {
                                MediaPoolManager.removeMedia(audioId)
                                runCatching { audioFile.delete() }
                            }
                            val prompt =
                                buildString {
                                    append(MediaLinkBuilder.audio(context, audioId))
                                    append("\n")
                                    append(MediaCapabilityProbe.AUDIO_PROMPT)
                                }
                            val parameters =
                                modelConfigManager.getModelParametersForConfig(configWithSelectedModel.id)
                            val buffer = StringBuilder()
                            service.sendMessage(
                                context,
                                listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
                                parameters,
                                stream = false,
                                enableRetry = false,
                                recordTokenUsage = false,
                            )
                                .collect { chunk -> buffer.append(chunk) }
                            buffer.toString()
                        }
                        FunctionType.VIDEO_RECOGNITION -> {
                            val videoFile =
                                AssetCopyUtils.copyAssetToCache(
                                    context,
                                    MediaCapabilityProbe.VIDEO_ASSET_PATH
                                )
                            val videoId = MediaPoolManager.addMedia(videoFile.absolutePath, "video/mp4")
                            if (videoId == "error") {
                                throw IllegalStateException("Failed to create test video")
                            }
                            cleanupTasks.add {
                                MediaPoolManager.removeMedia(videoId)
                                runCatching { videoFile.delete() }
                            }
                            val prompt =
                                buildString {
                                    append(MediaLinkBuilder.video(context, videoId))
                                    append("\n")
                                    append(MediaCapabilityProbe.VIDEO_PROMPT)
                                }
                            val parameters =
                                modelConfigManager.getModelParametersForConfig(configWithSelectedModel.id)
                            val buffer = StringBuilder()
                            service.sendMessage(
                                context,
                                listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
                                parameters,
                                stream = false,
                                enableRetry = false,
                                recordTokenUsage = false,
                            )
                                .collect { chunk -> buffer.append(chunk) }
                            buffer.toString()
                        }
                        FunctionType.GREP -> {
                            val prompt =
                                FunctionalPrompts.grepContextSelectPrompt(
                                    intent = context.getString(R.string.functional_config_test_grep_intent),
                                    displayPath = context.getString(R.string.functional_config_test_grep_display_path),
                                    candidatesDigest = context.getString(R.string.functional_config_test_grep_candidates_digest),
                                    maxResults = 1,
                                    useEnglish = useEnglish
                                )
                            val parameters =
                                modelConfigManager.getModelParametersForConfig(configWithSelectedModel.id)
                            val buffer = StringBuilder()
                            service.sendMessage(
                                context,
                                listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
                                parameters,
                                stream = false,
                                enableRetry = false,
                                recordTokenUsage = false,
                            )
                                .collect { chunk -> buffer.append(chunk) }
                            buffer.toString()
                        }
                        FunctionType.UI_CONTROLLER -> {
                            val systemPrompt = FunctionalPrompts.uiControllerPrompt(useEnglish)
                            val userPrompt =
                                context.getString(R.string.functional_config_test_ui_controller_prompt)
                            val parameters =
                                modelConfigManager.getModelParametersForConfig(configWithSelectedModel.id)
                            val buffer = StringBuilder()
                            service.sendMessage(
                                context,
                                listOf(
                                    PromptTurn(kind = PromptTurnKind.SYSTEM, content = systemPrompt),
                                    PromptTurn(kind = PromptTurnKind.USER, content = userPrompt)
                                ),
                                parameters,
                                stream = false,
                                enableRetry = false,
                                recordTokenUsage = false,
                            ).collect { chunk -> buffer.append(chunk) }
                            buffer.toString()
                        }
                        FunctionType.MEMORY -> {
                            val existingMemoriesPrompt =
                                FunctionalPrompts.knowledgeGraphNoExistingMemoriesMessage(useEnglish)
                            val existingFoldersPrompt =
                                FunctionalPrompts.knowledgeGraphExistingFoldersPrompt(emptyList(), useEnglish)
                            val systemPrompt =
                                FunctionalPrompts.buildKnowledgeGraphExtractionPrompt(
                                    duplicatesPromptPart = "",
                                    existingMemoriesPrompt = existingMemoriesPrompt,
                                    existingFoldersPrompt = existingFoldersPrompt,
                                    useEnglish = useEnglish,
                                    memoryExtractionCustomRules = ""
                                )
                            val userPrompt =
                                context.getString(R.string.functional_config_test_memory_prompt)
                            val parameters =
                                modelConfigManager.getModelParametersForConfig(configWithSelectedModel.id)
                            val buffer = StringBuilder()
                            service.sendMessage(
                                context,
                                listOf(
                                    PromptTurn(kind = PromptTurnKind.SYSTEM, content = systemPrompt),
                                    PromptTurn(kind = PromptTurnKind.USER, content = userPrompt)
                                ),
                                parameters,
                                stream = false,
                                enableRetry = false,
                                recordTokenUsage = false,
                            ).collect { chunk -> buffer.append(chunk) }
                            buffer.toString()
                        }
                        FunctionType.CHAT -> {
                            val parameters =
                                modelConfigManager.getModelParametersForConfig(configWithSelectedModel.id)
                            val buffer = StringBuilder()
                            service.sendMessage(
                                context,
                                listOf(PromptTurn(kind = PromptTurnKind.USER, content = "Hi")),
                                parameters,
                                stream = false,
                                enableRetry = false,
                                recordTokenUsage = false,
                            )
                                .collect { chunk -> buffer.append(chunk) }
                            buffer.toString()
                        }
                        FunctionType.ROLE_RESPONSE_PLANNER -> {
                            val parameters =
                                modelConfigManager.getModelParametersForConfig(configWithSelectedModel.id)
                            val prompt =
                                "Connection test: return {\"order\":[{\"id\":\"test\",\"speak\":true}]} only."
                            val buffer = StringBuilder()
                            service.sendMessage(
                                context,
                                listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
                                parameters,
                                stream = false,
                                enableRetry = false,
                                recordTokenUsage = false,
                            )
                                .collect { chunk -> buffer.append(chunk) }
                            buffer.toString()
                        }
                    }
                    testResult =
                        FunctionTestDisplay.fromResponse(
                            context = context,
                            functionType = functionType,
                            response = result
                        )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.ai.assistance.operit.util.logging.AppLogger.e("FunctionalConfig", "功能模型连接测试失败：$functionType", e)
                    testResult =
                        FunctionTestDisplay(
                            outcome = ModelConnectionTestOutcome.FAILED,
                            message =
                                context.getString(
                                    R.string.test_connection_failed,
                                    e.message ?: ""
                                )
                        )
                } finally {
                    cleanupTasks.forEach { task -> runCatching { task() } }
                    isTestingConnection = false
                }
            }
        },
        enabled = !isTestingConnection,
        modifier = Modifier.height(32.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        shape = RoundedCornerShape(4.dp)
    ) {
        if (isTestingConnection) {
            CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
            )
        } else {
            Icon(
                    Icons.Default.Dns,
                    contentDescription = stringResource(id = R.string.test_connection_desc),
                    modifier = Modifier.size(16.dp)
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(stringResource(id = R.string.test), style = MaterialTheme.typography.bodySmall)
    }
}

// 获取功能类型的显示名称
@Composable
fun getFunctionDisplayName(functionType: FunctionType): String {
    return when (functionType) {
        FunctionType.CHAT -> stringResource(id = R.string.function_type_chat)
        FunctionType.SUMMARY -> stringResource(id = R.string.function_type_summary)
        FunctionType.TITLE_GENERATION -> stringResource(id = R.string.function_type_title_generation)
        FunctionType.MEMORY -> stringResource(id = R.string.function_type_memory)
        FunctionType.MEMORY_EMBEDDING -> stringResource(R.string.function_type_memory_embedding)
        FunctionType.UI_CONTROLLER -> stringResource(id = R.string.function_type_ui_controller)
        FunctionType.TRANSLATION -> stringResource(id = R.string.function_type_translation)
        FunctionType.GREP -> stringResource(id = R.string.function_type_grep)
        FunctionType.ROLE_RESPONSE_PLANNER -> stringResource(id = R.string.function_type_role_response_planner)
        FunctionType.IMAGE_RECOGNITION -> stringResource(id = R.string.function_type_image_recognition)
        FunctionType.AUDIO_RECOGNITION -> stringResource(id = R.string.function_type_audio_recognition)
        FunctionType.VIDEO_RECOGNITION -> stringResource(id = R.string.function_type_video_recognition)
    }
}

// 获取功能类型的描述
@Composable
fun getFunctionDescription(functionType: FunctionType): String {
    return  when (functionType) {
        FunctionType.CHAT -> stringResource(id = R.string.function_desc_chat)
        FunctionType.SUMMARY -> stringResource(id = R.string.function_desc_summary)
        FunctionType.TITLE_GENERATION -> stringResource(id = R.string.function_desc_title_generation)
        FunctionType.MEMORY -> stringResource(id = R.string.function_desc_memory)
        FunctionType.MEMORY_EMBEDDING -> stringResource(R.string.function_desc_memory_embedding)
        FunctionType.UI_CONTROLLER -> stringResource(id = R.string.function_desc_ui_controller)
        FunctionType.TRANSLATION -> stringResource(id = R.string.function_desc_translation)
        FunctionType.GREP -> stringResource(id = R.string.function_desc_grep)
        FunctionType.ROLE_RESPONSE_PLANNER -> stringResource(id = R.string.function_desc_role_response_planner)
        FunctionType.IMAGE_RECOGNITION -> stringResource(id = R.string.function_desc_image_recognition)
        FunctionType.AUDIO_RECOGNITION -> stringResource(id = R.string.function_desc_audio_recognition)
        FunctionType.VIDEO_RECOGNITION -> stringResource(id = R.string.function_desc_video_recognition)
    }
}

private data class FunctionTestDisplay(
    val outcome: ModelConnectionTestOutcome,
    val message: String
) {
    companion object {
        fun fromResponse(
            context: android.content.Context,
            functionType: FunctionType,
            response: String
        ): FunctionTestDisplay {
            val understoodRes =
                when (functionType) {
                    FunctionType.IMAGE_RECOGNITION -> R.string.test_media_image_understood
                    FunctionType.AUDIO_RECOGNITION -> R.string.test_media_audio_understood
                    FunctionType.VIDEO_RECOGNITION -> R.string.test_media_video_understood
                    else -> null
                }
            val unverifiedRes =
                when (functionType) {
                    FunctionType.IMAGE_RECOGNITION -> R.string.test_media_image_unverified
                    FunctionType.AUDIO_RECOGNITION -> R.string.test_media_audio_unverified
                    FunctionType.VIDEO_RECOGNITION -> R.string.test_media_video_unverified
                    else -> null
                }
            if (understoodRes == null || unverifiedRes == null) {
                return FunctionTestDisplay(
                    outcome = ModelConnectionTestOutcome.PASSED,
                    message =
                        response.ifBlank {
                            context.getString(R.string.test_connection_success)
                        }
                )
            }
            val matched =
                when (functionType) {
                    FunctionType.IMAGE_RECOGNITION -> MediaCapabilityProbe.matchesImage(response)
                    FunctionType.AUDIO_RECOGNITION -> MediaCapabilityProbe.matchesAudio(response)
                    FunctionType.VIDEO_RECOGNITION -> MediaCapabilityProbe.matchesVideo(response)
                    else -> false
                }
            return if (matched) {
                FunctionTestDisplay(
                    outcome = ModelConnectionTestOutcome.PASSED,
                    message = context.getString(understoodRes)
                )
            } else {
                FunctionTestDisplay(
                    outcome = ModelConnectionTestOutcome.UNVERIFIED,
                    message = context.getString(unverifiedRes)
                )
            }
        }
    }
}
