package com.ai.assistance.operit.ui.common.composedsl

import com.ai.assistance.operit.core.tools.packTool.uidsl.ScriptUiHost

internal object AndroidScriptUiHost : ScriptUiHost {
    override fun handleControllerCommand(payloadJson: String) =
        ComposeDslWebViewHostRegistry.handleControllerCommand(payloadJson)

    override fun openPicker(payloadJson: String, onSuccess: (String) -> Unit, onError: (String) -> Unit) {
        ComposeDslFilePickerHostRegistry.openPicker(payloadJson, onSuccess, onError)
    }
}
