package com.ai.assistance.operit.core.tools.packTool.uidsl

import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner

/** 脚本引擎只传递已有命令和回调，不持有 WebView、文件选择器或页面实例。 */
internal interface ScriptUiHost {
    suspend fun saveFile(options: org.json.JSONObject): org.json.JSONObject
    suspend fun windows(owner: ToolPkgRuntimeOwner, op: String, options: org.json.JSONObject): org.json.JSONObject
    fun handleControllerCommand(payloadJson: String): String
    fun openPicker(payloadJson: String, onSuccess: (String) -> Unit, onError: (String) -> Unit)

    companion object {
        lateinit var current: ScriptUiHost
    }
}
