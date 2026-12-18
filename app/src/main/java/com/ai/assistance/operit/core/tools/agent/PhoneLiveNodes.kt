package com.ai.assistance.operit.core.tools.agent

import kotlinx.coroutines.delay

/** 每轮只绑定一次原始观察；跨页只重新解析任务明确给出的菜单名，绝不沿用旧坐标。 */
internal class PhoneLiveNodes(
    private val driver: PhoneUiDriver,
    val origin: PhoneUiSnapshot,
    private val task: String,
    private val scroll: (suspend (PhoneBounds, Boolean, suspend () -> Unit) -> Boolean)? = null,
    private val controls: PhoneControls = origin.summary(task).let { PhoneControls(origin, it.candidates, it.shown) },
    private val onTapAccepted: () -> Unit = {},
    private val explicitGroup: String? = null,
    private val onInput: (String) -> Unit,
) {
    var after: PhoneUiSnapshot? = null
        private set
    private var expected = origin
    private var preceding: PhoneUiSnapshot? = null
    private var offset = 0
    private fun checkPage(page: PhoneUiSnapshot) {
        if (page.packageName != origin.packageName || page.screenBounds != origin.screenBounds ||
            page.nodes.any { page.isVisible(it) && (it.packageName != origin.packageName || it.password ||
                it.editable && it.focused || it.className.endsWith("Dialog")) } || page.hasStartupBlocker()) {
            throw PhoneUiException("Window, focus or startup state changed")
        }
    }
    private suspend fun fresh(guard: suspend () -> Unit): PhoneUiSnapshot {
        guard()
        val page = driver.read()
        guard()
        checkPage(page)
        return page
    }
    private var streamed = 0
    private var plannedGroup: List<PhoneUiNode>? = null
    var navigationChanged = false
        private set
    var completedExplicitGroup = false
        private set
    private val entered = StringBuilder()
    private var beforeLast = origin
    private val originalReadout by lazy { origin.calculatorReadout() }
    val calculatorSequence get() = entered.toString()

    // 单独的输入框、开关、敏感动作仍由单步执行器核实，不能成为连续点击的下一步。
    fun streamable(command: PhoneLiveCommand.Node): Boolean {
        if (streamed > 0) return true
        if (command.text != null) return false
        val node = controls.shown(command.ref)
        return controls.batchCandidate(node) && origin.nodes.none { origin.isVisible(it) && it.editable && it.focused }
    }

    private suspend fun tap(node: PhoneUiNode, label: String, guard: suspend () -> Unit) {
        guard()
        onInput(label)
        if (!driver.tap(node)) throw PhoneUiException("Tap unconfirmed; inspect before retrying")
        onTapAccepted()
    }
    private fun preflight(keys: String, current: PhoneControls): List<PhoneUiNode> {
        if ("=" !in current.visibleKeys || !current.page.sameVisiblePage(origin)) {
            throw PhoneUiException("Calculator changed during planning")
        }
        return keys.map { symbol ->
            val target = controls.key(symbol)
            if (current.key(symbol) != controls.checkedTap(target, current)) {
                throw PhoneUiException("Key changed during preflight")
            }
            target
        }
    }

    private suspend fun streamTap(target: PhoneUiNode, current: PhoneControls, guard: suspend () -> Unit) {
        val live = controls.checkedTap(target, current)
        if (streamed == 0 && !current.page.sameVisiblePage(origin)) throw PhoneUiException("Page changed during planning")
        beforeLast = current.page
        val key = live.keySymbol()
        if (entered.endsWith("=")) throw PhoneUiException("Observe the result before further input")
        if (key != null && controls.isKeypad) {
            entered.append(key)
        }
        tap(live, "tap ref=${target.ref}", guard)
        streamed++
        // 随包无障碍服务的短按手势为 50ms。受理不是完成，不能让下一次派发取消尚未结束的手势。
        delay(60)
        guard()
    }

    fun stopAtWait() {
        plannedGroup = null
    }

    /** 队列排空后才取最终读数；中途只检查下一键所在的面板，不要求每按一下显示区就同步刷新。 */
    suspend fun finishTaps(guard: suspend () -> Unit) {
        if (streamed == 0 || after != null) return
        // 只在正常收流、整轮确实仅一条正确首键时消费任务本身写明的剩余按键。
        // 多行输出按原顺序执行，不拼接、不重复首键；失败、回滚和接管不会进入收尾。
        val plan = plannedGroup
        if (streamed == 1 && plan != null) {
            for (i in 1 until plan.size) {
                var live = PhoneControls(fresh(guard))
                if (i == 1) {
                    // 只有首键单独完成后才需要这份证据。显示区异步刷新时只等读数，不再派发首键。
                    for (attempt in 0..2) {
                        controls.checkedTap(plan[i], live)
                        val values = live.page.calculatorReadout()
                        if (values != originalReadout && values.singleOrNull() == entered.toString()) break
                        if (values != originalReadout || attempt == 2) {
                            throw PhoneUiException("First key not observed; remaining keys discarded")
                        }
                        delay(60)
                        live = PhoneControls(fresh(guard))
                    }
                }
                streamTap(plan[i], live, guard)
            }
            completedExplicitGroup = true
        }
        val equals = entered.endsWith("=")
        for (attempt in 0..3) {
            guard()
            val result = driver.read()
            guard()
            if (equals) {
                checkPage(result)
                controls.requireKeypad(PhoneControls(result))
                val values = result.calculatorReadout()
                if (values.any(::numericReadout) && values != beforeLast.calculatorReadout()) {
                    after = result
                    return
                }
                if (attempt == 3) throw PhoneUiException("No confirmed calculator readout; do not repeat input")
                delay(85)
            } else {
                if (attempt == 0 && entered.isEmpty() && result.sameVisiblePage(beforeLast)) {
                    delay(225)
                    continue
                }
                after = result
                return
            }
        }
    }

    suspend fun dispatch(action: PhoneLiveCommand, guard: suspend () -> Unit) {
        checkPage(origin)
        when (action) {
            is PhoneLiveCommand.Node -> {
                if (action.text != null || action.screen != origin.revision) throw PhoneUiException("Wrong observation or input type")
                val current = PhoneControls(fresh(guard))
                // 已受理的普通导航允许回到观察；按键、跨应用、弹窗和未确认输入不能据此自动续跑。
                if (streamed > 0 && entered.isEmpty() && !controls.stableControls(current)) {
                    navigationChanged = true
                    throw PhoneUiException("Page changed after navigation; discard the old queue and observe the new page")
                }
                val target = controls.shown(action.ref)
                if (streamed == 0 && explicitGroup != null && target.keySymbol() != null) {
                    if (target != controls.key(explicitGroup.first())) throw PhoneUiException("Unexpected first key")
                    plannedGroup = preflight(explicitGroup, current)
                }
                if (plannedGroup != null && plannedGroup?.getOrNull(streamed) != target) {
                    throw PhoneUiException("Key does not match the requested expression")
                }
                streamTap(target, current, guard)
            }
            is PhoneLiveCommand.Open -> {
                val index = task.indexOf(action.label, offset, ignoreCase = true)
                if (action.screen != origin.revision || index < 0 || action.label.isBlank() ||
                    sensitivePhoneAction.containsMatchIn(action.label)) throw PhoneUiException("Only explicit menu paths are allowed")
                val current = fresh(guard)
                if (!current.sameVisiblePage(expected)) throw PhoneUiException("Menu changed during planning")
                if (preceding?.let(PhoneUiSummary::candidates)?.any {
                    it.modelLabel == action.label || it.text == action.label || it.description == action.label
                } == true) throw PhoneUiException("Next target was already on the previous page")
                preceding = current
                val target = if (current.sameVisiblePage(origin)) controls.menu(action.label)
                    else PhoneControls(current).menu(action.label)
                offset = index + action.label.length
                tap(target, action.label, guard)
                // 连续两次读到同一个新页面才允许使用下一条指令。
                var previous: PhoneUiSnapshot? = null
                repeat(12) {
                    delay(if (it < 4) 60L else 145L)
                    val next = fresh(guard)
                    if (!next.sameControls(current) && next.nodes.any { it.clickable && next.isVisible(it) }) {
                        if (previous?.sameVisiblePage(next) == true) {
                            after = next
                            expected = next
                            return
                        }
                        previous = next
                    } else previous = null
                }
                throw PhoneUiException("No stable new menu observed")
            }
            is PhoneLiveCommand.Keys -> {
                val keys = action.keys
                if (action.screen != origin.revision || !requestedExpression(keys, task) ||
                    (explicitGroup != null && keys.map(::canonicalKey).joinToString("") != explicitGroup)) {
                    throw PhoneUiException("Expected a complete, explicit calculator expression")
                }
                // 与原版的 group 检查一致：值域由本页决定，不要求无关的数字键、加号或空白显示区。
                var current = PhoneControls(fresh(guard))
                val planned = preflight(keys, current)
                for ((i, target) in planned.withIndex()) {
                    if (i > 0) current = PhoneControls(fresh(guard))
                    streamTap(target, current, guard)
                }
                finishTaps(guard)
            }
            is PhoneLiveCommand.Scroll -> {
                val scrollList = scroll ?: throw PhoneUiException("Node scrolling unavailable")
                val node = controls.shown(action.ref)
                val current = fresh(guard)
                if (action.screen != origin.revision || !node.scrollable || !node.enabled ||
                    !current.sameVisiblePage(origin)) throw PhoneUiException("List changed or unavailable")
                val rect = node.bounds ?: throw PhoneUiException("No list bounds")
                val source = current.nodes[action.ref - 1]
                if (!rect.isUsable || node.editable || node.password || current.nodes.any {
                    it.scrollable && it !== source && current.isVisible(it) && it.bounds?.intersect(rect) != null
                }) throw PhoneUiException("Overlapping or unsafe list bounds")
                if (rect.bottom - rect.top < 120 || rect.right - rect.left < 48) throw PhoneUiException("List too small")
                guard()
                onInput(if (action.down) "scroll down" else "scroll up")
                if (!scrollList(rect, action.down, guard)) throw PhoneUiException("Scroll unconfirmed; inspect the result")
                delay(250)
                after = fresh(guard)
                if (requireNotNull(after).sameVisiblePage(current)) throw PhoneUiException("No visible scroll change; inspect before any repeat")
            }
            else -> throw PhoneUiException("Not a node batch")
        }
    }
}

