package com.ai.assistance.operit.core.tools.agent

import android.content.Context

/** 实际窗口由宿主管理；运行期只控制当前任务反馈，不拥有窗口或图标。 */
internal interface AutomationHost {
    fun actions(context: Context): ActionFeedback
    fun progress(context: Context): TaskProgress
    fun display(context: Context, agentId: String): AgentDisplay
    fun hide(agentId: String)
    fun hideAll()

    companion object {
        lateinit var current: AutomationHost
    }
}

internal interface ActionFeedback {
    fun beginAgentSession()
    fun endAgentSession()
    fun showTap(x: Int, y: Int, autoHideDelayMs: Long = 1500)
    fun showSwipe(startX: Int, startY: Int, endX: Int, endY: Int, autoHideDelayMs: Long = 1500)
    fun showAgentTap(x: Int, y: Int, delivered: Boolean, source: String? = null)
    fun showTextInput(x: Int, y: Int, text: String, autoHideDelayMs: Long = 2000)
    fun hide()
    fun hideImmediately()
    suspend fun setVisibleForScreenshot(visible: Boolean)
}

internal interface TaskProgress {
    fun setBorderEnabled(enabled: Boolean)
    fun show(
        totalSteps: Int,
        initialStatus: PhoneAgentStatus,
        onCancel: () -> Unit,
        onToggleTakeOver: (Boolean) -> Unit
    )
    fun updateProgress(currentStep: Int, totalSteps: Int, status: PhoneAgentStatus)
    fun hide()
    suspend fun setInputPassthrough(enabled: Boolean): Unit
    suspend fun setOverlayVisible(visible: Boolean)
}

internal interface AgentDisplay {
    fun show(displayId: Int)
    fun updateCurrentAppPackageName(packageName: String?)
    suspend fun captureCurrentFramePng(): ByteArray?
    fun showAutomationControls(
        totalSteps: Int,
        initialStatus: PhoneAgentStatus,
        onTogglePauseResume: (Boolean) -> Unit,
        onExit: () -> Unit
    )
    fun updateAutomationProgress(currentStep: Int, totalSteps: Int, status: PhoneAgentStatus)
    fun hideAutomationControls()
    fun setShowerBorderVisible(visible: Boolean)
}
