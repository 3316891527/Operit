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
) {
    private val initial = PhoneControls(origin)
    private val monitor = Mutex()
    private var reference = frame?.sample
    @Volatile private var semantic = false
    @Volatile private var route: PhoneUiSnapshot? = null
    @Volatile private var visualChange = false
    val visibleKeys: List<String> get() = if (frame != null) initial.visibleKeys else emptyList()

    private fun stale(): Nothing = throw PhonePlanChanged("页面已变化，丢弃旧队列")

    private suspend fun fresh(guard: suspend () -> Unit): PhoneUiSnapshot {
        guard()
        val current = driver.read()
        guard()
        if (current.packageName != origin.packageName || current.screenBounds != origin.screenBounds ||
            current.hasStartupBlocker() || current.nodes.any { current.isVisible(it) &&
                (it.password || it.packageName != origin.packageName) }) stale()
        return current
    }

    // 监测与动作边界共用一把锁；采样不能和下一次输入竞态，也不能积压截图。
    suspend fun watch() {
        if (route == null && monitor.tryLock()) {
            try { checkFrame() } finally { monitor.unlock() }
        }
    }
    private suspend fun checkFrame() {
        val base = reference ?: return
        if (route != null) return
        val live = sample()
        if (!base.changed(live)) return
        if (!semantic || base.changed(live, .12)) stale()
        val current = driver.read()
        if (!initial.stableControls(PhoneControls(current))) stale()
        visualChange = true
        reference = live
    }

    private suspend fun current(selector: Boolean, guard: suspend () -> Unit): PhoneControls {
        val continuation = semantic && selector
        if (!continuation) checkFrame()
        val page = fresh(guard)
        val live = PhoneControls(page)
        if (continuation) {
            if (!origin.sameVisiblePage(page) && !initial.stableControls(live)) stale()
        } else if (visualChange || !origin.sameVisiblePage(page)) stale()
        return live
    }

    private suspend fun nextPage(previous: PhoneUiSnapshot, guard: suspend () -> Unit): PhoneUiSnapshot {
        var candidate: PhoneUiSnapshot? = null
        repeat(10) {
            delay(48)
            val page = fresh(guard)
            if (candidate?.sameVisiblePage(page) == true) return page
            candidate = page.takeUnless { previous.sameVisiblePage(it) }
        }
        stale()
    }
    private suspend fun navigate(label: String, guard: suspend () -> Unit) {
        if (corrected || !goal.contains(label) || sensitivePhoneAction.containsMatchIn(label)) {
            throw PhoneUiException("连续导航必须是任务明确给出的非敏感菜单路径")
        }
        val previous = route
        val expected = if (previous == null) origin else nextPage(previous, guard)
        if (previous == null) checkFrame()
        val page = fresh(guard)
        if (!expected.sameVisiblePage(page) || previous != null && PhoneControls(previous).hasLabel(label)) stale()
        val node = PhoneControls(page).menu(label)
        route = page
        executor.tap(node, "open " + JSONObject.quote(label), guard)
    }

    suspend fun dispatch(action: PhoneLiveCommand, guard: suspend () -> Unit) {
        if (action is PhoneLiveCommand.Keys) {
            // 只展开模型明确给出的分组，第一键之前验证整组；每键前重新检查实际目标和面板。
            var planned: List<PhoneUiNode> = emptyList()
            for ((index, key) in action.keys.withIndex()) monitor.withLock {
                val live = current(true, guard)
                if (index == 0) planned = action.keys.map(live::key)
                val target = live.key(key)
                if (!sameTarget(planned[index], target)) stale()
                semantic = true
                executor.tap(target, "click " + JSONObject.quote(target.text), guard)
            }
            return
        }
        monitor.withLock {
            guard()
            when (action) {
                is PhoneLiveCommand.Open -> navigate(action.label, guard)
                is PhoneLiveCommand.Click -> {
                    val live = current(true, guard)
                    val node = live.resolve(action, semantic)
                    if (!sameTarget(initial.resolve(action, semantic), node)) stale()
                    val field = if (action.field.isEmpty()) "" else " ${action.field}"
                    semantic = true
                    executor.tap(node, "click$field " + JSONObject.quote(action.value), guard)
                }
                is PhoneLiveCommand.Point, is PhoneLiveCommand.Drag -> {
                    val live = current(false, guard)
                    semantic = false
                    executor.coordinates(action, requireNotNull(frame), live, guard)
                }
                is PhoneLiveCommand.Control -> {
                    // 当前队列在确认期间不派发输入。确认不能跨窗口复用，返回后重新核对画面与焦点。
                    if (action.verb == "press" && action.argument == "ENTER") {
                        if (!confirmEnter()) throw PhoneUiException("未确认回车，已停止")
                        guard()
                    }
                    val live = current(false, guard)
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