/** 下翻内容时手指向上移动，起点、终点都限制在可见区域的中间一半。 */
internal data class PhoneListGesture(val x: Int, val startY: Int, val endY: Int)

internal fun PhoneBounds.listGesture(down: Boolean): PhoneListGesture {
    val delta = (bottom - top) / 4 * if (down) 1 else -1
    return PhoneListGesture(centerX, centerY + delta, centerY - delta)
}

internal fun PhoneUiSnapshot.sameVisiblePage(other: PhoneUiSnapshot): Boolean =
    sameWindow(other) && nodes == other.nodes

internal fun PhoneUiSnapshot.sameControls(other: PhoneUiSnapshot): Boolean {
    fun controls(page: PhoneUiSnapshot) = page.nodes.filter {
        page.isVisible(it) && (it.clickable || it.editable || it.scrollable || it.password)
    }
    return sameWindow(other) && controls(this) == controls(other)
}

/** 只接受完整键名或明确的按键资源名；不能从算式、广告文案或任意数字后缀推测目标。 */
private val digitKeyId = Regex("""(?:digit|btn|key|button|num|number)_?([0-9])""")
private fun keyLabel(raw: String): String? {
    val label = raw.trim().lowercase().removeSuffix("按钮").removeSuffix("键").trim()
    return when (label) {
        "乘", "乘以", "乘号", "×", "*", "＊", "multiply", "times" -> "×"
        "除", "除以", "除号", "÷", "/", "／", "divide" -> "÷"
        "等于", "等号", "=", "＝", "equals", "equal", "求值" -> "="
        "加", "加号", "+", "＋", "plus", "add" -> "+"
        "减", "减去", "减号", "−", "-", "－", "minus", "subtract" -> "-"
        "小数点", ".", "．", "point", "decimal" -> "."
        "百分号", "%", "％", "percent" -> "%"
        else -> label.removePrefix("数字").trim().singleOrNull()?.digitToIntOrNull()?.toString()
    }
}

