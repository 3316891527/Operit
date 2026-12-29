package com.ai.assistance.operit.core.tools.permissions

import com.ai.assistance.operit.core.tools.protocol.AITool

/** 主线程上的确认入口。存储、超时与授权结果只由权限系统处理。 */
internal interface ToolPermissionPrompt {
    fun dismiss()
    fun hasOverlayPermission(): Boolean
    fun requestOverlayPermission()
    fun show(tool: AITool, operationDescription: String, onResult: (PermissionRequestResult) -> Unit)
}
