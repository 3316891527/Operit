package com.ai.assistance.operit.ui.features.management.settings.sections

import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.management.settings.DebouncedModelConfigAutoSaveEffect
import com.ai.assistance.operit.ui.features.management.settings.ModelConfigSaveCoordinator
import com.ai.assistance.operit.ui.features.management.settings.RegisterModelConfigSaveAction
import com.ai.assistance.operit.ui.features.management.settings.contextsummary.WorkspaceNumberEditor
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceLine
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private data class RequestQueueDraft(val requestsPerMinute: Int, val concurrentRequests: Int)
private enum class RequestQueueField { CONCURRENCY, RATE }

internal fun parseRequestQueueLimit(value: String): Int? =
    if (value.isEmpty()) 0 else value.toIntOrNull()?.takeIf { it >= 0 }

@Composable
fun AdvancedSettingsSection(
    config: ModelConfigData,
    configManager: ModelConfigManager,
    saveCoordinator: ModelConfigSaveCoordinator,
    showNotification: (String, OKToast.Kind) -> Unit,
) {
    val context = LocalContext.current
    val incoming = RequestQueueDraft(config.requestLimitPerMinute, config.maxConcurrentRequests)
    var draft by remember(config.id) { mutableStateOf(incoming) }
    var persisted by remember(config.id) { mutableStateOf(incoming) }
    var editing by remember(config.id) { mutableStateOf<RequestQueueField?>(null) }
    val saveMutex = remember(config.id) { Mutex() }
    LaunchedEffect(incoming) {
        draft = RequestQueueDraft(
            if (draft.requestsPerMinute == persisted.requestsPerMinute) incoming.requestsPerMinute else draft.requestsPerMinute,
            if (draft.concurrentRequests == persisted.concurrentRequests) incoming.concurrentRequests else draft.concurrentRequests,
        )
        persisted = incoming
    }
    suspend fun persistQueue() {
        saveMutex.withLock {
            // 队列设置实际写入后刷新运行中的服务；没有变更时不重建服务。
            val snapshot = draft
            if (snapshot == persisted) return@withLock
            configManager.updateRequestQueueSettings(config.id, snapshot.requestsPerMinute, snapshot.concurrentRequests)
            EnhancedAIService.refreshAllServices(configManager.appContext)
            persisted = snapshot
        }
    }
    RegisterModelConfigSaveAction(saveCoordinator, "request-queue:${config.id}") { _ -> persistQueue() }
    DebouncedModelConfigAutoSaveEffect(
        effectKey = config.id,
        valueProvider = { draft },
        persist = { persistQueue() },
        onError = { error ->
            AppLogger.e("RequestQueueSettings", "保存请求队列设置失败", error)
            showNotification(context.getString(R.string.save_failed) + ": " + error.message.orEmpty(), OKToast.Kind.Error)
        },
    )
    val unlimited = stringResource(R.string.model_v51_unlimited)
    WorkspaceLine(
        label = stringResource(R.string.model_v51_concurrent_requests),
        value = if (draft.concurrentRequests == 0) unlimited else draft.concurrentRequests.toString(),
        onClick = { editing = RequestQueueField.CONCURRENCY },
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    WorkspaceLine(
        label = stringResource(R.string.request_limit_per_minute),
        value = if (draft.requestsPerMinute == 0) unlimited else draft.requestsPerMinute.toString(),
        onClick = { editing = RequestQueueField.RATE },
    )
    editing?.let { field ->
        val isConcurrency = field == RequestQueueField.CONCURRENCY
        val value = if (isConcurrency) draft.concurrentRequests else draft.requestsPerMinute
        WorkspaceNumberEditor(
            title = stringResource(if (isConcurrency) R.string.model_v51_concurrent_requests else R.string.request_limit_per_minute),
            value = value.toString(),
            keyboardType = KeyboardType.Number,
            help = stringResource(if (isConcurrency) R.string.max_concurrent_requests_desc else R.string.request_limit_per_minute_desc),
            validate = { if (parseRequestQueueLimit(it) == null) context.getString(R.string.model_v51_non_negative_integer) else null },
            onDismiss = { editing = null },
            onSave = {
                val limit = requireNotNull(parseRequestQueueLimit(it))
                draft = if (isConcurrency) draft.copy(concurrentRequests = limit) else draft.copy(requestsPerMinute = limit)
                editing = null
            },
        )
    }
}
