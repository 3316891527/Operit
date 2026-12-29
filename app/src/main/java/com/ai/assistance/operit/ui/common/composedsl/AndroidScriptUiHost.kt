package com.ai.assistance.operit.ui.common.composedsl

import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner

import com.ai.assistance.operit.core.tools.packTool.uidsl.ScriptUiHost

internal object AndroidScriptUiHost : ScriptUiHost {
    override suspend fun saveFile(options: org.json.JSONObject) = ToolPkgDocumentSave.save(options)
    override suspend fun windows(owner: ToolPkgRuntimeOwner, op: String, options: org.json.JSONObject) =
        com.ai.assistance.operit.services.floating.ToolPkgFloatingWindowRuntime.nativeWindows(owner, op, options)
    override fun handleControllerCommand(payloadJson: String) =
        ComposeDslWebViewHostRegistry.handleControllerCommand(payloadJson)

    override fun openPicker(payloadJson: String, onSuccess: (String) -> Unit, onError: (String) -> Unit) {
        ComposeDslFilePickerHostRegistry.openPicker(payloadJson, onSuccess, onError)
    }
}
