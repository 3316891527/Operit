package com.ai.assistance.operit.ui.host

import android.content.Context
import com.ai.assistance.operit.core.tools.agent.AutomationHost
import com.ai.assistance.operit.ui.common.displays.UIAutomationProgressOverlay
import com.ai.assistance.operit.ui.common.displays.UIOperationOverlay
import com.ai.assistance.operit.ui.common.displays.VirtualDisplayOverlay

internal object AndroidAutomationHost : AutomationHost {
    override fun actions(context: Context) = UIOperationOverlay.getInstance(context)
    override fun progress(context: Context) = UIAutomationProgressOverlay.getInstance(context)
    override fun display(context: Context, agentId: String) = VirtualDisplayOverlay.getInstance(context, agentId)
    override fun hide(agentId: String) = VirtualDisplayOverlay.hide(agentId)
    override fun hideAll() = VirtualDisplayOverlay.hideAll()
}
