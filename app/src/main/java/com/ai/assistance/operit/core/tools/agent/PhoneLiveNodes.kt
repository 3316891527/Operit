package com.ai.assistance.operit.core.tools.agent

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** 对应 freefall.ts 的 turn、nextPage 和画面监测。一个观察只授权一条顺序派发队列。 */
internal class PhoneLiveNodes(
    private val driver: PhoneUiDriver,
    private val origin: PhoneUiSnapshot,
    private val goal: String,
    private val executor: PhoneNodeActionExecutor,
    private val frame: PhoneSurface?,
    private val sample: suspend () -> PhoneFrame,
    private val confirmEnter: suspend () -> Boolean,
    private val corrected: Boolean = false,
    private val earlier: PhoneFrame? = null,
    private val watchTree: Boolean = true,
) {
    private val initial = PhoneControls(origin)
    private val monitor = Mutex()
    private var semantic = false
    private var route: PhoneUiSnapshot? = null
    private var witness: PhoneFrame? = null
    private var focusedByTap: PhoneUiNode? = null
    private var needsFreshScene = false
    var watches = 0
        private set
    var motionChecks = 0
        private set
    var localChecks = 0
        private set
    private var stage = "dispatch"
    val visibleKeys: List<String> get() = if (frame != null) initial.visibleKeys else emptyList()
    private fun stale(reason: PhoneStaleReason): Nothing = throw PhonePlanChanged(reason, stage)

    private suspend fun fresh(guard: suspend () -> Unit): PhoneUiSnapshot {
        guard()
        val current = driver.read()
        guard()
        if (current.packageName != origin.packageName) stale(PhoneStaleReason.PACKAGE)
        if (current.screenBounds != origin.screenBounds) stale(PhoneStaleReason.SIZE)
        if (current.hasStartupBlocker()) stale(PhoneStaleReason.BLOCKER)
        for (node in current.nodes) if (current.isVisible(node)) {
            if (node.password) stale(PhoneStaleReason.PASSWORD)
            if (node.packageName != origin.packageName) stale(PhoneStaleReason.FOREIGN)
        }
        return current
    }

    private fun scene(page: PhoneUiSnapshot, point: Pair<Int, Int>? = null): PhoneControls {
        if (!origin.sameWindow(page)) stale(PhoneStaleReason.WINDOW)
        val live = PhoneControls(page)
        if (!origin.sameVisiblePage(page) && (frame == null || !initial.sameScene(live, point))) stale(origin.difference(page))
        return live
    }

    // 每轮最多一次预采样，不在模型等待期间反复截全屏。动作开始后由队列逐个复核，
    // 不让异步截图抢占批量派发。无障碍仍可低频检查窗口，Shell 不反复执行节点转储。
    suspend fun watch() {
        val base = frame?.sample ?: return
        if (!monitor.tryLock()) return
        try {
            if (executor.attempts != 0 || route != null) return
            stage = "watch"
            if (witness == null) {
                val live = sample()
                watches++
                scene(fresh { checkPhoneInput() })
                checkLayout(base, live)
                witness = live
            } else if (watchTree) scene(fresh { checkPhoneInput() })
        } finally {
            stage = "dispatch"
            monitor.unlock()
        }
    }

    private fun checkLayout(base: PhoneFrame, live: PhoneFrame) {
        if (base.width != live.width || base.height != live.height || base.luma.size != live.luma.size) {
            stale(PhoneStaleReason.SIZE)
        }
        if (base.changed(live) && !base.sharesLayout(live)) stale(PhoneStaleReason.LAYOUT)
    }

    /** 手势坐标不能仅凭同一棵节点树继续。显式控件还须在两棵树上独立解析并检查目标中心。 */
    private fun verifyPatch(base: PhoneFrame, live: PhoneFrame, x: Int, y: Int, coordinate: Boolean, moving: Boolean) {
        val old = base.targets
        val now = live.targets
        if (old == null && now == null && !moving) return
        localChecks++
        if (old == null || now == null || !old.matches(now, base, x, y, coordinate, moving)) {
            stale(PhoneStaleReason.LOCAL_PIXELS)
        }
    }

    // 大范围变化至少要有三帧佐证。优先使用本轮已有的观测，证据不足时只补一个样本。
    private suspend fun motionPair(
        base: PhoneFrame, early: PhoneFrame?, live: PhoneFrame, guard: suspend () -> Unit,
    ): Pair<PhoneFrame, PhoneFrame> {
        if (early != null && base.changed(early)) {
            if (!base.hasOngoingMotion(early, live)) stale(PhoneStaleReason.TRANSITION)
            return early to live
        }
        if (earlier != null && earlier.hasOngoingMotion(base, live)) return earlier to live
        guard()
        val last = sample()
        guard()
        checkLayout(base, last)
        if (!base.hasOngoingMotion(live, last)) stale(PhoneStaleReason.TRANSITION)
        return live to last
    }

    private fun afterFocus(page: PhoneUiSnapshot, focused: PhoneUiNode): PhoneControls {
        // 只接续刚刚点中的同一输入框，允许它取得焦点，不允许换内容或转移焦点。
        if (!origin.sameWindow(page)) stale(PhoneStaleReason.WINDOW)
        val controls = PhoneControls(page)
        val active = controls.input()
        if (!sameTarget(focused, active) || focused.ref != active.ref) stale(PhoneStaleReason.TARGET)
        val expected = origin.copy(nodes = origin.nodes.mapIndexed { i, n ->
            if (i + 1 == focused.ref) n.copy(focused = true) else n
        })
        if (!expected.sameVisiblePage(page)) stale(expected.difference(page))
        return controls
    }

    private suspend fun current(
        action: PhoneLiveCommand, guard: suspend () -> Unit, target: PhoneUiNode? = null,
    ): PhoneControls {
        if (needsFreshScene) stale(PhoneStaleReason.TRANSITION)
        val selector = action is PhoneLiveCommand.Keys || action is PhoneLiveCommand.Click
        if (semantic && selector) {
            val page = fresh(guard)
            val live = PhoneControls(page)
            if (!origin.sameWindow(page)) stale(PhoneStaleReason.WINDOW)
            if (!origin.sameVisiblePage(page) && !initial.stableControls(live)) stale(origin.difference(page))
            return live
        }
        val surface = frame ?: return scene(fresh(guard))
        val base = surface.sample
        val first = executor.attempts == 0
        val point = (action as? PhoneLiveCommand.Point)?.let(surface::point)
        val drag = (action as? PhoneLiveCommand.Drag)?.let { surface.point(it.from) to surface.point(it.to) }
        val back = action == PhoneLiveCommand.Control("press", "BACK")
        val focused = focusedByTap?.takeIf { action is PhoneLiveCommand.Control && action.verb == "type" }
        val allowMotion = first && (selector || point != null || drag != null || back || action is PhoneLiveCommand.Open)
        val early = witness.takeIf { first }
        guard()
        var live = sample()
        guard()
        checkLayout(base, live)
        var middle = early
        val moving = base.changed(live) || early != null && base.changed(early)
        if (moving) {
            if (!allowMotion) stale(PhoneStaleReason.TRANSITION)
            if (point != null) {
                if (!initial.coversPoint(point.first, point.second)) stale(PhoneStaleReason.TARGET)
            } else if (!initial.hasAnchor()) stale(PhoneStaleReason.TRANSITION)
            if (drag != null && initial.scrollTarget(drag.first, drag.second) == null) stale(PhoneStaleReason.TARGET)
            val large = base.changed(live, .12) || early != null && base.changed(early, .12)
            if (large || drag != null || point != null) {
                val pair = motionPair(base, early, live, guard)
                middle = pair.first
                live = pair.second
                // 翻页后可能仍保留同一排按钮。显式分组和指定菜单路径有独立逐项校验。
                needsFreshScene = action !is PhoneLiveCommand.Keys && action !is PhoneLiveCommand.Open
            }
            motionChecks++
        }
        val page = fresh(guard)
        val controls = when {
            focused != null -> afterFocus(page, focused)
            allowMotion -> scene(page, point)
            !origin.sameVisiblePage(page) -> stale(origin.difference(page))
            else -> PhoneControls(page)
        }
        if (moving && drag != null) {
            val scroller = controls.scrollTarget(drag.first, drag.second)
            if (scroller == null || initial.scrollTarget(drag.first, drag.second) != scroller) stale(PhoneStaleReason.TARGET)
        }
        if (point != null) {
            if (moving && !controls.coversPoint(point.first, point.second)) stale(PhoneStaleReason.TARGET)
            initial.checkPoint(point.first, point.second)
            controls.checkPoint(point.first, point.second)
            verifyPatch(base, live, point.first, point.second, true, moving)
            if (middle != null) verifyPatch(base, middle, point.first, point.second, true, moving)
        } else if (moving && target != null) {
            val bounds = requireNotNull(target.bounds)
            verifyPatch(base, live, bounds.centerX, bounds.centerY, false, true)
            if (middle != null) verifyPatch(base, middle, bounds.centerX, bounds.centerY, false, true)
        }
        witness = null
        return controls
    }
    private suspend fun nextPage(previous: PhoneUiSnapshot, guard: suspend () -> Unit): PhoneUiSnapshot {
        var candidate: PhoneUiSnapshot? = null
        repeat(10) {
            delay(48)
            val page = fresh(guard)
            if (candidate?.sameVisiblePage(page) == true) return page
            candidate = page.takeUnless { previous.sameVisiblePage(it) }
        }
        stale(PhoneStaleReason.ROUTE)
    }
    private suspend fun navigate(label: String, guard: suspend () -> Unit) {
        if (corrected || !goal.contains(label) || sensitivePhoneAction.containsMatchIn(label)) {
            throw PhoneUiException("连续导航必须是任务明确给出的非敏感菜单路径")
        }
        val previous = route
        stage = "route"
        val page = if (previous == null) {
            val target = initial.menu(label)
            val current = current(PhoneLiveCommand.Open(label), guard, target)
            if (!sameTarget(target, current.menu(label))) stale(PhoneStaleReason.TARGET)
            current.page
        } else {
            val expected = nextPage(previous, guard)
            val current = fresh(guard)
            if (!expected.sameVisiblePage(current) || PhoneControls(previous).hasLabel(label)) stale(PhoneStaleReason.ROUTE)
            current
        }
        val node = PhoneControls(page).menu(label)
        route = page
        executor.tap(node, "open " + JSONObject.quote(label), guard)
    }

    suspend fun dispatch(action: PhoneLiveCommand, guard: suspend () -> Unit) {
        if (action is PhoneLiveCommand.Keys) {
            guard()
            // 只展开模型明确给出的分组，第一键之前验证整组；每键前重新检查实际目标和面板。
            val planned = action.keys.map(initial::key)
            for ((index, key) in action.keys.withIndex()) monitor.withLock {
                stage = "keys"
                val live = current(action, guard, planned[index])
                if (index == 0) action.keys.forEachIndexed { i, symbol ->
                    if (!sameTarget(planned[i], live.key(symbol))) stale(PhoneStaleReason.TARGET)
                }
                val target = live.key(key)
                if (!sameTarget(planned[index], target)) stale(PhoneStaleReason.TARGET)
                semantic = true
                executor.tap(target, "click " + JSONObject.quote(target.text), guard)
            }
            return
        }
        monitor.withLock {
            guard()
            stage = "dispatch"
            when (action) {
                is PhoneLiveCommand.Open -> navigate(action.label, guard)
                is PhoneLiveCommand.Click -> {
                    val planned = initial.resolve(action, semantic)
                    val live = current(action, guard, planned)
                    val node = live.resolve(action, semantic)
                    if (!sameTarget(planned, node)) stale(PhoneStaleReason.TARGET)
                    focusedByTap = node.takeIf { it.editable }
                    val field = if (action.field.isEmpty()) "" else " ${action.field}"
                    semantic = true
                    executor.tap(node, "click$field " + JSONObject.quote(action.value), guard)
                }
                is PhoneLiveCommand.Point, is PhoneLiveCommand.Drag -> {
                    val live = current(action, guard)
                    focusedByTap = null
                    semantic = false
                    executor.coordinates(action, requireNotNull(frame), live, guard)
                }
                is PhoneLiveCommand.Control -> {
                    // 当前队列在确认期间不派发输入。确认不能跨窗口复用，返回后重新核对画面与焦点。
                    if (action.verb == "press" && action.argument == "ENTER") {
                        if (!confirmEnter()) throw PhoneUiException("未确认回车，已停止")
                        guard()
                    }
                    val live = current(action, guard)
                    focusedByTap = null
                    semantic = false
                    executor.control(action, live, guard)
                }
                else -> throw PhoneUiException("当前主屏不支持该动作")
            }
        }
    }

    private fun sameTarget(old: PhoneUiNode, live: PhoneUiNode) = old.bounds == live.bounds &&
        old.sameTargetAs(live.copy(focused = old.focused))
}
