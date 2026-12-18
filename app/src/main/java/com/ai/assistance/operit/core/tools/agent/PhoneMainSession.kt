package com.ai.assistance.operit.core.tools.agent

import android.content.Context
import com.ai.assistance.operit.core.tools.permissions.PermissionCapabilityResolver
import com.ai.assistance.operit.data.preferences.androidPermissionPreferences
import com.ai.assistance.operit.data.repository.UIHierarchyManager
import com.ai.assistance.operit.ui.common.displays.PhoneAgentUiStatus
import com.ai.assistance.operit.util.android.LocaleUtils
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.media.ImagePoolManager
import com.ai.assistance.operit.util.stream.Stream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/** 主屏任务固定输入通道。观察失效时只丢弃旧动作，不重启应用，也不重放已派发的输入。 */
internal class PhoneMainSession(
    private val context: Context,
    private val handler: ActionHandler,
    private val performance: PhoneAgentPerformance,
    private val maxSteps: Int,
    private val images: Boolean,
    private val status: (PhoneAgentUiStatus) -> Unit,
    private val request: suspend (List<Pair<String, String>>) -> Stream<String>,
) {
    private lateinit var source: PhoneMainSource
    private lateinit var checkBackend: suspend () -> Unit
    private var driver: PhoneUiDriver? = null
    private var cached: PhoneUiSnapshot? = null
    private var feedback = ""
    private var failures = 0
    private var imageId: String? = null
    private var requireVisual = false
    private var corrected = false
    private var calculatorInput = false
    private val enteredKeys = StringBuilder()
    private var expressionResult: List<String>? = null
    private val recent = ArrayDeque<String>()
    private val english = !LocaleUtils.usesChineseContent(context)
    private val launch get() = handler.launchState
    private val remaining get() = maxSteps - performance.actions

    suspend fun prepare() {
        val caps = PermissionCapabilityResolver.uiSnapshot(context)
        source = phoneMainSource(caps.canUseAccessibility, caps.hasPrivilegedShell, images)
            ?: throw PhoneUiException("主屏自动化需要管理员模式和可用的无障碍、Shizuku 或 Root。")
        performance.mainBackend = source.name.lowercase()
        checkBackend = {
            val mode = androidPermissionPreferences.preferredPermissionLevelFlow.first()
            if (mode != caps.mode) throw PhoneUiException("权限模式已变化，已停止主屏操作。")
            if (source == PhoneMainSource.ACCESSIBILITY) {
                if (!UIHierarchyManager.isAccessibilityServiceEnabled(context)) throw PhoneUiException("无障碍服务已断开。")
            } else if (PermissionCapabilityResolver.statusShellSnapshot(context, caps.mode).shellBackend != caps.shellBackend) {
                throw PhoneUiException("主屏输入授权已变化。")
            }
        }
        if (source != PhoneMainSource.IMAGE) {
            driver = MainScreenUiDriver(context, { handler.withLocalInputFeedback(it) },
                { x, y -> handler.tapNode(x, y, source) },
                performance, shell = source == PhoneMainSource.SHELL, shellType = handler::typeMainText, beforeInput = checkBackend)
        }
    }

    fun invalidate() {
        cached = null
        feedback = "User took over. Recheck the current screen. Do not replay earlier input."
        recent.clear()
        calculatorInput = false
        enteredKeys.clear()
        expressionResult = null
        failures = 0
        requireVisual = false
    }

    suspend fun start(target: PhoneLaunchTarget) {
        if (remaining <= 0) throw PhoneUiException("操作预算已用完。")
        status(PhoneAgentUiStatus.EnteringApp)
        checkBackend()
        checkPhoneInput()
        val outcome = handler.mainAction("Launch", mapOf("app" to target.packageName))
        if (!outcome.success) throw PhoneUiException(outcome.message ?: "未能启动目标应用。")
        if (!launch.foregroundConfirmed) {
            performance.actions++
            performance.markInput()
        }
        recent.addLast("target=${target.packageName}")
    }

    private suspend fun readPage(checkpoint: suspend () -> Unit): PhoneUiSnapshot? {
        val reader = driver ?: return null
        val target = launch.pendingPackage
        val previous = cached
        cached = null
        if (target == null && previous != null && System.nanoTime() / 1_000_000 - previous.capturedAtMs in 0L..600L) {
            performance.reusedObservations++
            return previous
        }
        val page = if (target == null) reader.read() else {
            val deadline = requireNotNull(launch.deadlineMs)
            PhoneStartupObservation().read(deadline, checkpoint) {
                PhoneStartupGate().read(target, deadline, checkpoint, read = reader::read)
            }
        }
        if (target != null && (page.packageName != target || page.hasStartupBlocker())) {
            throw PhoneUiUnavailableException("目标窗口还未就绪。")
        }
        launch.observationAvailable(page.packageName)
        return page
    }

    private suspend fun capture(): String {
        val start = System.nanoTime()
        performance.screenshotAttempts++
        return try {
            val link = handler.captureScreenshotForAgent() ?: throw PhoneUiException("主屏画面不可用，未发送输入。")
            imageId = link.substringAfter("id=\"", "").substringBefore('"').takeIf { it.isNotBlank() }
            performance.screenshots++
            link
        } finally {
            performance.screenshotNs += (System.nanoTime() - start)
        }
    }

    suspend fun step(goal: String, correction: String?, revoked: () -> Boolean): StepResult = try {
        runTurn(goal, correction, revoked)
    } finally {
        imageId?.let { ImagePoolManager.removeImage(it) }
        imageId = null
    }

    private suspend fun runTurn(goal: String, correction: String?, revoked: () -> Boolean): StepResult {
        val readsBefore = performance.nodeReads
        val shotsBefore = performance.screenshotAttempts
        status(PhoneAgentUiStatus.Scanning)
        if (correction != null) {
            invalidate()
            corrected = true
        }
        val start = System.nanoTime()
        val checkpoint: suspend () -> Unit = {
            if (revoked()) throw PhoneUiException("用户已接管。")
            checkPhoneInput()
        }
        checkpoint()
        checkBackend()
        val page = try {
            readPage(checkpoint)
        } catch (e: PhoneUiUnavailableException) {
            if (launch.pendingPackage != null || !images) throw e
            null
        }
        checkpoint()
        val summaryStart = System.nanoTime()
        val summary = page?.summary(goal)
        performance.summaryNs += System.nanoTime() - summaryStart
        val usable = summary != null && summary.shown.isNotEmpty()
        val visual = images && (requireVisual || !usable || summary?.shown?.none {
            it.scrollable || it.editable || it.modelLabel.isNotBlank()
        } == true)
        if (!visual && !usable) throw PhoneUiException("没有可用的主屏节点，未执行操作。")
        if (visual && page?.nodes?.any { it.password && page.isVisible(it) } == true) {
            throw PhoneUiException("存在密码控件，需要手动接管。")
        }
        val actual = if (visual) "[SCREENSHOT] ${capture()}" else "[UI_STATE] ${requireNotNull(summary).payload}"
        checkpoint()
        performance.observations++
        performance.observationMs += (System.nanoTime() - start) / 1_000_000
        val canLaunch = launch.packageName?.let { !launch.suppressesLaunch(it) } ?: true
        val canType = !visual && summary?.shown?.any { it.editable && it.focused && !it.password } == true
        val controls = if (!visual && page != null && summary != null) PhoneControls(page, summary.candidates, summary.shown) else null
        val visibleKeys = controls?.visibleKeys.orEmpty()
        val keypad = controls?.isKeypad == true && expressionResult == null
        val candidate = if (keypad && page != null && enteredKeys.isEmpty() && !corrected) {
            explicitKeyGroup(goal, visibleKeys, remaining, page)
        } else null
        val prompt = PhoneMainProtocol.prompt(english, visual, canLaunch, canType, keypad)
        val input = buildString {
            appendLine((if (corrected) "[USER_CORRECTION] " else "[GOAL] ") + JSONObject.quote(goal))
            appendLine("[ACTION_BUDGET] $remaining")
            if (recent.isNotEmpty()) appendLine("[RECENT] ${recent.joinToString("; ")}")
            if (feedback.isNotBlank()) appendLine("[STATUS] $feedback")
            if (expressionResult != null) appendLine("[STATUS] Expression entered. Read the observed result. Do not press keys again.")
            if (keypad) {
                appendLine("[visibleKeys] ${org.json.JSONArray(visibleKeys)}")
                candidate?.let {
                    appendLine("[KEYPAD_ACTION] keys ${JSONObject.quote(it)}")
                }
            }
            append(actual)
        }
        AppLogger.d("PhoneAgent", "main_observation: source=$source visual=$visual nodes=${page?.nodes?.size} shown=${summary?.shown?.size} budget=$remaining")
        val device = driver
        val attempts = mutableListOf<String>()
        fun mark(label: String) {
            if (remaining <= 0) throw PhoneUiException("操作预算已用完。")
            performance.markInput()
            performance.actions++
            attempts += label
        }
        var accepted = 0
        var firstTap = 0L
        var tapSpanMs = 0L
        var singleOnly = false
        var grouped = false
        fun acceptedTap() {
            val now = System.nanoTime()
            if (accepted++ == 0) firstTap = now
            tapSpanMs = (now - firstTap) / 1_000_000
            performance.acceptedTaps++
        }
        val nodes = if (controls == null || page == null || device == null) null else PhoneLiveNodes(device, page, goal,
            controls = controls, onTapAccepted = ::acceptedTap,
            explicitGroup = candidate,
            scroll = { bounds, down, guard ->
                guard()
                handler.scrollMain(bounds.listGesture(down), source == PhoneMainSource.ACCESSIBILITY)
            }, onInput = { mark(it) })
        var terminal: PhoneLiveCommand.Control? = null
        var note = ""
        var verified = false
        var kind = "none"
        val turn = PhoneLiveTurn(remaining, observation = controls?.page?.revision, controls = controls)
        status(PhoneAgentUiStatus.Planning)
        performance.modelCalls++
        val modelStart = System.nanoTime()
        try {
            turn.collectModel(
                request = { request(listOf("system" to prompt, "user" to input)) },
                revoked = revoked,
                onDrained = { guard ->
                    if (turn.waitAfterTap) {
                        // 等待是显式的观察边界，既不能沿用等待前的缓存，也不能把首键扩展成整串。
                        cached = null
                        nodes?.stopAtWait()
                        status(PhoneAgentUiStatus.Waiting)
                        delay(450)
                        performance.conditionWaitMs += 450
                        guard()
                    }
                    if (nodes != null && !singleOnly && kind in setOf("tap", "keys")) {
                        val drainStart = System.nanoTime()
                        try {
                            nodes.finishTaps(guard)
                        } finally {
                            grouped = nodes.completedExplicitGroup
                            val elapsed = (System.nanoTime() - drainStart) / 1_000_000
                            performance.executionMs += elapsed
                            performance.liveDispatchMs += elapsed
                        }
                        cached = nodes.after
                        verified = cached?.sameVisiblePage(nodes.origin) == false
                        val sequence = nodes.calculatorSequence
                        if (sequence.isNotEmpty()) {
                            enteredKeys.append(sequence)
                            if (sequence.endsWith('=')) {
                                expressionResult = cached?.calculatorReadout()
                                calculatorInput = requestedExpression(enteredKeys.toString(), goal)
                            }
                        }
                    }
                },
                onModelEnd = {
                    val elapsed = (System.nanoTime() - modelStart) / 1_000_000
                    performance.modelMs += elapsed
                    if (visual) {
                        performance.imageModelCalls++
                        performance.imageModelMs += elapsed
                    } else {
                        performance.nodeModelCalls++
                        performance.nodeModelMs += elapsed
                    }
                },
            ) { cmd, guard ->
                val begin = System.nanoTime()
                try {
                    guard()
                    val sent = when (cmd) {
                        is PhoneLiveCommand.Control -> cmd.verb
                        is PhoneLiveCommand.Open -> "open"
                        is PhoneLiveCommand.Keys -> "keys"
                        is PhoneLiveCommand.Scroll -> "scroll"
                        is PhoneLiveCommand.Node -> if (cmd.text == null) "tap" else "type"
                        is PhoneLiveCommand.Point -> "point"
                        is PhoneLiveCommand.Swipe -> "swipe"
                    }
                    kind = sent
                    if (cmd is PhoneLiveCommand.Control && sent in setOf("done", "help")) {
                        terminal = cmd
                        return@collectModel
                    }
                    if (expressionResult != null && (cmd is PhoneLiveCommand.Keys ||
                        cmd is PhoneLiveCommand.Node && controls?.shown(cmd.ref)?.keySymbol() != null)) {
                        throw PhoneUiException("Expression already entered. Verify the readout; do not repeat input.")
                    }
                    if (singleOnly) throw PhoneUiException("Single action ended this turn")
                    checkBackend()
                    guard()
                    status(when (sent) {
                        "scroll", "swipe" -> PhoneAgentUiStatus.Swiping
                        "type" -> PhoneAgentUiStatus.Typing
                        "wait" -> PhoneAgentUiStatus.Waiting
                        "home" -> PhoneAgentUiStatus.Home
                        "back" -> PhoneAgentUiStatus.Back
                        "launch" -> PhoneAgentUiStatus.EnteringApp
                        else -> PhoneAgentUiStatus.Tapping
                    })
                    when (cmd) {
                        is PhoneLiveCommand.Node -> {
                            if (nodes == null || page == null || summary == null || device == null || cmd.text != null && !canType) {
                                throw PhoneUiException("Node input is not available")
                            }
                            if (nodes.streamable(cmd)) {
                                nodes.dispatch(cmd, guard)
                                return@collectModel
                            }
                            singleOnly = true
                            val result = PhoneNodeActionExecutor(device).execute(cmd, page, summary.shown.associateBy { it.ref }, goal, remaining, guard) {
                                mark("$sent ref=${cmd.ref}")
                            }
                            if (cmd.text == null && result.lastActionAccepted) acceptedTap()
                            cached = result.snapshot
                            performance.conditionWaitMs += result.conditionWaitMs
                            if (!result.success) throw PhoneUiException(result.message)
                            note = result.message
                            verified = result.verifiedActions > 0
                        }
                        is PhoneLiveCommand.Open, is PhoneLiveCommand.Keys, is PhoneLiveCommand.Scroll -> {
                            if (nodes == null) throw PhoneUiException("No node observation")
                            nodes.dispatch(cmd, guard)
                            cached = nodes.after
                            verified = true
                        }
                        is PhoneLiveCommand.Control -> when (sent) {
                            "launch" -> {
                                if (!canLaunch || !goal.contains(cmd.argument, ignoreCase = true)) throw PhoneUiException("App not specified or already active")
                                val app = handler.resolveMainTarget(cmd.argument) ?: throw PhoneUiException("未能唯一匹配可启动的目标应用。")
                                guard()
                                start(app)
                                verified = true
                            }
                            "wait" -> { delay(450); performance.conditionWaitMs += 450 }
                            "back", "home" -> {
                                mark(sent)
                                val result = handler.mainAction(if (sent == "back") "Back" else "Home")
                                if (!result.success) throw PhoneUiException("Navigation unconfirmed")
                                if (sent == "home") launch.leftApp()
                            }
                            else -> throw PhoneUiException("Unsupported command")
                        }
                        is PhoneLiveCommand.Point, is PhoneLiveCommand.Swipe -> {
                            if (!visual) throw PhoneUiException("No current image")
                            mark(sent)
                            val result = when (cmd) {
                                is PhoneLiveCommand.Point -> handler.mainAction("Tap", mapOf("element" to cmd.position))
                                is PhoneLiveCommand.Swipe -> handler.mainAction("Swipe", mapOf("start" to cmd.start, "end" to cmd.end))
                                else -> error("Invalid gesture")
                            }
                            if (!result.success) throw PhoneUiException("Gesture unconfirmed")
                        }
                    }
                } finally {
                    val elapsed = (System.nanoTime() - begin) / 1_000_000
                    performance.executionMs += elapsed
                    performance.liveDispatchMs += elapsed
                }
            }
        } finally {
            if (attempts.isNotEmpty()) performance.liveBatches++
            performance.longestBatch = maxOf(performance.longestBatch, attempts.size)
            if (turn.formatError) performance.formatErrors++
            if (turn.stopped != null) performance.liveInterruptions++
            if (accepted > performance.longestTapBatch) {
                performance.longestTapBatch = accepted
                performance.longestTapBatchMs = tapSpanMs
            }
            AppLogger.d("PhoneAgent", "main_turn: backend=${performance.mainBackend} request=${performance.modelCalls} " +
                "kind=$kind explicit_group=$grouped inputs=${attempts.size} accepted_taps=$accepted tap_span_ms=$tapSpanMs " +
                "node_reads=${performance.nodeReads - readsBefore} screenshot_attempts=${performance.screenshotAttempts - shotsBefore} " +
                "visible_keys=${visibleKeys.size} format_error=${turn.formatError} stopped=${turn.stopped != null} " +
                "stop_reason=${turn.stopped?.take(120)}")
        }
        checkpoint()
        val problem = turn.stopped
        if (problem == null) terminal?.let { result ->
            if (result.verb == "help") return StepResult(false, true, null, null, result.argument)
            if ((candidate != null || needsCalculatorInput(goal) || expressionResult != null) && !calculatorInput) {
                return StepResult(false, true, null, null, "未确认已按要求输入完整算式，不能报告计算成功。")
            }
            val readings = expressionResult ?: if (!visual && needsCalculatorInput(goal)) page?.calculatorReadout() else null
            if (readings != null && (page == null || !confirmsReadout(readings, page.calculatorReadout(), result.argument))) {
                return StepResult(false, true, null, null, "未能核实计算器的实际读数。")
            }
            return StepResult(true, true, null, null, result.argument)
        }
        if (attempts.isNotEmpty()) {
            if (kind == "point" || kind == "type" && verified) calculatorInput = true
            recent.addLast("$kind: ${attempts.joinToString(",").take(160)}")
            if (recent.size > 6) recent.removeFirst()
        }
        if (problem != null && nodes?.navigationChanged == true && accepted > 0 && !turn.formatError) {
            cached = null
            failures = 0
            feedback = "Page changed after a confirmed tap. Old queue discarded. Observe the new page; do not replay previous input."
            return StepResult(true, false, null, null, feedback)
        }
        if (problem != null && (attempts.isNotEmpty() || kind == "launch")) {
            val reason = if (kind == "launch") "启动未确认，未重试。" else "已尝试 ${attempts.size} 次输入，状态未确认，未重放。"
            return StepResult(false, true, null, null, reason + problem)
        }
        if (problem != null || kind == "wait" || kind in setOf("tap", "type") && !verified) failures++ else failures = 0
        if (problem != null && !english && turn.formatError && failures >= 2) {
            return StepResult(false, true, null, null, "控制器连续返回不支持的指令，本轮没有发送输入。")
        }
        if (failures >= (if (turn.formatError) 2 else 3)) {
            return StepResult(false, true, null, null, problem ?: "未观察到可验证的进展。")
        }
        requireVisual = images && !visual && problem != null && !turn.formatError && expressionResult == null
        feedback = problem ?: note.ifEmpty { "Check actual outcome. Do not repeat previous inputs." }
        return StepResult(problem == null, false, null, null, feedback)
    }
}
