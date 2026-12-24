package com.ai.assistance.operit.ui.host

import android.app.Application
import com.ai.assistance.operit.core.tools.packTool.uidsl.ScriptUiHost
import com.ai.assistance.operit.ui.common.composedsl.AndroidScriptUiHost
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.permissions.PermissionRequestOverlay

/** 唯一的进程级界面装配入口，只绑定无页面引用的适配器。 */
internal object PresentationBindings {
    fun install(context: Application) {
        OKToast.initialize(context)
        PermissionRequestOverlay.install(context)
        ScriptUiHost.current = AndroidScriptUiHost
    }
}
