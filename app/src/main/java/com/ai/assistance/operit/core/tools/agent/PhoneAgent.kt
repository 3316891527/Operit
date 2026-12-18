package com.ai.assistance.operit.core.tools.agent
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.stats.TokenRequestSource

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.view.KeyEvent
import androidx.core.content.FileProvider
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIService
import com.ai.assistance.operit.core.chat.hooks.toPromptTurns
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.core.tools.AppListData
import com.ai.assistance.operit.core.tools.builtin.ui.StandardUITools
import com.ai.assistance.operit.core.tools.permissions.PermissionCapabilityResolver
import com.ai.assistance.operit.core.tools.permissions.AndroidPermissionLevel
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import com.ai.assistance.operit.core.tools.protocol.ToolResult
import com.ai.assistance.operit.data.preferences.AndroidPermissionPreferences
import com.ai.assistance.operit.data.preferences.DisplayPreferencesManager
import com.ai.assistance.operit.data.preferences.androidPermissionPreferences
import com.ai.assistance.operit.services.FloatingChatService
import com.ai.assistance.operit.ui.common.displays.PhoneAgentUiStatus
import com.ai.assistance.operit.ui.common.displays.UIAutomationProgressOverlay
import com.ai.assistance.operit.ui.common.displays.UIOperationOverlay
import com.ai.assistance.operit.ui.common.displays.VirtualDisplayOverlay
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.android.LocaleUtils
import com.ai.assistance.operit.util.media.ImageOutputFormat
import com.ai.assistance.operit.util.media.ImagePoolManager
import com.ai.assistance.operit.util.media.ImageRegistrationOptions
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Configuration for the PhoneAgent. */
data class AgentConfig(
    val maxSteps: Int = 20
)

/** Result of a single agent step. */
data class StepResult(
    val success: Boolean,
    val finished: Boolean,
    val action: ParsedAgentAction?,
    val thinking: String?,
    val message: String? = null
)

/** Parsed action from the model's response. */
data class ParsedAgentAction(
    val metadata: String,
    val actionName: String?,
    val fields: Map<String, String>
)

private data class PrivilegedExecutionState(
    val isAdbOrHigher: Boolean
)

private fun resolvePrivilegedExecutionState(
    context: Context,
    androidPermissionPreferences: AndroidPermissionPreferences,
    onExperimentalFlagReadError: ((Exception) -> Unit)? = null
): PrivilegedExecutionState {
    val preferredLevel = androidPermissionPreferences.getPreferredPermissionLevel()
        ?: AndroidPermissionLevel.STANDARD

    val capabilities = PermissionCapabilityResolver.shellSnapshot(context, preferredLevel)
    var isAdbOrHigher = capabilities.hasPrivilegedShell

    if (isAdbOrHigher) {
        val experimentalEnabled = try {
            DisplayPreferencesManager.getInstance(context).isExperimentalVirtualDisplayEnabled()
        } catch (e: Exception) {
            onExperimentalFlagReadError?.invoke(e)
            true
        }
        if (!experimentalEnabled) {
            isAdbOrHigher = false
        }
    }

    return PrivilegedExecutionState(
        isAdbOrHigher = isAdbOrHigher
    )
}

