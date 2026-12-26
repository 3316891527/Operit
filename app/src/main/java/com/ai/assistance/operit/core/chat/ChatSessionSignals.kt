package com.ai.assistance.operit.core.chat

import com.ai.assistance.operit.core.tools.permissions.PermissionLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 会话级消息与权限状态，供服务、网页和原生界面共同订阅。 */
internal class ChatSessionSignals {
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _popupMessage = MutableStateFlow<String?>(null)
    val popupMessage: StateFlow<String?> = _popupMessage.asStateFlow()

    private val _masterPermissionLevel = MutableStateFlow(PermissionLevel.ASK)
    val masterPermissionLevel: StateFlow<PermissionLevel> = _masterPermissionLevel.asStateFlow()

    /** 显示错误消息 */
    fun showErrorMessage(message: String) {
        _errorMessage.value = message
    }

    /** 清除错误消息 */
    fun clearError() {
        _errorMessage.value = null
    }

    /** 显示弹出消息 */
    fun showPopupMessage(message: String) {
        _popupMessage.value = message
    }

    /** 清除弹出消息 */
    fun clearPopupMessage() {
        _popupMessage.value = null
    }

    /** 更新主权限级别 */
    fun updateMasterPermissionLevel(level: PermissionLevel) {
        _masterPermissionLevel.value = level
    }

}
