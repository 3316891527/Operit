package com.ai.assistance.operit.core.tools.agent

import kotlinx.coroutines.delay

/** 每轮只绑定一次原始观察；跨页只重新解析任务明确给出的菜单名，绝不沿用旧坐标。 */
internal class PhoneLiveNodes(
    private val driver: PhoneUiDriver,
    private val origin: PhoneUiSnapshot,
    private val task: String,
    private val scroll: (suspend (PhoneBounds, Boolean, suspend () -> Unit) -> Boolean)? = null,
    private val onInput: (String) -> Unit,
) {
    private var expected = origin
    private var preceding: PhoneUiSnapshot? = null
    private var offset = 0
    private val sensitive = Regex("发送|支付|付款|转账|删除|提交|发布|购买|确认|同意|授权|允许|登录|密码|验证码|拨打|下单|安装|卸载|清空|订阅|分享|退出|注销|重置|保存|send|pay|transfer|delete|submit|publish|purchase|confirm|agree|allow|login|password|install|reset|subscribe|share|save|remove|buy|accept|sign in|post", RegexOption.IGNORE_CASE)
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
    private fun resolve(page: PhoneUiSnapshot, label: String, summary: PhoneUiSummary = page.summary(task)): PhoneUiNode {
        val target = summary.candidates.singleOrNull {
            it.modelLabel == label || it.text == label || it.description == label
        } ?: throw PhoneUiException("Target absent or ambiguous")
        val bounds = target.bounds ?: throw PhoneUiException("Missing bounds")
        if (!target.clickable || !target.enabled || target.editable || target.scrollable || target.password ||
            target.className.substringAfterLast('.') in setOf("Switch", "SwitchCompat", "CheckBox", "RadioButton", "ToggleButton") ||
            !bounds.isUsable || target !in summary.shown || page.nodes[target.ref - 1].bounds != bounds ||
            sensitive.containsMatchIn("${target.text} ${target.description} ${target.modelLabel} ${target.resourceId}") ||
            summary.candidates.any { other ->
                other.ref != target.ref && other.clickable && other.bounds?.let {
                    bounds.centerX in it.left until it.right && bounds.centerY in it.top until it.bottom
                } == true
            }) throw PhoneUiException("Not an isolated, available navigation control")
        return target
    }
    private fun PhoneUiSnapshot.readout() = nodes.filter {
        isVisible(it) && !it.clickable && !it.password
    }.map { it.text.ifBlank { it.description }.trim() }.filter { text ->
        text.any(Char::isDigit) && text.all { it.isDigit() || it in " ,.+-−×÷*/%=()" }
    }

    private suspend fun tap(node: PhoneUiNode, label: String, guard: suspend () -> Unit) {
        guard()
        onInput(label)
        if (!driver.tap(node)) throw PhoneUiException("Tap unconfirmed; inspect before retrying")
    }
    suspend fun dispatch(action: PhoneLiveCommand, guard: suspend () -> Unit) {
        checkPage(origin)
        when (action) {
            is PhoneLiveCommand.Open -> {
                val index = task.indexOf(action.label, offset, ignoreCase = true)
                if (action.screen != origin.revision || index < 0 || action.label.isBlank() ||
                    sensitive.containsMatchIn(action.label)) throw PhoneUiException("Only explicit menu paths are allowed")
                val current = fresh(guard)
                if (!current.sameVisiblePage(expected)) throw PhoneUiException("Menu changed during planning")
                if (preceding?.summary(task)?.candidates?.any {
                    it.modelLabel == action.label || it.text == action.label || it.description == action.label
                } == true) throw PhoneUiException("Next target was already on the previous page")
                preceding = current
                val target = resolve(current, action.label)
                offset = index + action.label.length
                tap(target, action.label, guard)
                // 连续两次读到同一个新页面才允许使用下一条指令。
                var previous: PhoneUiSnapshot? = null
                repeat(12) {
                    delay(if (it < 4) 60L else 145L)
                    val next = fresh(guard)
                    if (!next.sameControls(current) && next.nodes.any { it.clickable && next.isVisible(it) }) {
                        if (previous?.sameVisiblePage(next) == true) {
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
                fun canonical(value: String) = value.replace('×', '*').replace('÷', '/').replace('−', '-').replace(" ", "")
                val expression = canonical(keys.removeSuffix("="))
                val number = "[0-9]+(?:[.][0-9]+)?"
                val explicit = Regex("(?<![0-9.+*/%()-])${Regex.escape(expression)}(?![0-9.+*/%()-])")
                if (action.screen != origin.revision || ' ' in keys || !expression.matches(Regex("$number(?:[+*/%-]$number)+")) ||
                    !explicit.containsMatchIn(canonical(task))) throw PhoneUiException("Expected a complete, explicit calculator expression")
                // 不以十键数字盘作为计算器的充分证据，必须有运算符和等号，整组先检查再触碰。
                val initial = origin.summary(task)
                val labels = initial.shown.filter { it.clickable }.map { it.modelLabel }.toSet()
                if ("=" !in labels || (0..9).any { it.toString() !in labels } || "+" !in labels) {
                    throw PhoneUiException("No complete calculator keypad")
                }
                val planned = keys.map { resolve(origin, it.toString(), initial) }
                var current = fresh(guard)
                if (!current.sameVisiblePage(origin)) throw PhoneUiException("Calculator changed during planning")
                for ((i, key) in keys.withIndex()) {
                    val target = resolve(current, key.toString())
                    if (!origin.sameControls(current) || !target.sameTargetAs(planned[i]) || target.bounds != planned[i].bounds) {
                        throw PhoneUiException("Keypad changed")
                    }
                    tap(target, key.toString(), guard)
                    // 输入受理不等于按键生效。读数未变化，或者键盘布局改变时，不继续按下一键。
                    val before = current
                    for (attempt in 0..3) {
                        delay(if (attempt == 0) 55L else 85L)
                        current = fresh(guard)
                        if (!origin.sameControls(current)) throw PhoneUiException("Keypad changed after input")
                        if (before.readout() != current.readout()) break
                    }
                    if (before.readout() == current.readout()) throw PhoneUiException("No calculator readout change; inspect before continuing")
                }
            }
            is PhoneLiveCommand.Scroll -> {
                val scrollList = scroll ?: throw PhoneUiException("Node scrolling unavailable")
                val node = origin.summary(task).shown.singleOrNull { it.ref == action.ref }
                    ?: throw PhoneUiException("List was not shown")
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
                if (fresh(guard).sameVisiblePage(current)) throw PhoneUiException("No visible scroll change; inspect before any repeat")
            }
            is PhoneLiveCommand.Swipe -> throw PhoneUiException("Swipe requires a fresh image")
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
    packageName == other.packageName && screenBounds == other.screenBounds && nodes == other.nodes

internal fun PhoneUiSnapshot.sameControls(other: PhoneUiSnapshot): Boolean {
    fun controls(page: PhoneUiSnapshot) = page.nodes.filter {
        page.isVisible(it) && (it.clickable || it.editable || it.scrollable || it.password)
    }
    return packageName == other.packageName && screenBounds == other.screenBounds && controls(this) == controls(other)
}
