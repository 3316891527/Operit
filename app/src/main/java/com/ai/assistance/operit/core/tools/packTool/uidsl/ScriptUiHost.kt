package com.ai.assistance.operit.core.tools.packTool.uidsl

/** 脚本引擎只传递已有命令和回调，不持有 WebView、文件选择器或页面实例。 */
internal interface ScriptUiHost {
    fun handleControllerCommand(payloadJson: String): String
    fun openPicker(payloadJson: String, onSuccess: (String) -> Unit, onError: (String) -> Unit)

    companion object {
        lateinit var current: ScriptUiHost
    }
}