/** 主屏可使用无障碍节点和纯文本模型；截图路径要求控制器明确启用图片输入。 */
class PhoneAgent(
    private val context: Context,
    private val config: AgentConfig,
    private val uiService: AIService,
    private val actionHandler: ActionHandler,
    val agentId: String = "default",
    private val cleanupOnFinish: Boolean = (agentId != "default"),
) {
    private val performance = PhoneAgentPerformance()
    val performanceSummary: String get() = performance.summary()
    var completedSuccessfully: Boolean = false
        private set
    internal var allowImages = true
    private val takeoverEpoch = java.util.concurrent.atomic.AtomicLong()
    private val corrections = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val guide: (String) -> Unit = { text ->
        takeoverEpoch.incrementAndGet()
        corrections.add(text)
    }

    private fun toggleTakeover(flow: MutableStateFlow<Boolean>?, paused: Boolean) {
        if (paused) takeoverEpoch.incrementAndGet()
        flow?.value = paused
    }
    private var lastActionFeedback = ""
    private var _stepCount = 0
    val stepCount: Int
        get() = _stepCount

    private val _contextHistory = mutableListOf<Pair<String, String>>()
    val contextHistory: List<Pair<String, String>>
        get() = _contextHistory.toList()

    private var pauseFlow: StateFlow<Boolean>? = null

    private val requiresVirtualScreen: Boolean = agentId.isNotBlank() && agentId != "default"
    private val isMainScreenAgent: Boolean = agentId.isBlank() || agentId == "default"

    init {
        actionHandler.setAgentId(agentId)
    }

    // Only stable, localized phases reach an overlay; full results still reach onStep/context.
    private fun progressStatusFor(result: StepResult): PhoneAgentUiStatus = when {
        !result.success -> PhoneAgentUiStatus.Unconfirmed
        result.action?.actionName == "Take_over" -> PhoneAgentUiStatus.NeedsUser
        result.finished -> PhoneAgentUiStatus.Completed
        result.action?.metadata == "do" -> progressStatusForAction(result.action.actionName)
        else -> PhoneAgentUiStatus.Planning
    }

    private fun progressStatusForAction(actionName: String?): PhoneAgentUiStatus = when (actionName) {
        "Launch" -> PhoneAgentUiStatus.EnteringApp
        "Tap" -> PhoneAgentUiStatus.Tapping
        "Type" -> PhoneAgentUiStatus.Typing
        "Swipe" -> PhoneAgentUiStatus.Swiping
        "Back" -> PhoneAgentUiStatus.Back
        "Home" -> PhoneAgentUiStatus.Home
        "Wait" -> PhoneAgentUiStatus.Waiting
        "Take_over" -> PhoneAgentUiStatus.NeedsUser
        else -> PhoneAgentUiStatus.Working
    }

    private fun inputFence(epoch: Long) = PhoneInputFence {
        if (pauseFlow?.value == true || epoch != takeoverEpoch.get()) {
            throw PhoneUiException("User takeover invalidated pending input")
        }
    }

    private suspend fun awaitIfPaused() {
        currentCoroutineContext().ensureActive()
        val flow = pauseFlow ?: return
        if (!flow.value) {
            return
        }
        AppLogger.d("PhoneAgent", "[$agentId] awaitIfPaused: entering pause loop, delay starting")
        val pausedAt = System.nanoTime()
        try {
            while (flow.value) {
                delay(200)
            }
        } finally {
            performance.pausedMs += (System.nanoTime() - pausedAt) / 1_000_000
            AppLogger.d("PhoneAgent", "[$agentId] awaitIfPaused: exiting pause loop")
        }
    }

    private fun hasShowerDisplay(logMessageSuffix: String): Boolean {
        if (isMainScreenAgent) return false
        return try {
            (ShowerController.getDisplayId(agentId) ?: 0) > 0
        } catch (e: Exception) {
            AppLogger.e("PhoneAgent", "[$agentId] $logMessageSuffix", e)
            false
        }
    }

    private fun shouldUseShowerUi(hasShowerDisplay: Boolean): Boolean {
        // Main-screen Shower only borrows Shower for capture/input; the visible agent UI
        // should stay aligned with the regular main-screen automation experience.
        return !isMainScreenAgent && hasShowerDisplay
    }

    private suspend fun ensureRequiredVirtualScreenOrError(): String? {
        if (!requiresVirtualScreen) return null

        val permissionState = resolvePrivilegedExecutionState(
            context = context,
            androidPermissionPreferences = androidPermissionPreferences
        )
        if (!permissionState.isAdbOrHigher) {
            return context.getString(R.string.phone_agent_need_debug_permission)
        }

        if (hasShowerDisplay("Error checking Shower state before ensure")) {
            return null
        }

        val okServer = try {
            ShowerServerManager.ensureServerStarted(context)
        } catch (e: Exception) {
            AppLogger.e("PhoneAgent", "[$agentId] ensureRequiredVirtualScreen: ensureServerStarted failed", e)
            false
        }

        if (!okServer) {
            return context.getString(R.string.phone_agent_virtual_screen_service_start_failed)
        }

        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val dpi = metrics.densityDpi
        val bitrateKbps = try {
            DisplayPreferencesManager.getInstance(context).getVirtualDisplayBitrateKbps()
        } catch (_: Exception) {
            3000
        }

        val okDisplay = try {
            ShowerController.ensureDisplay(agentId, context, width, height, dpi, bitrateKbps = bitrateKbps)
        } catch (e: Exception) {
            AppLogger.e("PhoneAgent", "[$agentId] ensureRequiredVirtualScreen: ensureDisplay failed", e)
            false
        }

        val displayId = try {
            ShowerController.getDisplayId(agentId)
        } catch (_: Exception) {
            null
        }

        if (!okDisplay || displayId == null || displayId <= 0) {
            return context.getString(R.string.phone_agent_virtual_screen_create_failed)
        }

        try {
            VirtualDisplayOverlay.getInstance(context, agentId).show(displayId)
        } catch (e: Exception) {
            AppLogger.e("PhoneAgent", "[$agentId] ensureRequiredVirtualScreen: error showing overlay", e)
        }

        return null
    }

    private suspend fun prewarmShowerIfNeeded(
        hasShowerDisplayAtStart: Boolean,
        targetApp: String?
    ): Pair<Boolean, String?> {
        if (isMainScreenAgent) return Pair(false, null)
        if (hasShowerDisplayAtStart) return Pair(true, null)
        val targetAppForPrewarm = targetApp?.takeIf { it.isNotBlank() } ?: return Pair(false, null)

        val permissionState = resolvePrivilegedExecutionState(
            context = context,
            androidPermissionPreferences = androidPermissionPreferences
        )
        if (!permissionState.isAdbOrHigher) return Pair(false, null)
        AppLogger.d(
            "PhoneAgent",
            "[$agentId] run: prewarming Shower virtual display via Launch(app='$targetAppForPrewarm')"
        )
        val prewarmResult = try {
            actionHandler.executeAgentAction(
                ParsedAgentAction(
                    metadata = "do",
                    actionName = "Launch",
                    fields = mapOf(
                        "action" to "Launch",
                        "app" to targetAppForPrewarm
                    )
                )
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return Pair(false, context.getString(R.string.phone_agent_virtual_screen_prewarm_failed, e.message ?: ""))
        }

        val hasShowerAfterPrewarm = hasShowerDisplay("Error checking Shower state after prewarm")
        if (!hasShowerAfterPrewarm) {
            return Pair(false, prewarmResult.message ?: context.getString(R.string.phone_agent_virtual_screen_not_started))
        }

        return Pair(true, null)
    }

    /** 主屏根据控制模型配置固定快速或串行模式；主屏失败绝不交给虚拟屏的旧解析器。 */
    private suspend fun runMain(
        task: String, targetApp: String?, initialEpoch: Long, onStep: (suspend (StepResult) -> Unit)?,
    ): String {
        val overlay = UIAutomationProgressOverlay.getInstance(context)
        val device = AndroidPhoneMainDevice(context, actionHandler, performance)
        device.prepare()
        val main = PhoneMainSession(device, performance, config.maxSteps, allowImages,
            status = { overlay.updateProgress(_stepCount, config.maxSteps, it) },
            request = { history ->
                withContext(TokenRequestSource(FunctionType.UI_CONTROLLER)) {
                    uiService.sendMessage(context = context, chatHistory = history.toPromptTurns(),
                        enableThinking = false, stream = allowImages, preserveThinkInHistory = false)
                }
            })
        val target = targetApp?.trim()?.takeIf { it.isNotEmpty() }
        var goal = task
        var previous = initialEpoch
        while (_stepCount < minOf(config.maxSteps, 12)) {
            awaitIfPaused()
            val epoch = takeoverEpoch.get()
            if (epoch != previous) main.invalidate()
            previous = epoch
            var change: String? = null
            while (true) change = corrections.poll() ?: break
            if (change != null) goal = change
            fun revoked() = takeoverEpoch.get() != epoch || pauseFlow?.value == true
            try {
                val result = withContext(inputFence(epoch)) {
                    if (_stepCount == 0 && epoch == initialEpoch) {
                        val query = target ?: PhoneLaunchRequest.initialQuery(task)
                        if (query != null) {
                            val app = actionHandler.resolveMainTarget(query)
                            if (app != null) {
                                checkPhoneInput()
                                main.start(app)
                                if (PhoneLaunchRequest.matchesInstalledApp(task, app.label, app.packageName) &&
                                    PermissionCapabilityResolver.uiSnapshot(context).canUseAccessibility &&
                                    actionHandler.confirmMainForeground(app.packageName, ::checkPhoneInput)) {
                                    return@withContext StepResult(true, true, null, null,
                                        context.getString(R.string.phone_agent_launch_confirmed, app.label))
                                }
                            } else if (target != null) {
                                throw PhoneUiException("无法唯一确认可启动的目标应用：$target。请检查名称、包名或应用可见性。")
                            }
                        }
                    }
                    _stepCount++
                    main.step(goal, change, ::revoked)
                }
                if (revoked()) continue
                onStep?.invoke(result)
                if (result.finished && !revoked()) {
                    completedSuccessfully = result.success
                    overlay.updateProgress(_stepCount, config.maxSteps,
                        if (result.success) PhoneAgentUiStatus.Completed else PhoneAgentUiStatus.Unconfirmed)
                    return result.message.orEmpty()
                }
            } catch (e: PhoneUiException) {
                if (!revoked()) throw e
            }
        }
        return "主屏操作已达到轮次上限，任务未完成。"
    }

    private companion object {
        // 同一块主屏只允许一个任务持有输入和悬浮层，不能排队执行过期任务。
        val mainSession = kotlinx.coroutines.sync.Mutex()
    }

    suspend fun run(
        task: String,
        systemPrompt: String,
        onStep: (suspend (StepResult) -> Unit)? = null,
        isPausedFlow: StateFlow<Boolean>? = null,
        targetApp: String? = null,
    ): String {
        if (!isMainScreenAgent) return runExclusive(task, systemPrompt, onStep, isPausedFlow, targetApp)
        if (!mainSession.tryLock()) {
            completedSuccessfully = false
            return "主屏已有自动化任务运行，本次未派发。"
        }
        return try {
            runExclusive(task, systemPrompt, onStep, isPausedFlow, targetApp)
        } finally {
            mainSession.unlock()
        }
    }

    private suspend fun runExclusive(
        task: String,
        systemPrompt: String,
        onStep: (suspend (StepResult) -> Unit)?,
        isPausedFlow: StateFlow<Boolean>?,
        targetApp: String?
    ): String {
        val runStarted = System.nanoTime()
        val progress = if (isMainScreenAgent) UIAutomationProgressOverlay.getInstance(context) else null
        val virtualProgress = if (progress == null) VirtualDisplayOverlay.getInstance(context, agentId) else null
        val runJob = requireNotNull(currentCoroutineContext()[Job])
        val stop = currentCoroutineContext()[MainUiStop]
        stop?.checkActive()
        var feedbackSessionStarted = false
        var closed = false
        // 仅在主线程调用。叉号立即收窗；正常、取消和异常收尾共享同一个释放入口。
        fun closeMainUi() {
            if (progress == null || closed) return
            closed = true
            if (progress.voiceGuide === guide) progress.voiceGuide = null
            try {
                progress.hide()
            } finally {
                try {
                    progress.setBorderEnabled(false)
                } finally {
                    if (feedbackSessionStarted) UIOperationOverlay.getInstance(context).endAgentSession()
                }
            }
        }
        try {
            runJob.ensureActive()
            corrections.clear()
            val initialEpoch = takeoverEpoch.get()
            if (progress != null) {
                withContext(Dispatchers.Main.immediate) {
                    runJob.ensureActive()
                    useFullscreenStatusIndicatorForAgent(context, agentId)
                    runJob.ensureActive()
                    if (isPausedFlow is MutableStateFlow<Boolean>) progress.voiceGuide = guide
                    progress.show(config.maxSteps, PhoneAgentUiStatus.Working,
                        onCancel = {
                            if (!closed) {
                                takeoverEpoch.incrementAndGet()
                                // 只取消持有此卡片的任务，旧窗口的回调不能取消下一轮。
                                stop?.stop()
                                runJob.cancel(CancellationException("User cancelled UI automation"))
                                closeMainUi()
                            }
                        },
                        onToggleTakeOver = { paused ->
                            if (!closed) toggleTakeover(isPausedFlow as? MutableStateFlow<Boolean>, paused)
                        },
                    )
                    UIOperationOverlay.getInstance(context).beginAgentSession()
                    feedbackSessionStarted = true
                }
            } else if (isPausedFlow is MutableStateFlow<Boolean>) {
                withContext(Dispatchers.Main.immediate) { virtualProgress?.voiceGuide = guide }
            }
            runJob.ensureActive()
            // 预启动也可能在解析包名或等待权限后才下发，不允许越过这期间的接管。
            return withContext(inputFence(initialEpoch)) {
                currentCoroutineContext().ensureActive()
                runSession(task, systemPrompt, initialEpoch, onStep, isPausedFlow, targetApp)
            }
        } finally {
            // 在不可取消域内往返主线程，否则返回已取消的 IO 调度器时，后续清理会被跳过。
            withContext(NonCancellable) {
                pauseFlow = null
                try {
                    withContext(Dispatchers.Main.immediate) {
                        if (progress != null) closeMainUi()
                        else if (virtualProgress != null && virtualProgress.voiceGuide === guide) virtualProgress.voiceGuide = null
                    }
                } finally {
                    performance.totalMs = (System.nanoTime() - runStarted) / 1_000_000
                    AppLogger.d("PhoneAgent", "[$agentId] performance: ${performance.summary()}")
                }
            }
        }
    }

    private suspend fun runSession(
        task: String,
        systemPrompt: String,
        initialEpoch: Long,
        onStep: (suspend (StepResult) -> Unit)? = null,
        isPausedFlow: StateFlow<Boolean>? = null,
        targetApp: String? = null
    ): String {
        completedSuccessfully = false
        reset()
        pauseFlow = isPausedFlow
        val floatingService = FloatingChatService.getInstance()
        val job = currentCoroutineContext()[Job]

        if (job != null) {
            PhoneAgentJobRegistry.register(agentId, job)
        } else {
            AppLogger.w("PhoneAgent", "[$agentId] run: no Job in coroutineContext, registry disabled")
        }

        awaitIfPaused()
        if (isMainScreenAgent) {
            try {
                floatingService?.setFloatingWindowVisible(false)
                return runMain(task, targetApp, initialEpoch, onStep)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = when (e) {
                    is PhoneUiException, is PhoneUiUnavailableException -> e.message.orEmpty()
                    else -> "主屏操作中断：${e.javaClass.simpleName}"
                }
                AppLogger.w("PhoneAgent", "main_failed: ${e.javaClass.simpleName}")
                return reason
            } finally {
                withContext(NonCancellable) {
                    floatingService?.setFloatingWindowVisible(true)
                    floatingService?.setStatusIndicatorVisible(false)
                }
            }
        }
        ensureRequiredVirtualScreenOrError()?.let { return it }
        var hasShowerDisplayAtStart = hasShowerDisplay("Error checking Shower virtual display state")
        val (prewarmedShowerDisplay, prewarmError) = prewarmShowerIfNeeded(hasShowerDisplayAtStart, targetApp)
        if (prewarmError != null) {
            return prewarmError
        }
        hasShowerDisplayAtStart = prewarmedShowerDisplay

        var useShowerUi = shouldUseShowerUi(hasShowerDisplayAtStart)
        val progressOverlay = UIAutomationProgressOverlay.getInstance(context)
        var showerOverlay: VirtualDisplayOverlay? = if (useShowerUi) try {
            VirtualDisplayOverlay.getInstance(context, agentId)
        } catch (e: Exception) {
            AppLogger.e("PhoneAgent", "[$agentId] Error getting VirtualDisplayOverlay instance", e)
            null
        } else null

        val pausedMutable = isPausedFlow as? MutableStateFlow<Boolean>

        try {
            // Setup UI for agent run: hide window, then choose indicator based on whether Shower virtual display is active
            floatingService?.setFloatingWindowVisible(false)
            if (useShowerUi) {
                useShowerIndicatorForAgent(context, agentId)
            } else {
                useFullscreenStatusIndicatorForAgent(context, agentId)
            }
            if (useShowerUi) {
                showerOverlay?.showAutomationControls(
                    totalSteps = config.maxSteps,
                    initialStatus = PhoneAgentUiStatus.Planning,
                    onTogglePauseResume = { isPaused -> toggleTakeover(pausedMutable, isPaused) },
                    onExit = {
                        PhoneAgentJobRegistry.cancelAgent(agentId, "User cancelled UI automation")
                        job?.cancel(CancellationException("User cancelled UI automation"))
                    }
                )
            } else if (!isMainScreenAgent) {
                progressOverlay.show(
                    config.maxSteps,
                    PhoneAgentUiStatus.Planning,
                    onCancel = {
                        PhoneAgentJobRegistry.cancelAgent(agentId, "User cancelled UI automation")
                        job?.cancel(CancellationException("User cancelled UI automation"))
                    },
                    onToggleTakeOver = { isPaused -> toggleTakeover(pausedMutable, isPaused) }
                )
            }

            val useEnglish = !LocaleUtils.usesChineseContent(context)
            _contextHistory.add("system" to systemPrompt + PhoneVirtualProtocol.launchPrompt(useEnglish) +
                PhoneVirtualProtocol.livePrompt(useEnglish))
            pauseFlow = isPausedFlow

            // First step with user prompt
            AppLogger.d("PhoneAgent", "[$agentId] run: starting first step for task='$task', hasShowerDisplayAtStart=$hasShowerDisplayAtStart")
            awaitIfPaused()
            var result = _executeStep(task, isFirst = true)
            val firstStatus = progressStatusFor(result)
            if (!useShowerUi) {
                val hasShowerNow = hasShowerDisplay("Error re-checking Shower virtual display state after first step")

                if (shouldUseShowerUi(hasShowerNow)) {
                    useShowerUi = true
                    try {
                        progressOverlay.hide()
                    } catch (_: Exception) {
                    }

                    try {
                        showerOverlay = VirtualDisplayOverlay.getInstance(context, agentId)
                    } catch (e: Exception) {
                        AppLogger.e("PhoneAgent", "[$agentId] Error getting VirtualDisplayOverlay instance when switching (first step)", e)
                        showerOverlay = null
                    }

                    if (showerOverlay != null) {
                        useShowerIndicatorForAgent(context, agentId)
                        showerOverlay?.showAutomationControls(
                            totalSteps = config.maxSteps,
                            initialStatus = firstStatus,
                            onTogglePauseResume = { isPaused -> toggleTakeover(pausedMutable, isPaused) },
                            onExit = {
                                PhoneAgentJobRegistry.cancelAgent(agentId, "User cancelled UI automation")
                                job?.cancel(CancellationException("User cancelled UI automation"))
                            }
                        )
                        showerOverlay?.updateAutomationProgress(stepCount, config.maxSteps, firstStatus)
                    } else {
                        progressOverlay.show(
                            config.maxSteps,
                            PhoneAgentUiStatus.Planning,
                            onCancel = {
                                PhoneAgentJobRegistry.cancelAgent(agentId, "User cancelled UI automation")
                                job?.cancel(CancellationException("User cancelled UI automation"))
                            },
                            onToggleTakeOver = { isPaused -> toggleTakeover(pausedMutable, isPaused) }
                        )
                        progressOverlay.updateProgress(stepCount, config.maxSteps, firstStatus)
                        useShowerUi = false
                    }
                } else {
                    progressOverlay.updateProgress(stepCount, config.maxSteps, firstStatus)
                }
            } else {
                showerOverlay?.updateAutomationProgress(stepCount, config.maxSteps, firstStatus)
            }

            onStep?.invoke(result)

            if (result.finished) {
                completedSuccessfully = result.success && result.action?.metadata == "finish"
                return result.message ?: "Task completed"
            }

            // Continue until finished or max steps reached
            while (_stepCount < config.maxSteps) {
                awaitIfPaused()
                result = _executeStep(null, isFirst = false)
                val status = progressStatusFor(result)

                if (!useShowerUi) {
                    val hasShowerNow = hasShowerDisplay("Error re-checking Shower state in loop")

                    if (shouldUseShowerUi(hasShowerNow)) {
                        useShowerUi = true
                        progressOverlay.hide()
                        showerOverlay = VirtualDisplayOverlay.getInstance(context, agentId)
                        if (showerOverlay != null) {
                            useShowerIndicatorForAgent(context, agentId)
                            showerOverlay?.showAutomationControls(
                                totalSteps = config.maxSteps,
                                initialStatus = status,
                                onTogglePauseResume = { isPaused -> toggleTakeover(pausedMutable, isPaused) },
                                onExit = {
                                    PhoneAgentJobRegistry.cancelAgent(agentId, "User cancelled UI automation")
                                    job?.cancel(CancellationException("User cancelled UI automation"))
                                }
                            )
                            showerOverlay?.updateAutomationProgress(stepCount, config.maxSteps, status)
                        } else {
                            progressOverlay.show(
                                config.maxSteps,
                                PhoneAgentUiStatus.Planning,
                                onCancel = {
                                    PhoneAgentJobRegistry.cancelAgent(agentId, "User cancelled UI automation")
                                    job?.cancel(CancellationException("User cancelled UI automation"))
                                },
                                onToggleTakeOver = { isPaused -> toggleTakeover(pausedMutable, isPaused) }
                            )
                            progressOverlay.updateProgress(stepCount, config.maxSteps, status)
                            useShowerUi = false
                        }
                    } else {
                        progressOverlay.updateProgress(stepCount, config.maxSteps, status)
                    }
                } else {
                    showerOverlay?.updateAutomationProgress(stepCount, config.maxSteps, status)
                }

                onStep?.invoke(result)

                if (result.finished) {
                    completedSuccessfully = result.success && result.action?.metadata == "finish"
                    return result.message ?: "Task completed"
                }
            }

            return "Max steps reached"
        } finally {
            AppLogger.d("PhoneAgent", "[$agentId] run: finishing, restoring UI")
            pauseFlow = null
            floatingService?.setFloatingWindowVisible(true)
            if (isMainScreenAgent) {
                floatingService?.setStatusIndicatorVisible(false)
            } else {
                clearAgentIndicators(context, agentId)
            }
            if (useShowerUi) {
                showerOverlay?.hideAutomationControls()
            } else if (!isMainScreenAgent) {
                progressOverlay.hide()
            }
            if (cleanupOnFinish) {
                AppLogger.d("PhoneAgent", "[$agentId] run: cleaning up agent session")
                try {
                    VirtualDisplayOverlay.hide(agentId)
                } catch (_: Exception) {
                }
                try {
                    ShowerController.shutdown(agentId)
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Reset the agent state for a new task. */
    fun reset() {
        _contextHistory.clear()
        _stepCount = 0
        performance.reset()
        actionHandler.resetTaskState()
        lastActionFeedback = ""
    }

    /** Execute a single step of the agent loop. */
    private suspend fun _executeStep(userPrompt: String?, isFirst: Boolean): StepResult {
        val epoch = takeoverEpoch.get()
        return try {
            withContext(inputFence(epoch)) { executeVirtualStep(userPrompt, isFirst, epoch) }
        } catch (error: PhoneUiException) {
            if (epoch == takeoverEpoch.get() && pauseFlow?.value != true) throw error
            lastActionFeedback = "User took over. Input may have run; inspect the new state, do not replay."
            StepResult(false, false, null, null, lastActionFeedback)
        }
    }

    private suspend fun executeVirtualStep(userPrompt: String?, isFirst: Boolean, turnEpoch: Long): StepResult {
        _stepCount++
        check(!isMainScreenAgent)
        val observationStarted = System.nanoTime()
        val changes = buildList<String> {
            while (true) add(corrections.poll() ?: break)
        }
        var screenshotAvailable = false
        val screenInfo = buildString {
            appendLine("[OBSERVATION_MODE] SCREENSHOT")
            appendLine("[ACTION_BUDGET] ${config.maxSteps - performance.actions}")
            run {
                val screenshotStarted = System.nanoTime()
                performance.screenshotAttempts++
                val screenshotLink = try {
                    actionHandler.captureScreenshotForAgent()
                } finally {
                    performance.screenshotNs += System.nanoTime() - screenshotStarted
                }
                if (screenshotLink != null) {
                    performance.screenshots++
                    screenshotAvailable = true
                    appendLine("[SCREENSHOT] $screenshotLink")
                } else {
                    appendLine("[SCREENSHOT_ERROR] No image is available for this observation.")
                }
            }
            actionHandler.launchState.prompt().takeIf { it.isNotEmpty() }?.let { appendLine(it) }
            if (allowImages) appendLine(actionHandler.coordinatePrompt())
            if (lastActionFeedback.isNotBlank()) appendLine("[ACTION_RESULT] $lastActionFeedback")
        }.trim()
        performance.observations++
        performance.observationMs += (System.nanoTime() - observationStarted) / 1_000_000
        val userMessage = buildString {
            if (isFirst) appendLine(userPrompt)
            for (change in changes) appendLine("[USER_CORRECTION] ${org.json.JSONObject.quote(change)}")
            append(screenInfo)
        }

        _contextHistory.add("user" to userMessage)

        val live = PhoneLiveTurn(config.maxSteps - performance.actions, virtual = true)
        val sent = mutableListOf<String>()
        val modelStarted = System.nanoTime()
        var modelFinished = 0L
        performance.modelCalls++
        val fullResponse = try {
            live.collectModel(
                request = {
                    withContext(TokenRequestSource(FunctionType.UI_CONTROLLER)) {
                        uiService.sendMessage(
                            context = context,
                            chatHistory = _contextHistory.toPromptTurns(),
                            enableThinking = false,
                            stream = true,
                            preserveThinkInHistory = true,
                        )
                    }
                },
                revoked = { pauseFlow?.value == true || turnEpoch != takeoverEpoch.get() },
                onModelEnd = { modelFinished = System.nanoTime() },
            ) { command, guard ->
                val started = System.nanoTime()
                try {
                    if (command is PhoneLiveCommand.Swipe) {
                        if (!screenshotAvailable) throw PhoneUiException("Swipe requires this round's screenshot")
                        guard()
                        val swipe = ParsedAgentAction("do", "Swipe", mapOf("start" to command.start, "end" to command.end))
                        actionHandler.checkLiveFrame()
                        guard()
                        performance.markInput()
                        sent += "swipe ${command.start} ${command.end}"
                        val outcome = actionHandler.executeAgentAction(swipe)
                        if (!outcome.success) throw PhoneUiException("Swipe unconfirmed; inspect before repeating")
                    } else throw PhoneUiException("Virtual input requires a swipe")
                } finally {
                    performance.liveDispatchMs += (System.nanoTime() - started) / 1_000_000
                }
            }.trim()
        } finally {
            val elapsed = ((modelFinished.takeIf { it != 0L } ?: System.nanoTime()) - modelStarted) / 1_000_000
            performance.modelMs += elapsed
            performance.imageModelCalls++
            performance.imageModelMs += elapsed
        }
        if (live.claimed || turnEpoch != takeoverEpoch.get() || pauseFlow?.value == true) {
            val stop = live.stopped ?: if (turnEpoch != takeoverEpoch.get() || pauseFlow?.value == true)
                "User takeover invalidated this observation" else null
            performance.actions += sent.size
            if (sent.isNotEmpty()) performance.liveBatches++
            performance.longestBatch = maxOf(performance.longestBatch, sent.size)
            if (stop != null) performance.liveInterruptions++
            actionHandler.removeImagesFromLastUserMessage(_contextHistory)
            val trace = org.json.JSONArray(sent).toString()
            _contextHistory.add("assistant" to "[LIVE_ATTEMPTS] $trace")
            lastActionFeedback = "Live attempts=$trace; ${stop ?: "inputs dispatched"}. Inspect the new state; do not replay."
            val action = ParsedAgentAction("do", "Swipe", emptyMap())
            return StepResult(stop == null, false, action, null, lastActionFeedback)
        }
        AppLogger.d("PhoneAgent", "[$agentId] _executeStep: AI response collected, length=${fullResponse.length}")

        val (thinking, answer) = parseVirtualAnswer(fullResponse)
        val historyEntry = "<think>$thinking</think><answer>$answer</answer>"
        _contextHistory.add("assistant" to historyEntry)

        val parsedAction = parseVirtualAction(answer)
        actionHandler.removeImagesFromLastUserMessage(_contextHistory)

        checkPhoneInput()
        if (parsedAction.metadata == "finish") {
            if (!screenshotAvailable) {
                return StepResult(false, true, parsedAction, thinking, "Unable to verify completion without a current observation.")
            }
            val message = parsedAction.fields["message"] ?: "Task finished."
            return StepResult(success = true, finished = true, action = parsedAction, thinking = thinking, message = message)
        }

        if (parsedAction.metadata == "do") {
            if (parsedAction.actionName !in PhoneVirtualProtocol.executableActions) {
                lastActionFeedback = "Unsupported action ${parsedAction.actionName}; use only ${PhoneVirtualProtocol.executableActions.joinToString()}. No input was dispatched."
                return StepResult(false, false, parsedAction, thinking, lastActionFeedback)
            }
            awaitIfPaused()
            if (turnEpoch != takeoverEpoch.get()) {
                lastActionFeedback = "Plan interrupted by user; observe again."
                return StepResult(false, false, parsedAction, thinking, lastActionFeedback)
            }
            val executionStarted = System.nanoTime()
            val pausedBefore = performance.pausedMs
            if (!isMainScreenAgent && !screenshotAvailable && parsedAction.actionName !in setOf("Launch", "Wait", "Take_over")) {
                return StepResult(false, true, parsedAction, thinking, "Virtual display image unavailable; no input was sent.")
            }
            if (performance.actions >= config.maxSteps && parsedAction.actionName != "Take_over") {
                return StepResult(false, true, parsedAction, thinking, "Max steps reached")
            }
            performance.actions++
            if (parsedAction.actionName !in setOf("Wait", "Take_over")) performance.markInput()
            val execResult = try {
                actionHandler.executeAgentAction(parsedAction)
            } finally {
                performance.executionMs += ((System.nanoTime() - executionStarted) / 1_000_000 - (performance.pausedMs - pausedBefore)).coerceAtLeast(0L)
            }
            if (execResult.success && parsedAction.actionName == "Home") actionHandler.launchState.leftApp()
            lastActionFeedback = "success=${execResult.success}; ${execResult.message.orEmpty()}; verify the observed result"
            if (execResult.shouldFinish) {
                 return StepResult(success = execResult.success, finished = true, action = parsedAction, thinking = thinking, message = execResult.message)
            }
            return StepResult(success = execResult.success, finished = false, action = parsedAction, thinking = thinking, message = execResult.message)
        }

        val errorMessage = "Unknown action format: ${parsedAction.metadata}"
        return StepResult(success = false, finished = true, action = parsedAction, thinking = thinking, message = errorMessage)
    }

    private fun extractTagContent(text: String, tag: String): String? {
        val pattern = Regex("""<$tag>(.*?)</$tag>""", RegexOption.DOT_MATCHES_ALL)
        return pattern.find(text)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun parseVirtualAnswer(content: String): Pair<String?, String> {
        val full = content.trim()
        val taggedAnswer = extractTagContent(full, "answer")
        if (taggedAnswer != null) return extractTagContent(full, "think") to taggedAnswer
        val finishMarker = "finish(message="
        val finishIndex = full.indexOf(finishMarker)
        if (finishIndex >= 0) {
            val thinking = full.substring(0, finishIndex).trim().ifEmpty { null }
            val action = full.substring(finishIndex).trim()
            return thinking to action
        }
        val doMarker = "do(action="
        val doIndex = full.indexOf(doMarker)
        if (doIndex >= 0) {
            val thinking = full.substring(0, doIndex).trim().ifEmpty { null }
            val action = full.substring(doIndex).trim()
            return thinking to action
        }
        val thinkTag = extractTagContent(full, "think")
        val answerTag = extractTagContent(full, "answer")
        if (thinkTag != null || answerTag != null) {
            return thinkTag to (answerTag ?: full)
        }
        return null to full
    }

    private fun parseVirtualAction(raw: String): ParsedAgentAction {
        val original = raw.trim()
        val finishIndex = original.lastIndexOf("finish(")
        val doIndex = original.lastIndexOf("do(")
        val startIndex = when {
            finishIndex >= 0 && doIndex >= 0 -> maxOf(finishIndex, doIndex)
            finishIndex >= 0 -> finishIndex
            doIndex >= 0 -> doIndex
            else -> -1
        }

        val trimmed = if (startIndex >= 0) original.substring(startIndex).trim() else original

        if (trimmed.startsWith("finish")) {
            val messageRegex = Regex("""finish\s*\(\s*message\s*=\s*\"(.*)\"\s*\)""", RegexOption.DOT_MATCHES_ALL)
            val message = messageRegex.find(trimmed)?.groupValues?.getOrNull(1) ?: ""
            return ParsedAgentAction(metadata = "finish", actionName = null, fields = mapOf("message" to message))
        }

        if (!trimmed.startsWith("do")) {
            return ParsedAgentAction(metadata = "unknown", actionName = null, fields = emptyMap())
        }

        val inner = trimmed.removePrefix("do").trim().removeSurrounding("(", ")")
        val fields = mutableMapOf<String, String>()
        val regex = Regex("""(\w+)\s*=\s*(?:\[(.*?)\]|\"(.*?)\"|'([^']*)'|([^,)]+))""")
        regex.findAll(inner).forEach { matchResult ->
            val key = matchResult.groupValues[1]
            val value = matchResult.groupValues.drop(2).firstOrNull { it.isNotEmpty() } ?: ""
            fields[key] = value
        }

        return ParsedAgentAction(metadata = "do", actionName = fields["action"], fields = fields)
    }
}

private suspend fun useFullscreenStatusIndicatorForAgent(context: Context, agentId: String) {
    // Automation owns a dedicated border. Chat/screenshot visibility must not imply tool completion.
    FloatingChatService.getInstance()?.setStatusIndicatorVisible(false)
    UIAutomationProgressOverlay.getInstance(context).setBorderEnabled(true)
}

private suspend fun useShowerIndicatorForAgent(context: Context, agentId: String) {
    UIAutomationProgressOverlay.getInstance(context).setBorderEnabled(false)
    try {
        val overlay = VirtualDisplayOverlay.getInstance(context, agentId)
        overlay.setShowerBorderVisible(true)
    } catch (e: Exception) {
        AppLogger.e("PhoneAgent", "[$agentId] Error enabling Shower border indicator", e)
    }
    val floatingService = FloatingChatService.getInstance()
    floatingService?.setStatusIndicatorVisible(false)
}

private suspend fun clearAgentIndicators(context: Context, agentId: String) {
    UIAutomationProgressOverlay.getInstance(context).setBorderEnabled(false)
    try {
        val overlay = VirtualDisplayOverlay.getInstance(context, agentId)
        overlay.setShowerBorderVisible(false)
    } catch (e: Exception) {
        AppLogger.e("PhoneAgent", "[$agentId] Error disabling Shower border indicator", e)
    }
    val floatingService = FloatingChatService.getInstance()
    floatingService?.setStatusIndicatorVisible(false)
}

/** Handles the execution of parsed actions. */
class ActionHandler(
    private val context: Context,
    private var screenWidth: Int,
    private var screenHeight: Int,
    private val toolImplementations: ToolImplementations
) {
    private var agentId: String = "default"
    private var appPackagesSyncedFromTool = false
    private val aiToolManager: AIToolHandler by lazy { AIToolHandler.getInstance(context) }

    fun setAgentId(id: String) {
        agentId = id
    }

    data class ActionExecResult(
        val success: Boolean,
        val shouldFinish: Boolean,
        val message: String?
    )

    private data class ShowerUsageContext(
        val isAdbOrHigher: Boolean,
        val showerDisplayId: Int?
    ) {
        val canUseShowerForInput: Boolean get() = isAdbOrHigher && showerDisplayId != null
    }

    private fun isMainScreenAgent(): Boolean = agentId.isBlank() || agentId == "default"

    private fun resolveShowerUsageContext(): ShowerUsageContext {
        if (isMainScreenAgent()) return ShowerUsageContext(false, null)
        val permissionState = resolvePrivilegedExecutionState(
            context = context,
            androidPermissionPreferences = androidPermissionPreferences,
            onExperimentalFlagReadError = { e ->
                AppLogger.e("ActionHandler", "[$agentId] Error reading experimental virtual display flag", e)
            }
        )
        val showerId = try {
            ShowerController.getDisplayId(agentId)
        } catch (e: Exception) {
            AppLogger.e("ActionHandler", "[$agentId] Error getting Shower display id", e)
            null
        }
        return ShowerUsageContext(isAdbOrHigher = permissionState.isAdbOrHigher, showerDisplayId = showerId)
    }

    private var screenshotHiddenDepth = 0

    internal suspend fun tapNode(x: Int, y: Int, backend: PhoneMainSource): Boolean {
        check(isMainScreenAgent())
        // 节点驱动已在本次输入前核实会话授权，不能在点击途中改选输入通道。
        return dispatchMainTap(x, y, context.getString(R.string.phone_agent_source_nodes),
            backend == PhoneMainSource.ACCESSIBILITY).success
    }

    private suspend fun dispatchTapAtPixels(x: Int, y: Int, source: String): ActionExecResult {
        if (isMainScreenAgent()) {
            return dispatchMainTap(x, y, source, PermissionCapabilityResolver.uiSnapshot(context).canUseAccessibility)
        }
        val channel = resolveShowerUsageContext()
        if (!channel.canUseShowerForInput) {
            return fail(shouldFinish = true, message = context.getString(R.string.phone_agent_virtual_screen_not_started))
        }
        AppLogger.d("ActionHandler", "[$agentId] tap_request: source=shower pixel=($x,$y) origin=$source")
        return withAgentInputFeedback {
            val confirmed = withContext(Dispatchers.IO) {
                checkDisplayInput()
                ShowerController.tap(agentId, x, y)
            }
            if (confirmed) ok(message = "Tap injection completed at ($x,$y); verify the app response")
            else fail(shouldFinish = true, message = "Shower TAP injection unconfirmed at ($x,$y); task incomplete, do not automatically resend")
        }
    }

    private suspend fun dispatchMainTap(x: Int, y: Int, source: String, accessibility: Boolean): ActionExecResult {
        val inputSource = if (accessibility) "accessibility" else "ui_tool"
        AppLogger.d("ActionHandler", "[$agentId] tap_request: source=$inputSource pixel=($x,$y) origin=$source")
        val progress = UIAutomationProgressOverlay.getInstance(context)
        val feedback = UIOperationOverlay.getInstance(context)
        var covered = false
        var delivered = false
        val start = System.nanoTime()
        var ready = 0L
        try {
            // 反馈层始终不可触摸，三层窗口已有联合透明度预算；连续按键不必来回隐藏反馈层。
            withContext(Dispatchers.Main.immediate) {
                covered = progress.interceptsTap(x, y)
                if (covered) progress.setInputPassthrough(true)
            }
            checkPhoneInput()
            ready = System.nanoTime()
            val result = if (accessibility) {
                val accepted = com.ai.assistance.operit.data.repository.UIHierarchyManager.performClick(context, x, y)
                if (accepted) ok(message = "Accessibility tap request accepted at ($x,$y); verify the app response")
                else fail(message = "Accessibility tap request unconfirmed at ($x,$y); do not automatically resend")
            } else {
                val params = mainDisplayParams(listOf(ToolParameter("x", x.toString()), ToolParameter("y", y.toString())))
                val tap = toolImplementations.tap(AITool("tap", params))
                if (tap.success) ok(message = "Tap request accepted at ($x,$y); verify the app response")
                else fail(message = "Tap at ($x,$y): ${tap.error}")
            }
            delivered = result.success
            return result
        } finally {
            val end = System.nanoTime()
            withContext(NonCancellable) {
                withContext(Dispatchers.Main.immediate) {
                    if (covered) progress.setInputPassthrough(false)
                    if (ready != 0L) feedback.showAgentTap(x, y, delivered, source)
                }
            }
            val prepared = if (ready == 0L) end else ready
            AppLogger.d("ActionHandler", "main_tap_timing: backend=$inputSource covered=$covered delivered=$delivered " +
                "prepare_ms=${(prepared - start) / 1_000_000} inject_ms=${(end - prepared) / 1_000_000} " +
                "feedback_ms=${(System.nanoTime() - end) / 1_000_000}")
        }
    }

    internal suspend fun <T> withLocalInputFeedback(block: suspend () -> T): T =
        withAgentInputFeedback(block)

    private suspend fun <T> withAgentInputFeedback(block: suspend () -> T): T {
        if (!isMainScreenAgent()) return withContext(Dispatchers.IO) {
            checkDisplayInput()
            block()
        }
        val progress = UIAutomationProgressOverlay.getInstance(context)
        try {
            progress.setInputPassthrough(true)
            checkPhoneInput()
            return block()
        } finally {
            withContext(NonCancellable) { progress.setInputPassthrough(false) }
        }
    }

    private var observedFrame: PhoneFrame? = null
    private var observedDisplay: Int? = null
    private suspend fun frame(): PhoneFrame? = VirtualDisplayOverlay.getInstance(context, agentId).sampleAutomationFrame()

    private suspend fun checkDisplayInput() {
        checkPhoneInput()
        val current = ShowerController.getDisplayId(agentId)
        val matches = samePhoneVirtualDisplay(observedDisplay, current)
        if (!matches) {
            throw PhoneUiException("Display changed since observation; no further input allowed")
        }
    }

    private suspend fun launchOnDisplay(display: Int, packageName: String) = withContext(Dispatchers.IO) {
        checkPhoneInput()
        if (!samePhoneVirtualDisplay(display, ShowerController.getDisplayId(agentId))) {
            throw PhoneUiException("Virtual display changed before launch")
        }
        ShowerController.launchApp(agentId, packageName)
    }

    private suspend fun sendKey(key: Int, meta: Int = 0): Boolean = withContext(Dispatchers.IO) {
        checkDisplayInput()
        ShowerController.keyWithMeta(agentId, key, meta)
    }

    internal suspend fun checkLiveFrame() {
        if (isMainScreenAgent()) return
        checkDisplayInput()
        val old = observedFrame ?: throw PhoneUiException("No virtual surface sample")
        val current = frame() ?: throw PhoneUiException("Virtual surface unavailable")
        checkDisplayInput()
        if (old.changed(current)) throw PhoneUiException("Screen changed while planning; observe again")
    }

    private suspend fun settleInput() {
        if (isMainScreenAgent()) delay(180)
        else settlePhoneFrame(observedFrame, launching = false, sample = ::frame)
    }

    suspend fun captureScreenshotForAgent(): String? {
        observedDisplay = null
        observedFrame = null
        if (isMainScreenAgent()) launchState.awaitScreenshotGrace()
        val display = if (isMainScreenAgent()) null else ShowerController.getDisplayId(agentId)
        if (!isMainScreenAgent() && (display == null || display <= 0)) return null
        val sample = if (display != null) frame() else null
        val showerCtx = resolveShowerUsageContext()
        if (!isMainScreenAgent() && (!showerCtx.canUseShowerForInput || display != showerCtx.showerDisplayId)) return null
        return withAgentUiHiddenForScreenshot(showerCtx) {
            var screenshotLink: String? = null
            var dimensions: Pair<Int, Int>? = null
            if (!isMainScreenAgent() && showerCtx.canUseShowerForInput) {
                val (link, dims) = captureScreenshotViaShower()
                if (link != null && dims != null && samePhoneVirtualDisplay(display, ShowerController.getDisplayId(agentId))) {
                    observedDisplay = display
                    observedFrame = sample
                    screenshotLink = link
                    dimensions = dims
                }
            }
            if (screenshotLink == null && isMainScreenAgent()) {
                val (bitmap, fallbackDims) = toolImplementations.captureScreenshotBitmap(buildScreenshotTool())
                if (bitmap != null) {
                    val (compressedLink, rawDims) = saveCompressedScreenshotFromBitmap(bitmap)
                    screenshotLink = compressedLink
                    dimensions = fallbackDims ?: rawDims
                    bitmap.recycle()
                }
            }
            if (dimensions != null) {
                screenWidth = dimensions.first
                screenHeight = dimensions.second
            }
            screenshotLink
        }
    }

    private fun buildScreenshotTool(): AITool {
        return AITool(
            name = "capture_screenshot",
            parameters = emptyList()
        )
    }

    private suspend fun captureScreenshotViaShower(): Pair<String?, Pair<Int, Int>?> {
        return try {
            check(!isMainScreenAgent()) { "Main-screen capture uses the main-screen screenshot tools" }
            val pngBytes = VirtualDisplayOverlay.getInstance(context, agentId).captureCurrentFramePng()
            if (pngBytes == null || pngBytes.isEmpty()) {
                AppLogger.w("ActionHandler", "[$agentId] Shower WS screenshot returned no data")
                Pair(null, null)
            } else {
                val bitmap = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size)
                if (bitmap == null) {
                    AppLogger.e("ActionHandler", "[$agentId] Shower screenshot: failed to decode bytes")
                    Pair(null, null)
                } else {
                    val result = saveCompressedScreenshotFromBitmap(bitmap)
                    bitmap.recycle()
                    result
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e("ActionHandler", "[$agentId] Shower screenshot failed", e)
            Pair(null, null)
        }
    }

    private fun saveCompressedScreenshotFromBitmap(bitmap: Bitmap): Pair<String?, Pair<Int, Int>?> {
        return try {
            val originalWidth = bitmap.width
            val originalHeight = bitmap.height
            val imageId = ImagePoolManager.addImageFromBitmap(
                bitmap = bitmap,
                mimeType = if (bitmap.hasAlpha()) "image/png" else "image/jpeg",
                options = buildScreenshotRegistrationOptions()
            )
            if (imageId == "error") {
                Pair(null, null)
            } else {
                Pair("<link type=\"image\" id=\"$imageId\"></link>", Pair(originalWidth, originalHeight))
            }
        } catch (e: Exception) {
            AppLogger.e("ActionHandler", "[$agentId] Error saving compressed screenshot", e)
            Pair(null, null)
        }
    }

    private fun buildScreenshotRegistrationOptions(): ImageRegistrationOptions {
        val prefs = DisplayPreferencesManager.getInstance(context)
        val format = prefs.getScreenshotFormat().uppercase(Locale.getDefault())
        val outputFormat =
            when (format) {
                "JPG", "JPEG" -> ImageOutputFormat.JPEG
                else -> ImageOutputFormat.PNG
            }
        return ImageRegistrationOptions(
            scalePercent = prefs.getScreenshotScalePercent().coerceIn(1, 100),
            outputFormat = outputFormat,
            jpegQuality = prefs.getScreenshotQuality().coerceIn(1, 100),
            normalizeExif = true,
            maxLongEdge = 0
        )
    }

    fun removeImagesFromLastUserMessage(history: MutableList<Pair<String, String>>) {
        val lastUserMessageIndex = history.indexOfLast { it.first == "user" }
        if (lastUserMessageIndex != -1) {
            val (role, content) = history[lastUserMessageIndex]
            if (content.contains("<link type=\"image\"")) {
                val stripped = content.replace(Regex("""<link type=\"image\".*?</link>"""), "").trim()
                history[lastUserMessageIndex] = role to stripped
            }
        }
    }

    internal val launchState = PhoneAppLaunchState()

    internal fun resetTaskState() {
        observedDisplay = null
        observedFrame = null
        launchState.reset()
    }

    private suspend fun isAppForeground(packageName: String): Boolean? = withContext(Dispatchers.IO) {
        val activity = com.ai.assistance.operit.data.repository.UIHierarchyManager.getCurrentActivityName(context)
        if (activity.isNullOrBlank()) return@withContext null
        if ('/' in activity && activity.substringBefore('/') != packageName) return@withContext false
        val flattened = PhoneLaunchRequest.foregroundComponent(activity, packageName) ?: return@withContext null
        val component = android.content.ComponentName.unflattenFromString(flattened) ?: return@withContext null
        try {
            context.packageManager.getActivityInfo(component, 0).packageName == packageName
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            null
        }
    }

    internal suspend fun confirmMainForeground(
        packageName: String,
        checkpoint: suspend () -> Unit,
    ): Boolean {
        while (true) {
            checkpoint()
            val foreground = isAppForeground(packageName)
            if (foreground == true) {
                launchState.foregroundConfirmed()
                return true
            }
            if (foreground == null) return false
            val remaining = requireNotNull(launchState.deadlineMs) - System.nanoTime() / 1_000_000
            if (remaining <= 0) return false
            delay(minOf(200L, remaining))
        }
    }

    /** 包名直接检查启动入口；名称只从可启动应用中唯一匹配，包含系统应用。 */
    internal suspend fun resolveMainTarget(query: String): PhoneLaunchTarget? = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val requested = query.trim()
        if (requested.isEmpty()) return@withContext null
        val direct = if ('.' in requested) pm.getLaunchIntentForPackage(requested) else null
        if (direct != null) {
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(requested, 0)).toString()
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                requested
            }
            return@withContext PhoneLaunchTarget(requested, label)
        }
        // 包名没有启动入口时不能误选同名标签。
        if (Regex("""[A-Za-z][\w]*(?:\.[A-Za-z][\w]*)+""").matches(requested)) return@withContext null
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = pm.queryIntentActivities(launcher, 0).mapNotNull { entry ->
            val app = entry.activityInfo ?: return@mapNotNull null
            val label = entry.loadLabel(pm).toString()
            val name = if (label.equals(requested, true) || label.equals(requested.removePrefix("系统"), true)) label
                else pm.getApplicationLabel(app.applicationInfo).toString()
            if (name.equals(requested, true) || name.equals(requested.removePrefix("系统"), true)) {
                PhoneLaunchTarget(app.packageName, name)
            } else null
        }.distinctBy { it.packageName }
        val exact = candidates.filter { it.label.equals(requested, true) }
        (if (exact.isEmpty()) candidates else exact).singleOrNull()
    }

    internal suspend fun mainAction(name: String, fields: Map<String, String> = emptyMap()): ActionExecResult {
        check(isMainScreenAgent())
        checkPhoneInput()
        return dispatchDeviceAction(name, fields)
    }

    internal suspend fun typeMainText(text: String): Boolean = mainAction("Type", mapOf("text" to text)).success

    internal suspend fun dragMain(x: Int, y: Int, xx: Int, yy: Int, source: PhoneMainSource) = withAgentInputFeedback {
        check(isMainScreenAgent())
        checkPhoneInput()
        if (source == PhoneMainSource.ACCESSIBILITY) {
            com.ai.assistance.operit.data.repository.UIHierarchyManager.performSwipe(context, x, y, xx, yy, 260L)
        } else {
            toolImplementations.swipe(AITool("swipe", listOf(
                ToolParameter("start_x", x.toString()), ToolParameter("start_y", y.toString()),
                ToolParameter("end_x", xx.toString()), ToolParameter("end_y", yy.toString()),
                ToolParameter("duration", "260"),
            ))).success
        }
    }

    internal suspend fun pressMain(key: String): Boolean = withAgentInputFeedback {
        check(isMainScreenAgent())
        val code = when (key) {
            "UP", "DOWN", "LEFT", "RIGHT" -> "KEYCODE_DPAD_$key"
            "TAB", "ESCAPE", "BACK", "ENTER" -> "KEYCODE_$key"
            else -> throw PhoneUiException("需要确认或不支持的按键")
        }
        checkPhoneInput()
        toolImplementations.pressKey(AITool("press_key", listOf(ToolParameter("key_code", code)))).success
    }

    // 快速模式的本地灰度采样不入池，不反复隐藏停止按钮。模型只接收已隐藏卡片的当前一帧。
    private var lastCaptureMs = 0L
    internal suspend fun mainFrame(forModel: Boolean, registered: (String) -> Unit): PhoneSurface = withContext(Dispatchers.IO) {
        check(isMainScreenAgent())
        val overlay = UIAutomationProgressOverlay.getInstance(context)
        val card = withContext(Dispatchers.Main.immediate) { overlay.sampleExclusion() }
        val capture: suspend () -> PhoneSurface = {
            // 无障碍截图服务限制相邻调用间隔。只串行采一帧，不累积计时器请求。
            val wait = lastCaptureMs + 400L - System.nanoTime() / 1_000_000
            if (wait > 0) delay(wait)
            checkPhoneInput()
            val (image, dimensions) = toolImplementations.captureScreenshotBitmap(buildScreenshotTool())
            lastCaptureMs = System.nanoTime() / 1_000_000
            val bitmap = image ?: throw PhoneUiException("无法获取主屏画面，未继续执行")
            try {
                checkPhoneInput()
                val width = dimensions?.first ?: bitmap.width
                val height = dimensions?.second ?: bitmap.height
                val sample = sampleMainBitmap(bitmap, width, height, card)
                if (forModel) {
                    val link = saveCompressedScreenshotFromBitmap(bitmap).first ?: throw PhoneUiException("画面注册失败")
                    val id = link.substringAfter("id=\"").substringBefore('"')
                    registered(id)
                    val info = ImagePoolManager.getImage(id) ?: throw PhoneUiException("本轮图片不可用")
                    PhoneSurface(info.width, info.height, sample, link)
                } else PhoneSurface(bitmap.width, bitmap.height, sample, "")
            } finally {
                bitmap.recycle()
            }
        }
        if (forModel) withAgentUiHiddenForScreenshot(resolveShowerUsageContext(), capture) else capture()
    }

    suspend fun executeAgentAction(parsed: ParsedAgentAction): ActionExecResult {
        val actionName = parsed.actionName ?: return fail(message = "Missing action name")
        return dispatchDeviceAction(actionName, parsed.fields)
    }

    private suspend fun dispatchDeviceAction(actionName: String, fields: Map<String, String>): ActionExecResult {

        val showerCtx = resolveShowerUsageContext()
        if (!isMainScreenAgent() && actionName !in setOf("Launch", "Take_over", "Wait") &&
            !samePhoneVirtualDisplay(observedDisplay, showerCtx.showerDisplayId)) {
            return fail(shouldFinish = true, message = context.getString(R.string.phone_agent_virtual_screen_not_started))
        }
        if (!isMainScreenAgent() && !showerCtx.isAdbOrHigher) {
            return fail(shouldFinish = true, message = context.getString(R.string.phone_agent_need_debug_permission))
        }
        return when (actionName) {
            "Launch" -> {
                val app = fields["app"]?.takeIf { it.isNotBlank() } ?: return fail(message = "No app name specified for Launch")
                val packageName = if (isMainScreenAgent()) app else resolveAppPackageName(app)
                if (launchState.suppressesLaunch(packageName)) {
                    return ok(message = "No Launch dispatched: this task is already tracking $packageName. Continue from the current page with Wait or Inspect; unavailable nodes do not authorize a restart.")
                }
                try {
                    // A new tool invocation clears launch history, including after user takeover.
                    // Observe the real foreground before prewarm/Launch can send another launcher Intent.
                    if (isMainScreenAgent() && PermissionCapabilityResolver.uiSnapshot(context).canUseAccessibility && isAppForeground(packageName) == true) {
                        launchState.reuseForeground(packageName)
                        AppLogger.d("PhoneAgent", "[$agentId] launch_reused_foreground: package=$packageName; no start_app dispatched")
                        return ok(message = "Target app $packageName is already in the foreground. No launch was dispatched; continue from the current page, including steps completed by the user.")
                    }
                    if (showerCtx.isAdbOrHigher && !isMainScreenAgent()) {
                        checkPhoneInput()
                        val pm = context.packageManager
                        val hasLaunchableTarget = pm.getLaunchIntentForPackage(packageName) != null
                        ensureVirtualDisplayIfAdbOrHigher()

                        val metrics = context.resources.displayMetrics
                        val width = metrics.widthPixels
                        val height = metrics.heightPixels
                        val dpi = metrics.densityDpi
                        val bitrateKbps = try {
                            DisplayPreferencesManager.getInstance(context).getVirtualDisplayBitrateKbps()
                        } catch (e: Exception) { 3000 }

                        val created = ShowerController.ensureDisplay(agentId, context, width, height, dpi, bitrateKbps = bitrateKbps)
                        val display = ShowerController.getDisplayId(agentId)
                        if (!created || display == null || display <= 0) {
                            return fail(shouldFinish = true, message = context.getString(R.string.phone_agent_virtual_screen_not_started))
                        }
                        VirtualDisplayOverlay.getInstance(context, agentId).show(display)
                        checkPhoneInput()
                        val launched = hasLaunchableTarget && launchOnDisplay(display, packageName)

                        if (launched) {
                            launchState.accepted(packageName)
                            try {
                                VirtualDisplayOverlay.getInstance(context, agentId).updateCurrentAppPackageName(packageName)
                            } catch (_: Exception) {}
                            useShowerIndicatorForAgent(context, agentId)
                            settlePhoneFrame(null, launching = true, sample = ::frame)
                            ok()
                        } else if (hasLaunchableTarget) {
                            fail(shouldFinish = true, message = "Virtual launch unconfirmed; no additional launch dispatched.")
                        } else {
                            val desktopPackage = "com.ai.assistance.operit.desktop"
                            val desktopLaunched = launchOnDisplay(display, desktopPackage)
                            if (desktopLaunched) {
                                try {
                                    VirtualDisplayOverlay.getInstance(context, agentId).updateCurrentAppPackageName(desktopPackage)
                                } catch (_: Exception) {}
                                useShowerIndicatorForAgent(context, agentId)
                                settlePhoneFrame(null, launching = true, sample = ::frame)
                                ok()
                            } else {
                                fail(message = "Failed to launch on Shower virtual display")
                            }
                        }
                    } else {
                        checkPhoneInput()
                        val result = aiToolManager.executeTool(
                            AITool("start_app", listOf(ToolParameter("package_name", packageName)))
                        )
                        if (result.success) {
                            launchState.accepted(packageName)
                            ok(message = "Launch request accepted for $packageName; window observation is pending. Do not relaunch because the first node read is unavailable.")
                        } else {
                            fail(message = result.error ?: "Failed to launch app: $packageName")
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    fail(message = "Exception while launching app: ${e.message}")
                }
            }
            "Tap" -> {
                val element = fields["element"] ?: return fail(message = "No element for Tap")
                val (x, y) = parseRelativePoint(element)
                    ?: return fail(message = "Tap requires exactly two normalized integers in 0..999: $element")
                val exec = dispatchTapAtPixels(x, y, context.getString(R.string.phone_agent_source_coordinates))
                if (exec.success && !exec.shouldFinish) settleInput()
                exec
            }
            "Type" -> {
                val text = fields["text"] ?: ""
                val exec = withAgentInputFeedback {
                    if (showerCtx.canUseShowerForInput) {
                        try {
                            // 选中或删除的派发结果不确定时，不能继续批量删除或粘贴。
                            if (!sendKey(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)) {
                                return@withAgentInputFeedback fail(message = "Selection unconfirmed; inspect before continuing")
                            }
                            delay(80)
                            if (!sendKey(KeyEvent.KEYCODE_DEL)) {
                                return@withAgentInputFeedback fail(message = "Clear unconfirmed; do not retry blindly")
                            }
                            delay(300)
                            if (text.isEmpty()) return@withAgentInputFeedback ok()
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                ?: return@withAgentInputFeedback fail(message = "Clipboard unavailable")
                            checkDisplayInput()
                            clipboard.setPrimaryClip(ClipData.newPlainText("operit_input", text))
                            delay(100)
                            val pasted = sendKey(KeyEvent.KEYCODE_PASTE)
                            if (pasted) ok() else fail(message = "Shower PASTE failed")
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            fail(message = "Error typing via Shower: ${e.message}")
                        }
                    } else {
                        val params = mainDisplayParams(listOf(ToolParameter("text", text)))
                        val result = toolImplementations.setInputText(AITool("set_input_text", params))
                        if (result.success) ok() else fail(message = result.error ?: "Type failed")
                    }
                }
                if (exec.success && !exec.shouldFinish) settleInput()
                exec
            }
            "Swipe" -> {
                val start = fields["start"] ?: return fail(message = "Missing swipe start")
                val end = fields["end"] ?: return fail(message = "Missing swipe end")
                val (sx, sy) = parseRelativePoint(start) ?: return fail(message = "Invalid swipe start")
                val (ex, ey) = parseRelativePoint(end) ?: return fail(message = "Invalid swipe end")
                AppLogger.d("PhoneAgent", "[$agentId] swipe_request: normalized_start=$start normalized_end=$end pixel_start=($sx,$sy) pixel_end=($ex,$ey)")
                val exec = withAgentInputFeedback {
                    if (showerCtx.canUseShowerForInput) {
                        val okSwipe = withContext(Dispatchers.IO) {
                            checkDisplayInput()
                            ShowerController.swipe(agentId, sx, sy, ex, ey)
                        }
                        if (okSwipe) ok(message = "Swipe dispatched; inspect the target content to verify scrolling.")
                        else fail(message = "Swipe delivery was not confirmed and may have partially taken effect. Inspect the current page before any repeat.")
                    } else {
                        val params = mainDisplayParams(listOf(
                            ToolParameter("start_x", sx.toString()), ToolParameter("start_y", sy.toString()),
                            ToolParameter("end_x", ex.toString()), ToolParameter("end_y", ey.toString())
                        ))
                        val result = toolImplementations.swipe(AITool("swipe", params))
                        if (result.success) ok(message = "Swipe dispatched; inspect the target content to verify scrolling.")
                        else fail(message = "Swipe delivery was not confirmed: ${result.error}. Inspect the current page before any repeat.")
                    }
                }
                if (exec.success && !exec.shouldFinish) settleInput()
                exec
            }
            "Back" -> {
                val exec = withAgentInputFeedback {
                    if (showerCtx.canUseShowerForInput) {
                        val okKey = sendKey(KeyEvent.KEYCODE_BACK)
                        if (okKey) ok() else fail(message = "Shower BACK failed")
                    } else {
                        val params = mainDisplayParams(listOf(ToolParameter("key_code", "KEYCODE_BACK")))
                        val result = toolImplementations.pressKey(AITool("press_key", params))
                        if (result.success) ok() else fail(message = result.error ?: "Back failed")
                    }
                }
                if (exec.success && !exec.shouldFinish) settleInput()
                exec
            }
            "Home" -> {
                val exec = withAgentInputFeedback {
                    if (showerCtx.canUseShowerForInput) {
                        val okKey = sendKey(KeyEvent.KEYCODE_HOME)
                        if (okKey) ok() else fail(message = "Shower HOME failed")
                    } else {
                        val params = mainDisplayParams(listOf(ToolParameter("key_code", "KEYCODE_HOME")))
                        val result = toolImplementations.pressKey(AITool("press_key", params))
                        if (result.success) ok() else fail(message = result.error ?: "Home failed")
                    }
                }
                if (exec.success && !exec.shouldFinish) settleInput()
                exec
            }
            "Wait" -> {
                val seconds = fields["duration"]?.replace("seconds", "")?.trim()?.toDoubleOrNull() ?: 1.0
                delay((seconds * 1000).toLong().coerceAtLeast(0L))
                ok()
            }
            "Take_over" -> ok(shouldFinish = true, message = fields["message"] ?: "User takeover required")
            else -> fail(message = "Unknown action: $actionName")
        }
    }

    private suspend fun <T> withAgentUiHiddenForScreenshot(
        showerCtx: ShowerUsageContext,
        block: suspend () -> T
    ): T {
        val shouldHideUiDuringAction = isMainScreenAgent() || !showerCtx.canUseShowerForInput
        if (!shouldHideUiDuringAction || screenshotHiddenDepth > 0) return block()

        val floatingService = FloatingChatService.getInstance()
        val progressOverlay = UIAutomationProgressOverlay.getInstance(context)
        screenshotHiddenDepth++
        try {
            if (isMainScreenAgent()) {
                floatingService?.setStatusIndicatorVisible(false)
            }
            progressOverlay.setOverlayVisible(false)
            UIOperationOverlay.getInstance(context).setVisibleForScreenshot(false)
            delay(200)
            return block()
        } finally {
            screenshotHiddenDepth--
            withContext(NonCancellable) {
                if (isMainScreenAgent()) floatingService?.setStatusIndicatorVisible(true)
                progressOverlay.setOverlayVisible(true)
                UIOperationOverlay.getInstance(context).setVisibleForScreenshot(true)
            }
        }
    }

    private suspend fun ensureVirtualDisplayIfAdbOrHigher() {
        if (isMainScreenAgent()) return
        try {
            val permissionState = resolvePrivilegedExecutionState(
                context = context,
                androidPermissionPreferences = androidPermissionPreferences,
            )
            if (!permissionState.isAdbOrHigher) return

            ShowerServerManager.ensureServerStarted(context)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e("ActionHandler", "[$agentId] Error ensuring Shower", e)
        }
    }

    private fun mainDisplayParams(params: List<ToolParameter>): List<ToolParameter> {
        check(isMainScreenAgent()) { "Virtual display input cannot be routed via a main-screen tool" }
        return params
    }

    private fun ok(shouldFinish: Boolean = false, message: String? = null) = ActionExecResult(true, shouldFinish, message)
    private fun fail(shouldFinish: Boolean = false, message: String) = ActionExecResult(false, shouldFinish, message)

    internal fun coordinatePrompt(): String =
        "[COORDINATE_SPACE] Legacy do Tap/Swipe use normalized integers 0..999 on each axis, never image pixels. " +
            "Physical screen=${screenWidth}x${screenHeight}; x_pixel=floor(x*width/1000), y_pixel=floor(y*height/1000). " +
            "Image resizing does not change normalized coordinates. Node Sequence targets use selectors, not coordinates."

    private fun parseRelativePoint(value: String): Pair<Int, Int>? =
        mapPhoneNormalizedPoint(value, screenWidth, screenHeight)

    private suspend fun resolveAppPackageName(app: String): String {
        val trimmed = app.trim()
        val lowered = trimmed.lowercase(Locale.getDefault())
        fun lookup(): String? =
            StandardUITools.APP_PACKAGES[app] ?: StandardUITools.APP_PACKAGES[trimmed] ?: StandardUITools.APP_PACKAGES[lowered]

        lookup()?.let { return it }

        syncAppPackagesFromToolIfNeeded()
        return lookup() ?: trimmed
    }

    private suspend fun syncAppPackagesFromToolIfNeeded() {
        if (appPackagesSyncedFromTool) return
        appPackagesSyncedFromTool = true

        val listResult = aiToolManager.executeTool(AITool("list_installed_apps"))
        if (!listResult.success) {
            AppLogger.w("PhoneAgent", "[$agentId] Failed to sync app packages from tool layer: ${listResult.error}")
            return
        }

        val appListData = listResult.result as? AppListData ?: return
        val discoveredPackages = mutableMapOf<String, String>()

        appListData.packages.forEach { entry ->
            val parsed = parseToolAppEntry(entry) ?: return@forEach
            val (appName, packageName) = parsed
            if (appName.isBlank() || packageName.isBlank()) return@forEach

            discoveredPackages.putIfAbsent(appName, packageName)
            discoveredPackages.putIfAbsent(appName.lowercase(Locale.getDefault()), packageName)
        }

        if (discoveredPackages.isNotEmpty()) {
            StandardUITools.addAppPackages(discoveredPackages)
        }
    }

    private fun parseToolAppEntry(entry: String): Pair<String, String>? {
        val left = entry.lastIndexOf('(')
        val right = entry.lastIndexOf(')')
        if (left < 0 || right <= left) return null

        val appName = entry.substring(0, left).trim()
        val packageName = entry.substring(left + 1, right).trim()
        if (packageName.isBlank()) return null
        return Pair(if (appName.isBlank()) packageName else appName, packageName)
    }
}

/** Interface for providing tool implementations to the ActionHandler. */
interface ToolImplementations {
    suspend fun tap(tool: AITool): ToolResult
    suspend fun longPress(tool: AITool): ToolResult
    suspend fun setInputText(tool: AITool): ToolResult
    suspend fun swipe(tool: AITool): ToolResult
    suspend fun pressKey(tool: AITool): ToolResult
    suspend fun captureScreenshot(tool: AITool): Pair<String?, Pair<Int, Int>?>
    suspend fun captureScreenshotBitmap(tool: AITool): Pair<Bitmap?, Pair<Int, Int>?> {
        val (filePath, dimensions) = captureScreenshot(tool)
        if (filePath == null) {
            return Pair(null, dimensions)
        }

        val bitmap = BitmapFactory.decodeFile(filePath) ?: return Pair(null, dimensions)
        val resolvedDimensions = dimensions ?: Pair(bitmap.width, bitmap.height)
        return Pair(bitmap, resolvedDimensions)
    }
}