internal fun PhoneUiNode.keySymbol(): String? {
    if (isReadoutField() || password || checkable) return null
    val names = listOf(text, description) + modelLabel.split(" · ")
    val symbols = names.mapNotNull(::keyLabel).distinct()
    if (symbols.isNotEmpty()) return symbols.singleOrNull()
    if (names.any { it.isNotBlank() }) return null
    val id = resourceId.substringAfterLast('/').lowercase()
    return when (id) {
        "op_mul", "op_multiply", "btn_mul", "btn_multiply" -> "×"
        "op_div", "op_divide", "btn_div", "btn_divide" -> "÷"
        "op_add", "op_plus", "btn_add", "btn_plus" -> "+"
        "op_sub", "op_minus", "btn_sub", "btn_minus" -> "-"
        "eq", "op_eq", "btn_eq", "btn_equal", "btn_equals" -> "="
        "dec_point", "btn_dot", "btn_decimal" -> "."
        else -> digitKeyId.matchEntire(id)?.groupValues?.get(1)
    }
}

private fun PhoneUiNode.isHistory() = resourceId.substringAfterLast('/').contains("history", ignoreCase = true)

/** 可复制显示区内的文本可以是读数，键名和历史列表则不能充当本次结果。 */
internal fun PhoneUiSnapshot.calculatorReadout(): List<String> = nodes.filter { node ->
    if (node.packageName != packageName || !isVisible(node) || node.password || node.isHistory() ||
        node.clickable && !node.isReadoutField()) return@filter false
    var parent = node.parentRef
    var depth = 0
    while (parent != null && depth++ < nodes.size) {
        val ancestor = nodes.getOrNull(parent - 1) ?: break
        if (ancestor.password || ancestor.isHistory() || ancestor.clickable && !ancestor.isReadoutField()) return@filter false
        parent = ancestor.parentRef
    }
    true
}.map { it.text.ifBlank { it.description }.trim() }.filter { text ->
    text.isCalculatorValue()
}.distinct()
