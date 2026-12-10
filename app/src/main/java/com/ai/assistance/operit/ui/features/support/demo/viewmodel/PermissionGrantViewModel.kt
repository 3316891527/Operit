package com.ai.assistance.operit.ui.features.support.demo.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.permissions.AndroidPermissionLevel
import com.ai.assistance.operit.core.tools.permissions.authorization.AccessibilityProviderInstaller
import com.ai.assistance.operit.core.tools.permissions.authorization.RootAuthorizer
import com.ai.assistance.operit.core.tools.permissions.authorization.ShizukuAuthorizer
import com.ai.assistance.operit.core.tools.permissions.authorization.ShizukuInstaller
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.data.preferences.androidPermissionPreferences
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.support.demo.state.PermissionGrantState
import com.ai.assistance.operit.ui.features.support.demo.state.RootPermissionStatus
import com.ai.assistance.operit.ui.features.support.demo.state.readDevicePermissionStatus
import com.ai.assistance.operit.ui.features.support.demo.state.readTerminalEnvironmentStatus
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class PermissionGrantViewModel(private val app: Application) : AndroidViewModel(app) {
    private val preferences = androidPermissionPreferences
    private val mutableState = MutableStateFlow(PermissionGrantState())
    val state = mutableState.asStateFlow()
    val currentMode: StateFlow<AndroidPermissionLevel?> = preferences.preferredPermissionLevelFlow
        .map { it ?: AndroidPermissionLevel.STANDARD }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)
    private val rootRefreshRequests = Channel<Unit>(Channel.CONFLATED)
    private val shizukuListener: () -> Unit = { refreshRequests.trySend(Unit) }
    private var terminalCheck: Job? = null

    init {
        ShizukuAuthorizer.addStateChangeListener(shizukuListener)
        viewModelScope.launch(Dispatchers.IO) {
            for (request in refreshRequests) refreshDevice()
        }
        viewModelScope.launch(Dispatchers.IO) {
            for (request in rootRefreshRequests) {
                if (!mutableState.value.requestingRoot) refreshRoot()
            }
        }
    }

    fun refresh(clearVersionCache: Boolean = false) {
        if (clearVersionCache) {
            AccessibilityProviderInstaller.clearCache()
            ShizukuInstaller.clearCache()
        }
        refreshRequests.trySend(Unit)
        rootRefreshRequests.trySend(Unit)

        // 终端探测独立运行，系统授权状态不会被终端会话的响应时间拖住。
        if (terminalCheck?.isActive != true) {
            terminalCheck = viewModelScope.launch(Dispatchers.IO) {
                try {
                    val terminal = readTerminalEnvironmentStatus(app)
                    mutableState.update { it.copy(terminal = terminal, terminalCheckFailed = false) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    AppLogger.e(TAG, "检查终端环境失败", error)
                    mutableState.update { it.copy(terminal = null, terminalCheckFailed = true) }
                }
            }
        }
    }

    private suspend fun refreshDevice() {
        mutableState.update { it.copy(refreshing = true, refreshFailed = false) }
        try {
            val device = readDevicePermissionStatus(app)
            mutableState.update { it.copy(device = device) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AppLogger.e(TAG, "刷新设备权限失败", error)
            mutableState.update { it.copy(device = null, refreshFailed = true) }
        } finally {
            mutableState.update { it.copy(refreshing = false) }
        }
    }

    private fun refreshRoot() {
        try {
            val granted = RootAuthorizer.checkRootStatus(app)
            val root = RootPermissionStatus(RootAuthorizer.isRooted.value, granted)
            mutableState.update { it.copy(root = root, rootCheckFailed = false) }
        } catch (error: Exception) {
            AppLogger.e(TAG, "检查 Root 授权失败", error)
            mutableState.update { it.copy(root = null, rootCheckFailed = true) }
        }
    }

    fun applyMode(mode: AndroidPermissionLevel, onApplied: () -> Unit) {
        if (mode == currentMode.value || mutableState.value.applyingMode) return

        mutableState.update { it.copy(applyingMode = true) }
        viewModelScope.launch {
            try {
                preferences.savePreferredPermissionLevel(mode)
                onApplied()
                refreshRegisteredTools()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e(TAG, "应用权限模式失败", error)
                OKToast.error(app, app.getString(R.string.permission_grant_apply_failed), OKToast.LENGTH_SHORT).show()
            } finally {
                mutableState.update { it.copy(applyingMode = false) }
            }
        }
    }

    private fun refreshRegisteredTools() {
        try {
            val tools = AIToolHandler.getInstance(app)
            tools.reset()
            tools.registerDefaultTools()
            OKToast.success(app, app.getString(R.string.all_tools_reregistered), OKToast.LENGTH_SHORT).show()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.e(TAG, "权限模式已保存，工具注册失败", error)
            OKToast.error(app, app.getString(R.string.plugin_registration_failed), OKToast.LENGTH_SHORT).show()
        }
    }

    fun requestShizuku() {
        ShizukuAuthorizer.requestShizukuPermission { granted ->
            viewModelScope.launch {
                if (granted) {
                    OKToast.success(app, app.getString(R.string.shizuku_demo_shizuku_permission_granted), OKToast.LENGTH_SHORT).show()
                } else {
                    OKToast.warning(app, app.getString(R.string.shizuku_demo_shizuku_permission_denied), OKToast.LENGTH_SHORT).show()
                }
                refreshRequests.trySend(Unit)
            }
        }
    }

    fun requestRoot() {
        if (mutableState.value.requestingRoot) return
        mutableState.update { it.copy(requestingRoot = true) }
        OKToast.info(app, app.getString(R.string.requesting_root_permission), OKToast.LENGTH_SHORT).show()
        viewModelScope.launch(Dispatchers.IO) {
            RootAuthorizer.requestRootPermission { granted ->
                viewModelScope.launch {
                    val root = RootPermissionStatus(RootAuthorizer.isRooted.value, granted)
                    mutableState.update { it.copy(root = root, rootCheckFailed = false, requestingRoot = false) }
                    if (granted) {
                        OKToast.success(app, app.getString(R.string.root_permission_granted), OKToast.LENGTH_SHORT).show()
                    } else {
                        OKToast.warning(app, app.getString(R.string.root_permission_denied), OKToast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    override fun onCleared() {
        ShizukuAuthorizer.removeStateChangeListener(shizukuListener)
        refreshRequests.close()
        rootRefreshRequests.close()
        super.onCleared()
    }

    private companion object {
        const val TAG = "PermissionGrantViewModel"
    }
}
