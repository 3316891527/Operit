package com.ai.assistance.operit.ui.features.conversation.chat.viewmodel

import android.content.Intent
import com.ai.assistance.operit.core.chat.ChatSessionSignals
import com.ai.assistance.operit.core.tools.permissions.PermissionLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 委托类，负责管理UI状态相关功能 */
class UiStateDelegate internal constructor(private val signals: ChatSessionSignals) {
    val errorMessage get() = signals.errorMessage
    val popupMessage get() = signals.popupMessage
    val masterPermissionLevel get() = signals.masterPermissionLevel
    fun showErrorMessage(message: String) = signals.showErrorMessage(message)
    fun showPopupMessage(message: String) = signals.showPopupMessage(message)
    fun clearError() = signals.clearError()
    fun clearPopupMessage() = signals.clearPopupMessage()
    fun updateMasterPermissionLevel(level: PermissionLevel) = signals.updateMasterPermissionLevel(level)

    // 文件选择器请求
    private val _fileChooserRequest = MutableStateFlow<Intent?>(null)
    val fileChooserRequest: StateFlow<Intent?> = _fileChooserRequest.asStateFlow()

    /** 请求文件选择器 */
    fun requestFileChooser(intent: Intent) {
        _fileChooserRequest.value = intent
    }

    /** 清除文件选择器请求 */
    fun clearFileChooserRequest() {
        _fileChooserRequest.value = null
    }
}
