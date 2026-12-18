package com.ai.assistance.operit.core.tools.agent

import android.content.Context
import com.ai.assistance.operit.core.tools.permissions.PermissionCapabilityResolver
import com.ai.assistance.operit.data.preferences.androidPermissionPreferences
import com.ai.assistance.operit.data.repository.UIHierarchyManager
import com.ai.assistance.operit.ui.common.displays.UIAutomationProgressOverlay
import com.ai.assistance.operit.util.media.ImagePoolManager
import kotlinx.coroutines.flow.first

/** 设备边界只绑定一次。模型切换观察模式不能替换本次任务的输入授权。 */
internal class AndroidPhoneMainDevice(
    private val context: Context,
    private val handler: ActionHandler,
    private val performance: PhoneAgentPerformance,
) : PhoneMainDevice {
    override lateinit var source: PhoneMainSource
        private set
    override lateinit var driver: PhoneUiDriver
        private set
    override val launch get() = handler.launchState
    private lateinit var validate: suspend () -> Unit

    suspend fun prepare() {
        val caps = PermissionCapabilityResolver.uiSnapshot(context)
        source = phoneMainSource(caps.canUseAccessibility, caps.hasPrivilegedShell)
            ?: throw PhoneUiException("主屏自动化需要管理员模式和可用的无障碍、Shizuku 或 Root。")
        validate = {
            val mode = androidPermissionPreferences.preferredPermissionLevelFlow.first()
            if (mode != caps.mode) throw PhoneUiException("权限模式已变化，已停止主屏操作。")
            if (source == PhoneMainSource.ACCESSIBILITY) {
                if (!UIHierarchyManager.isAccessibilityServiceEnabled(context)) throw PhoneUiException("无障碍服务已断开。")
            } else if (PermissionCapabilityResolver.statusShellSnapshot(context, caps.mode).shellBackend != caps.shellBackend) {
                throw PhoneUiException("主屏输入授权已变化。")
            }
        }
        driver = MainScreenUiDriver(context, { handler.withLocalInputFeedback(it) },
            { x, y -> handler.tapNode(x, y, source) }, performance, shell = source == PhoneMainSource.SHELL,
            shellType = handler::typeMainText, beforeInput = validate)
    }

    override suspend fun checkBackend() = validate()
    override suspend fun open(target: PhoneLaunchTarget) {
        val outcome = handler.mainAction("Launch", mapOf("app" to target.packageName))
        if (!outcome.success) throw PhoneUiException(outcome.message ?: "未能启动目标应用。")
    }
    override suspend fun frame(forModel: Boolean, register: (String) -> Unit) = handler.mainFrame(forModel, register)
    override fun release(id: String) { ImagePoolManager.removeImage(id) }
    override suspend fun tap(x: Int, y: Int) = handler.tapNode(x, y, source)
    override suspend fun drag(x: Int, y: Int, xx: Int, yy: Int) = handler.dragMain(x, y, xx, yy, source)
    override suspend fun press(key: String) = handler.pressMain(key)
    override suspend fun confirmEnter() = UIAutomationProgressOverlay.getInstance(context).confirmEnter()
}
