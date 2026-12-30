package com.ai.assistance.operit.ui.main

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.updates.UpdateManager
import com.ai.assistance.operit.data.updates.UpdateStatus
import kotlinx.coroutines.delay

@Composable
internal fun StartupUpdateNotice(
    aboutVisible: Boolean,
    onView: (UpdateStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val host = remember { SnackbarHostState() }
    val viewUpdate by rememberUpdatedState(onView)
    var finished by rememberSaveable { mutableStateOf(false) }

    // 主动打开关于页时取消延时、请求或提示，离开后不再重复提醒。
    LaunchedEffect(aboutVisible) {
        if (finished) return@LaunchedEffect
        if (!aboutVisible) {
            delay(3_000)
            val result = UpdateManager.checkForUpdates(context, BuildConfig.VERSION_NAME)
            offerStartupUpdate(
                result = result,
                showNotice = { version ->
                    val message = lifecycle.withResumed {
                        context.getString(R.string.startup_update_available, version)
                    }
                    host.showSnackbar(
                        message = message,
                        actionLabel = context.getString(R.string.startup_update_view),
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    )
                },
                onView = { viewUpdate(it) },
            )
        }
        finished = true
    }

    SnackbarHost(hostState = host, modifier = modifier.navigationBarsPadding().imePadding())
}

/** 提示仅携带本次静默检查的结果，不订阅手动检查或执行下载。 */
internal suspend fun offerStartupUpdate(
    result: UpdateStatus,
    showNotice: suspend (String) -> SnackbarResult,
    onView: (UpdateStatus) -> Unit,
) {
    val version = when (result) {
        is UpdateStatus.Available -> result.newVersion
        is UpdateStatus.PatchAvailable -> result.newVersion
        else -> return
    }
    if (showNotice(version) == SnackbarResult.ActionPerformed) onView(result)
}
