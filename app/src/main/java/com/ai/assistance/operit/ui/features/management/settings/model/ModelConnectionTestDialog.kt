package com.ai.assistance.operit.ui.features.management.settings.model
import com.ai.assistance.operit.data.config.model.atBinding

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIService
import com.ai.assistance.operit.api.chat.model.ModelConfigConnectionTester
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestItem
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestOutcome
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestType
import com.ai.assistance.operit.data.config.model.getModelByIndex
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.ui.features.management.settings.ModelConfigSaveCoordinator
import com.ai.assistance.operit.ui.features.management.settings.components.ExpandableStatusText
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

private const val ResultRevealMillis = 160L
private const val PulsePath = "M2 12h5l3-9 5 18 3-9h4"
private const val ChatPath = "M21 11.5a9 9 0 0 1-13 8L3 21l1.4-5A9 9 0 1 1 21 11.5ZM8 10h8M8 14h5"

@Composable
internal fun ConnectionAction(
    editorId: String,
    manager: ModelConfigManager,
    coordinator: ModelConfigSaveCoordinator,
    activeBinding: suspend () -> FunctionConfigMapping,
) {
    var attempt by remember(editorId) { mutableIntStateOf(0) }
    OutlinedButton(
        onClick = { attempt = 1 },
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Icon(Icons.Default.ShowChart, null, Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.test_connection_desc), fontSize = 13.sp)
    }
    val round = attempt
    if (round == 0) return

    val context = LocalContext.current
    val dismiss = { attempt = 0 }
    // 重测只替换窗口内的内容；按配置和轮次隔离服务、进度与滚动状态。
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        key(editorId, round) {
            val mainChat = stringResource(R.string.mw_chat)
            var progress by remember { mutableStateOf(ConnectionTestProgress(mainChat, emptyList())) }
            var service by remember { mutableStateOf<AIService?>(null) }
            DisposableEffect(Unit) {
                onDispose { service?.cancelStreaming() }
            }
            LaunchedEffect(Unit) {
                try {
                    coordinator.flushAll()
                    // 每轮读取主对话的完整绑定，不把另一个配置的模型名发到正在编辑的端点。
                    val binding = activeBinding()
                    val saved = manager.requireModelConfig(binding.configId)
                    ensureActive()
                    val index = requireNotNull(saved.connectionTargetIndex(binding)) {
                        context.getString(R.string.model_probe_choose_chat)
                    }
                    progress = ConnectionTestProgress(saved.atBinding(index)).copy(targetModel = getModelByIndex(saved.modelName, index))
                    val report = ModelConfigConnectionTester.runWithProgress(
                        context, manager, saved, requestedModelIndex = index,
                        onActiveServiceChanged = { service = it },
                        onItemFinished = { item -> progress = progress.copy(results = progress.results + item, notice = null) },
                        onNotice = { progress = progress.copy(notice = it) },
                    )
                    progress = progress.copy(results = report.items, finished = true)
                } catch (e: CancellationException) {
                    if (isActive) dismiss()
                    throw e
                } catch (e: Exception) {
                    progress = progress.copy(finished = true, error = e.message.orEmpty())
                }
            }

            // 只对展示设置最短驻留时间，不阻塞下一项请求；慢请求返回后立即更新。
            var revealLimit by remember { mutableIntStateOf(0) }
            val visible = progress.visible(revealLimit)
            if (!visible.finished && visible.plan.isNotEmpty()) {
                LaunchedEffect(visible.results.size) {
                    delay(ResultRevealMillis)
                    revealLimit = visible.results.size + 1
                }
            }
            ConnectionTestContent(visible, onDismiss = dismiss, onRetry = { attempt = round + 1 })
        }
    }
}

