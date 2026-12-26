package com.ai.assistance.operit.ui.host

import com.ai.assistance.operit.core.theme.studio.StudioNativePreview
import com.ai.assistance.operit.ui.theme.script.StudioScriptRuntimeImpl
import com.ai.assistance.operit.core.tools.agent.AutomationHost

import com.ai.assistance.operit.core.application.OperationFeedback
import com.ai.assistance.operit.core.navigation.AppEntry
import com.ai.assistance.operit.api.http.WebPaletteAdapter
import com.ai.assistance.operit.ui.main.MainActivity

import android.app.Application
import com.ai.assistance.operit.core.tools.packTool.uidsl.ScriptUiHost
import com.ai.assistance.operit.ui.common.composedsl.AndroidScriptUiHost
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.permissions.PermissionRequestOverlay

/** 唯一的进程级界面装配入口，只绑定无页面引用的适配器。 */
internal object PresentationBindings {
    fun install(context: Application) {
        AutomationHost.current = AndroidAutomationHost
        OKToast.initialize(context)
        AppEntry.activity = MainActivity::class.java
        WebPaletteAdapter.resolve = ::webColors
        OperationFeedback.deliver = { event ->
            val duration = if (event.extended) OKToast.LENGTH_LONG else OKToast.LENGTH_SHORT
            when (event.kind) {
                OperationFeedback.Kind.Info -> OKToast.info(context, event.text, duration)
                OperationFeedback.Kind.Success -> OKToast.success(context, event.text, duration)
                OperationFeedback.Kind.Warning -> OKToast.warning(context, event.text, duration)
                OperationFeedback.Kind.Error -> OKToast.error(context, event.text, duration)
                OperationFeedback.Kind.RequestError -> OKToast.requestError(context, event.text, duration)
            }.show()
        }
        PermissionRequestOverlay.install(context)
        ScriptUiHost.current = AndroidScriptUiHost
        StudioNativePreview.runtime = StudioScriptRuntimeImpl(context.cacheDir.resolve("theme-fonts"))
    }
}
