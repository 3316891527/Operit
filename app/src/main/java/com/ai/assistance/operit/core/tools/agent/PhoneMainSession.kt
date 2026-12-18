package com.ai.assistance.operit.core.tools.agent

import com.ai.assistance.operit.ui.common.displays.PhoneAgentUiStatus
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.stream.Stream
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import org.json.JSONObject

/** 主屏宿主的内部边界；真实设备与轨迹回放共用下方的会话和派发器。 */
internal interface PhoneMainDevice {
    val source: PhoneMainSource
    val driver: PhoneUiDriver
    val launch: PhoneAppLaunchState
    suspend fun checkBackend()
    suspend fun open(target: PhoneLaunchTarget)
    suspend fun frame(forModel: Boolean, register: (String) -> Unit): PhoneSurface
    fun release(id: String)
    suspend fun tap(x: Int, y: Int): Boolean
    suspend fun drag(x: Int, y: Int, xx: Int, yy: Int): Boolean
    suspend fun press(key: String): Boolean
    suspend fun confirmEnter(): Boolean
}

/** 主屏任务固定输入通道。观察失效时只丢弃旧动作，不重启应用，也不重放已派发的输入。 */
internal class PhoneMainSession(
    private val device: PhoneMainDevice,
    private val performance: PhoneAgentPerformance,
    private val maxSteps: Int,
    private val images: Boolean,
    private val status: (PhoneAgentUiStatus) -> Unit,
    private val request: suspend (List<Pair<String, String>>) -> Stream<String>,
) {
    private val source = device.source
    private val driver = device.driver

    init { performance.mainBackend = source.name.lowercase() }

    private val trace = mutableListOf<Pair<String, String>>()
    private var initialGoal: String? = null
    private var feedback = ""
    private var corrected = false
    private var needsSettle = false
    private var lastPage: PhoneUiSnapshot? = null
    private var lastPlan: PhoneLiveCommand? = null
    private var repeated = false
    private var ownsTransition = false
    private var observedPackage: String? = null
    private var imageId: String? = null
    private val launch get() = device.launch
    private val remaining get() = maxSteps - performance.actions

    fun invalidate() {
        feedback = "User took over. Recheck the current screen. Do not replay earlier input."
        lastPage = null
        lastPlan = null
        repeated = false
        ownsTransition = false
        needsSettle = false
    }

    suspend fun start(target: PhoneLaunchTarget) {
        if (remaining <= 0) throw PhoneUiException("操作预算已用完。")
        status(PhoneAgentUiStatus.EnteringApp)
        device.checkBackend()
        checkPhoneInput()
        device.open(target)
        if (!launch.foregroundConfirmed) {
            performance.actions++
            performance.markInput()
        }
        needsSettle = true
        ownsTransition = true
    }

    private suspend fun prepareLaunch(checkpoint: suspend () -> Unit): PhoneUiSnapshot? {
        val target = launch.pendingPackage ?: return null
        val deadline = requireNotNull(launch.deadlineMs)
        val page = PhoneStartupObservation(launch.nowMs).read(deadline, checkpoint) {
            PhoneStartupGate().read(target, deadline, checkpoint, launch.nowMs, driver::read)
        }
        if (page.packageName != target || page.hasStartupBlocker()) throw PhoneUiUnavailableException("目标窗口尚未就绪")
        launch.observationAvailable(target)
        return page
    }

    private suspend fun capture(forModel: Boolean): PhoneSurface {
        val start = System.nanoTime()
        performance.screenshotAttempts++
        return try {
            device.frame(forModel) { imageId = it }.also {
                if (forModel) performance.screenshots++
            }
        } finally {
            performance.screenshotNs += System.nanoTime() - start
        }
    }

    private data class Observation(val page: PhoneUiSnapshot, val frame: PhoneSurface?, val earlier: PhoneFrame?)

    private fun releaseImage() {
        imageId?.let { device.release(it) }
        imageId = null
    }

    private fun validatePage(page: PhoneUiSnapshot) {
        if (observedPackage == null) observedPackage = launch.packageName ?: page.packageName
        if (observedPackage != page.packageName) throw PhoneUiException("目标应用已切换，未派发新输入")
        if (page.nodes.any { page.isVisible(it) && it.password }) throw PhoneUiException("存在密码控件，需要手动接管")
    }

    private suspend fun observe(checkpoint: suspend () -> Unit): Observation {
        val launchPage = prepareLaunch(checkpoint)
        val launching = launchPage != null
        checkpoint()
        if (!images) {
            needsSettle = false
            return Observation(driver.read().also(::validatePage), null, null)
        }
        // 直接让模型图参与最后一次稳定比较。换页期间的候选图必须先释放，不能放进下一次请求。
        var prior = when {
            !needsSettle -> null
            launchPage != null -> launchPage.also(::validatePage)
            else -> driver.read().also(::validatePage)
        }
        var previous = if (needsSettle) capture(false).sample else null
        val deadline = launch.nowMs() + 2200L
        repeat(4) {
            checkpoint()
            val (page, frame) = coroutineScope {
                val pending = async { capture(true) }
                val page = driver.read().also(::validatePage)
                page to pending.await()
            }
            checkpoint()
            val current = frame.sample
            if (page.screenBounds != PhoneBounds(0, 0, current.width, current.height)) {
                throw PhoneUiException("屏幕尺寸已变化，请重新观察")
            }
            val before = previous
            val oldPage = prior
            val blank = launching && current.isBlankFrame()
            val same = oldPage == null || oldPage.sameVisiblePage(page) || PhoneControls(oldPage).sameScene(PhoneControls(page))
            val settled = before == null || !before.changed(current) ||
                before.sharesLayout(current) && PhoneControls(page).hasSurface()
            if (!blank && !page.hasStartupBlocker() && same && settled) {
                needsSettle = false
                return Observation(page, frame, before)
            }
            val reason = when {
                blank -> "blank"
                page.hasStartupBlocker() -> "blocker"
                !same -> "scene"
                else -> "layout"
            }
            AppLogger.d("PhoneAgent", "main_settle: retry=$it reason=$reason")
            releaseImage()
            if (launch.nowMs() >= deadline || it == 3) throw PhoneUiException("目标画面未稳定，已停止操作：$reason")
            previous = current
            prior = page
            delay(80)
        }
        error("未取得主屏观察")
    }
    private fun record(line: String) {
        val safe = line.replace("<", "\\u003c")
        val previous = trace.lastOrNull()
        if (previous?.first == "assistant") trace[trace.lastIndex] = "assistant" to (previous.second + "\n" + safe)
        else trace.add("assistant" to safe)
    }

    suspend fun step(goal: String, correction: String?, revoked: () -> Boolean): StepResult = try {
        runTurn(goal, correction, revoked)
    } finally {
        releaseImage()
    }

    private suspend fun runTurn(goal: String, correction: String?, revoked: () -> Boolean): StepResult {
        val start = System.nanoTime()
        val reads = performance.nodeReads
        val shots = performance.screenshotAttempts
        val checkpoint: suspend () -> Unit = {
            if (revoked()) throw PhoneUiException("用户已接管")
            checkPhoneInput()
        }
        if (initialGoal == null) initialGoal = goal
        if (correction != null) {
            invalidate()
            corrected = true
            trace.add("user" to JSONObject().put("correction", correction).toString().replace("<", "\\u003c"))
        }
        status(PhoneAgentUiStatus.Scanning)
        checkpoint()
        device.checkBackend()
        val (page, frame, earlier) = observe(checkpoint)
        val summarizing = System.nanoTime()
        val summary = page.summary(goal)
        performance.summaryNs += System.nanoTime() - summarizing
        if (frame == null && summary.shown.isEmpty()) throw PhoneUiException("没有可用的主屏节点，未发送输入")
        performance.observations++
        performance.observationMs += (System.nanoTime() - start) / 1_000_000
        val mode = if (images) "fast" else "serial"
        AppLogger.d("PhoneAgent", "main_observation: source=$source mode=$mode nodes=${page.nodes.size} shown=${summary.shown.size} budget=$remaining")
        var taps = 0
        var firstTap = 0L
        var span = 0L
        var kind = "none"
        val executor = PhoneNodeActionExecutor(driver,
            point = device::tap,
            drag = device::drag,
            press = device::press,
            before = { action ->
                if (remaining <= 0) throw PhoneUiException("操作预算已用完")
                device.checkBackend()
                checkpoint()
                kind = action
                status(when (action) {
                    "type" -> PhoneAgentUiStatus.Typing
                    "drag" -> PhoneAgentUiStatus.Swiping
                    "press" -> PhoneAgentUiStatus.Working
                    else -> PhoneAgentUiStatus.Tapping
                })
                performance.markInput()
                performance.actions++
            }, record = { line, tap ->
                record(line)
                if (tap) {
                    val now = System.nanoTime()
                    if (taps++ == 0) firstTap = now
                    span = (now - firstTap) / 1_000_000
                    performance.acceptedTaps++
                }
            })
        val nodes = PhoneLiveNodes(driver, page, goal, executor, frame, { capture(false).sample },
            confirmEnter = device::confirmEnter, corrected = corrected, earlier = earlier,
            watchTree = source == PhoneMainSource.ACCESSIBILITY)
        val keys = nodes.visibleKeys
        val history = PhoneMainProtocol.turns(requireNotNull(initialGoal), trace, page, summary.payload, frame,
            keys, feedback, remaining, launch.packageName)
        val local = if (images && !corrected && performance.observations == 1) PhoneMainProtocol.instant(goal, frame, page) else null
        val turn = PhoneLiveTurn(remaining, serial = !images)
        var terminal: PhoneLiveCommand.Control? = null
        var first: PhoneLiveCommand? = null
        var stale = false
        var staleStage = "none"
        var staleReason = "none"
        val dispatch: suspend (PhoneLiveCommand, suspend () -> Unit) -> Unit = { cmd, guard ->
            guard()
            if (cmd is PhoneLiveCommand.Control && cmd.verb in setOf("done", "ask")) {
                terminal = cmd
            } else {
                if (first == null) {
                    first = cmd
                    val same = lastPlan == cmd && lastPage?.sameVisiblePage(page) == true
                    if (same && repeated) throw PhoneUiException("相同操作没有推进界面，已停止")
                    repeated = same
                }
                if (cmd is PhoneLiveCommand.Control && cmd.verb == "wait") {
                    kind = "wait"
                    status(PhoneAgentUiStatus.Waiting)
                    performance.conditionWaitMs += cmd.argument.toLong()
                }
                val began = System.nanoTime()
                try {
                    nodes.dispatch(cmd, guard)
                } finally {
                    val elapsed = (System.nanoTime() - began) / 1_000_000
                    performance.executionMs += elapsed
                    performance.liveDispatchMs += elapsed
                }
            }
        }
        status(PhoneAgentUiStatus.Planning)
        try {
            if (local != null) {
                turn.collect({ emit -> emit(local); "" }, { false }, revoked, dispatch = dispatch)
            } else {
                performance.modelCalls++
                val modelStart = System.nanoTime()
                turn.collectModel(request = { request(history) }, revoked = revoked, onModelEnd = {
                    val elapsed = (System.nanoTime() - modelStart) / 1_000_000
                    performance.modelMs += elapsed
                    if (images) {
                        performance.imageModelCalls++
                        performance.imageModelMs += elapsed
                    } else {
                        performance.nodeModelCalls++
                        performance.nodeModelMs += elapsed
                    }
                }, watch = if (images) nodes::watch else null, dispatch = dispatch)
            }
        } catch (e: PhonePlanChanged) {
            stale = true
            staleStage = e.stage
            staleReason = e.reason.name.lowercase()
        } finally {
            if (executor.delivered > 0) {
                needsSettle = true
                performance.liveBatches++
                performance.longestBatch = maxOf(performance.longestBatch, executor.delivered)
            }
            if (taps > performance.longestTapBatch) {
                performance.longestTapBatch = taps
                performance.longestTapBatchMs = span
            }
            if (turn.formatError) performance.formatErrors++
            if (stale || turn.stopped != null) performance.liveInterruptions++
            AppLogger.d("PhoneAgent", "main_turn: mode=$mode kind=$kind inputs=${executor.attempts} delivered=${executor.delivered} " +
                "accepted_taps=$taps tap_span_ms=$span visible_keys=${keys.size} node_reads=${performance.nodeReads - reads} " +
                "screenshot_attempts=${performance.screenshotAttempts - shots} format_error=${turn.formatError} stale=$stale " +
                "stale_stage=$staleStage stale_reason=$staleReason watch_frames=${nodes.watches} " +
                "motion_checks=${nodes.motionChecks} local_checks=${nodes.localChecks} " +
                "turn_ms=${(System.nanoTime() - start) / 1_000_000} stop_reason=${turn.stopped}")
        }
        checkpoint()
        val problem = turn.stopped
        if (executor.awaitingReceipt || problem != null) {
            val message = problem ?: "输入状态未确认"
            return StepResult(false, true, null, null, "$message。本次已停止，不能重发任务或重放输入。")
        }
        // 只有快速模式可以接续本任务引起的页面切换。首次输入前的外部换页不能自动重规划。
        if (executor.delivered > 0) ownsTransition = true
        if (stale && (!images || !ownsTransition)) {
            return StepResult(false, true, null, null, "操作前界面已变化，已取消本轮指令。")
        }
        if (executor.delivered > 0 || kind == "wait") {
            lastPage = page
            lastPlan = first
        }
        feedback = if (stale) "Page changed. Pending commands discarded. Check progress before acting." else ""
        if (!stale) {
            terminal?.let { return StepResult(it.verb == "done", true, null, null, it.argument) }
            if (local != null && executor.delivered == 1) return StepResult(true, true, null, null, "已派发指定操作")
        }
        return StepResult(true, false, null, null, feedback)
    }
}