@Composable
private fun ConnectionTestContent(
    progress: ConnectionTestProgress,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val screen = LocalConfiguration.current
    val maxWidth = minOf(580.dp, screen.screenWidthDp.dp * .95f)
    val maxHeight = screen.screenHeightDp.dp * .91f
    Surface(
        modifier = Modifier.imePadding().widthIn(max = maxWidth).fillMaxWidth().heightIn(max = maxHeight),
        shape = RoundedCornerShape(24.dp), color = colors.surface,
        border = BorderStroke(.7.dp, colors.outlineVariant.copy(alpha = .65f)),
    ) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.test_connection_desc), Modifier.weight(1f),
                    fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 28.sp)
                IconButton(onClick = onDismiss) {
                    Box(Modifier.size(34.dp).background(colors.surfaceContainerHigh, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Close, stringResource(R.string.common_close),
                            Modifier.size(19.dp), tint = colors.onSurfaceVariant)
                    }
                }
            }
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally) {
                TestSummary(progress)
                if (!progress.finished) progress.notice?.let { notice ->
                    Text(notice, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodySmall)
                }
                progress.error?.let { message ->
                    ExpandableStatusText(message.ifBlank { stringResource(R.string.unknown_error) },
                        color = colors.error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 12.dp), collapsedMaxLines = 2)
                }
                Column(Modifier.fillMaxWidth().background(colors.surfaceContainerHigh, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp)) {
                    progress.plan.forEachIndexed { index, type ->
                        if (index > 0) HorizontalDivider(color = colors.outlineVariant.copy(alpha = .55f))
                        key(type) {
                            TestRow(type, progress.results.firstOrNull { it.type == type },
                                active = progress.active == type, finished = progress.finished)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val shape = RoundedCornerShape(13.dp)
                val padding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                OutlinedButton(onClick = if (progress.finished) onRetry else onDismiss,
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp), shape = shape, contentPadding = padding) {
                    Text(stringResource(if (progress.finished) R.string.model_probe_retry else R.string.model_probe_cancel),
                        textAlign = TextAlign.Center)
                }
                if (progress.finished) {
                    Button(onClick = onDismiss, modifier = Modifier.weight(1.45f).heightIn(min = 46.dp),
                        shape = shape, contentPadding = padding) {
                        Text(stringResource(R.string.done), textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun passedColor(): Color = if (MaterialTheme.colorScheme.surface.luminance() < .4f) {
    Color(0xFF77DDC1)
} else {
    Color(0xFF08715B)
}

@Composable
private fun TestSummary(progress: ConnectionTestProgress) {
    val colors = MaterialTheme.colorScheme
    val summary = progress.summary
    val tint = when (summary) {
        ConnectionSummary.RUNNING -> colors.primary
        ConnectionSummary.PASSED -> passedColor()
        ConnectionSummary.FAILED -> colors.error
        ConnectionSummary.PARTIAL, ConnectionSummary.UNVERIFIED -> colors.tertiary
    }
    val title = when (summary) {
        ConnectionSummary.RUNNING -> R.string.model_probe_testing
        ConnectionSummary.PASSED -> R.string.connection_test_success
        ConnectionSummary.PARTIAL -> R.string.model_probe_partial
        ConnectionSummary.UNVERIFIED -> R.string.model_probe_unverified
        ConnectionSummary.FAILED -> R.string.model_probe_failed
    }
    Spacer(Modifier.height(6.dp))
    Box(Modifier.size(60.dp).background(tint.copy(alpha = .12f), CircleShape), contentAlignment = Alignment.Center) {
        when (summary) {
            ConnectionSummary.RUNNING -> CapabilityIcon(PulsePath, tint, 30.dp)
            ConnectionSummary.PASSED -> Icon(Icons.Default.CheckCircle, null, Modifier.size(30.dp), tint)
            ConnectionSummary.FAILED -> Icon(Icons.Default.Warning, null, Modifier.size(30.dp), tint)
            else -> Icon(Icons.Default.Info, null, Modifier.size(30.dp), tint)
        }
    }
    Column(Modifier.padding(top = 10.dp, bottom = 18.dp).semantics(mergeDescendants = true) {
        liveRegion = LiveRegionMode.Polite
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(title), fontWeight = FontWeight.SemiBold,
            fontSize = 19.sp, lineHeight = 26.sp, textAlign = TextAlign.Center)
        if (progress.targetModel.isNotEmpty()) {
            Text(stringResource(R.string.mw_chat) + " · " + progress.targetModel,
                style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
        }
        if (progress.plan.isNotEmpty()) Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(progress.configName, Modifier.weight(1f, fill = false), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(" · " + stringResource(R.string.model_probe_count, progress.passed, progress.plan.size),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TestRow(
    type: ModelConnectionTestType,
    item: ModelConnectionTestItem?,
    active: Boolean,
    finished: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val (path, title) = when (type) {
        ModelConnectionTestType.CHAT -> ChatPath to R.string.model_probe_chat
        ModelConnectionTestType.TOOL_CALL -> ToolCallPath to R.string.model_workspace_tool_call
        ModelConnectionTestType.IMAGE -> ImagePath to R.string.model_workspace_images
        ModelConnectionTestType.AUDIO -> AudioPath to R.string.model_workspace_audio
        ModelConnectionTestType.VIDEO -> VideoPath to R.string.model_workspace_video
    }
    val outcome = item?.outcome
    val tint = when (outcome) {
        ModelConnectionTestOutcome.PASSED -> passedColor()
        ModelConnectionTestOutcome.FAILED -> colors.error
        ModelConnectionTestOutcome.UNVERIFIED -> colors.tertiary
        null -> colors.onSurfaceVariant
    }
    val markScale by animateFloatAsState(if (item == null) .65f else 1f, tween(145), label = "resultMark")
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        CapabilityIcon(path, if (active) colors.primary else colors.onSurfaceVariant, 19.dp)
        Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
        when {
            active -> {
                val testing = stringResource(R.string.model_probe_testing)
                CircularProgressIndicator(Modifier.size(17.dp).semantics { contentDescription = testing },
                    strokeWidth = 2.dp, color = colors.primary, trackColor = colors.primary.copy(alpha = .14f))
            }
            outcome == null -> Text(
                stringResource(if (finished) R.string.api_key_pool_filter_untested else R.string.model_probe_waiting),
                modifier = Modifier.widthIn(max = 124.dp), color = tint, style = MaterialTheme.typography.bodySmall,
            )
            else -> {
                val (icon, status) = when (outcome) {
                    ModelConnectionTestOutcome.PASSED -> Icons.Default.Check to R.string.model_probe_passed
                    ModelConnectionTestOutcome.UNVERIFIED -> Icons.Default.Info to R.string.model_probe_unverified
                    ModelConnectionTestOutcome.FAILED -> Icons.Default.Warning to R.string.failed
                }
                Row(Modifier.widthIn(max = 124.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(icon, null, Modifier.size(17.dp).scale(markScale), tint)
                    Text(stringResource(status), style = MaterialTheme.typography.labelLarge, color = tint)
                }
            }
        }
    }
    val detail = when (outcome) {
        ModelConnectionTestOutcome.FAILED -> item?.error?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.unknown_error)
        ModelConnectionTestOutcome.UNVERIFIED -> stringResource(when (type) {
            ModelConnectionTestType.IMAGE -> R.string.test_media_image_unverified
            ModelConnectionTestType.AUDIO -> R.string.test_media_audio_unverified
            ModelConnectionTestType.VIDEO -> R.string.test_media_video_unverified
            else -> R.string.test_media_unverified
        })
        else -> null
    }
    if (detail != null) {
        ExpandableStatusText(text = detail, color = tint, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 29.dp, bottom = 12.dp), collapsedMaxLines = 2)
    }
}
