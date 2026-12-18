package com.ai.assistance.operit.core.tools.agent

// 按 Operit2 automatic_ui_base/src/freefall.ts 的 uniqueControls、stableControls 和 visibleKeys 移植。
// 相关上游：walidboulanouar/freefall，Copyright (c) 2026 Freefall contributors，许可见 assets/licenses/Freefall-LICENSE.txt。

internal val sensitivePhoneAction = Regex("发送|支付|付款|转账|删除|提交|发布|购买|确认|同意|授权|允许|登录|密码|验证码|拨打|下单|安装|卸载|清空|订阅|分享|退出|注销|重置|保存|send|pay|transfer|delete|submit|publish|purchase|confirm|agree|allow|login|password|install|reset|subscribe|share|save|remove|buy|accept|sign in|post", RegexOption.IGNORE_CASE)
internal fun PhoneUiSnapshot.sameWindow(other: PhoneUiSnapshot): Boolean =
    packageName == other.packageName && activity == other.activity && windowId == other.windowId &&
        screenBounds == other.screenBounds

private val displayRole = Regex("(?:^|_)(?:display|formula|result|readout|preview|expression|input|output|answer|history|editor)(?:[0-9]*|_.*)$")
private val warningLabel = Regex("警告|危险|风险|权限|错误|warning|danger|alert|permission|error", RegexOption.IGNORE_CASE)
private val idBoundary = Regex("([a-z0-9])([A-Z])")
private val numberChars = " ,.+-−×÷*/%=()"

/** 编辑框或明确标识的显示区即使可长按、可复制，也不能和同名实体键竞争。 */
internal fun PhoneUiNode.isReadoutField(): Boolean {
    if (password || checkable || className.endsWith("Button")) return false
    if (editable) return true
    val id = resourceId.substringAfterLast('/').replace(idBoundary, "$1_$2").lowercase()
    return displayRole.containsMatchIn(id) && !id.startsWith("btn_") && !id.startsWith("key_") && !id.startsWith("button_")
}

internal fun String.isCalculatorValue(): Boolean = any(Char::isDigit) && all { it.isDigit() || it in numberChars }

private val switches = setOf("Switch", "SwitchCompat", "CheckBox", "RadioButton", "ToggleButton")
private val clearKeys = setOf("AC", "C", "清除", "全清", "全部清除")

/** 只忽略读数变化；控件的位置、子标签、可操作状态和顺序必须稳定。节点序号不是控件身份。 */
internal class PhoneControls(
    val page: PhoneUiSnapshot,
    private val candidates: List<PhoneUiNode> = PhoneUiSummary.candidates(page),
    private val shown: List<PhoneUiNode> = candidates,
) {
    private val shownRefs = shown.mapTo(hashSetOf()) { it.ref }
    private val buttons = candidates.filter { it.clickable || it.editable || it.scrollable || it.checkable || it.password }
    private val readouts = candidates.filterNot { it.clickable || it.editable || it.scrollable || it.checkable || it.password }
    // 普通文字发生变化时只放行数值读数。页面标题、提示横幅等变化不能伪装成计算器显示更新。
    private val labels = readouts.filterNot { it.modelLabel.isCalculatorValue() }.map { it.copy(ref = 0, parentRef = null) }
    private val hidden = page.nodes.filterNot { page.isVisible(it) }
    private fun isKey(node: PhoneUiNode): Boolean = node.clickable && !node.isReadoutField() &&
        !node.editable && !node.password && !node.scrollable && !node.checkable && node.keySymbol() != null
    private val keyButtons = buttons.filter(::isKey)
    private val keyGroups = keyButtons.groupBy { requireNotNull(it.keySymbol()) }
    private val hiddenKeys = hidden.filterNot { it.isReadoutField() }.mapNotNull { it.keySymbol() }.toSet()
    private val signature = buttons.map { node ->
        // 清除键从全清变成清除不影响键盘；不能用相同的规则放宽其余按钮。
        fun fixed(label: String) = if (node.clickable && label in clearKeys) "C" else label
        node.copy(ref = 0, parentRef = null, text = fixed(node.text), description = fixed(node.description),
            modelLabel = fixed(node.modelLabel), focused = node.editable && node.focused)
    }
    fun batchCandidate(node: PhoneUiNode): Boolean = node.clickable && !node.password && !node.checkable &&
        !node.scrollable && !node.editable && node.className.substringAfterLast('.') !in switches &&
        (node.modelLabel.isNotBlank() || node.resourceId.isNotBlank()) && !sensitivePhoneAction.containsMatchIn(
            "${node.text} ${node.description} ${node.modelLabel} ${node.resourceId}")

    private fun safe(node: PhoneUiNode): Boolean {
        val box = node.bounds ?: return false
        if (node.ref !in shownRefs || !batchCandidate(node) || !node.enabled || !box.isUsable ||
            box.right - box.left < 2 || box.bottom - box.top < 2 || page.nodes[node.ref - 1].bounds != box) return false
        if (buttons.any { other -> other.ref != node.ref && other.bounds?.let { area ->
                if (other.scrollable && page.isAncestor(other, node)) false
                else box.centerX in area.left until area.right && box.centerY in area.top until area.bottom
            } == true }) return false
        return readouts.none { !page.isAncestor(it, node) && it.bounds?.intersect(box) != null }
    }

    private fun matches(node: PhoneUiNode, field: String, label: String) = when (field) {
        "id" -> node.resourceId == label
        "desc" -> node.description == label
        else -> node.text == label || node.description == label || node.modelLabel == label
    }

    // 无障碍控件下的文字归入其可点击父项。独立的数字读数不是另一个数字键，隐藏的同名项则不能忽略。
    private fun unique(field: String, label: String): PhoneUiNode? {
        if (label.isBlank() || hidden.any { matches(it, field, label) }) return null
        return buttons.singleOrNull { matches(it, field, label) }?.takeIf { it.ref in shownRefs }
    }

    fun uniqueRef(field: String, label: String): Int {
        if (field.isEmpty() && label.length == 1 && isKeypad) {
            keys[canonicalKey(label.single()).toString()]?.let { return it.ref }
        }
        return unique(field, label)?.ref ?: throw PhoneUiException("Control absent, hidden or ambiguous")
    }

    fun menu(label: String): PhoneUiNode = unique("", label)?.takeIf(::safe)
        ?: throw PhoneUiException("Not an isolated, available navigation control")

    fun shown(ref: Int): PhoneUiNode = shown.singleOrNull { it.ref == ref }
        ?: throw PhoneUiException("Control was not shown")

    private val keys by lazy {
        keyGroups.mapNotNull { (label, matches) ->
            val node = matches.singleOrNull() ?: return@mapNotNull null
            if (!safe(node) || label in hiddenKeys) null else label to node
        }.toMap()
    }
    val visibleKeys: Set<String> get() = keys.keys
    fun key(symbol: Char): PhoneUiNode = keys[canonicalKey(symbol).toString()]
        ?: throw PhoneUiException("Key missing, obscured or ambiguous")

    val isKeypad: Boolean get() = "=" in visibleKeys && visibleKeys.any { it.single().isDigit() } &&
        visibleKeys.any { it.single() in "+-×÷%" }

    // 普通界面仍按原面板比较。计算器只绑定验证过的键盘，不把公式区的节点插入、重排当作换页。
    fun stableControls(current: PhoneControls): Boolean = page.sameWindow(current.page) &&
        signature.isNotEmpty() && signature == current.signature && labels == current.labels

    private val keyboard by lazy {
        keyButtons.map { node ->
            node.copy(ref = 0, parentRef = null, focused = false, visibleToUser = null)
        }.groupingBy { it }.eachCount()
    }
    private val protectedLabels by lazy {
        candidates.filter { node ->
            val label = "${node.modelLabel} ${node.description}"
            node.password || node.checkable || node.className.endsWith("Dialog") ||
                sensitivePhoneAction.containsMatchIn(label) || warningLabel.containsMatchIn(label)
        }.map { it.copy(ref = 0, parentRef = null) }
    }

    fun requireKeypad(current: PhoneControls) {
        if (!page.sameWindow(current.page)) throw PhoneUiException("Keypad window changed")
        if (!isKeypad || keyboard != current.keyboard) throw PhoneUiException("Keypad controls or geometry changed")
        if (protectedLabels != current.protectedLabels) throw PhoneUiException("Warning or protected control changed")
        if (!current.isKeypad) throw PhoneUiException("Current keypad is obstructed or ambiguous")
    }

    fun checkedTap(target: PhoneUiNode, current: PhoneControls): PhoneUiNode {
        if (isKeypad && target.isReadoutField()) throw PhoneUiException("Readout is not a key")
        if (isKeypad && isKey(target)) {
            requireKeypad(current)
            val symbol = requireNotNull(target.keySymbol()).single()
            if (key(symbol) != target) throw PhoneUiException("Key was not visible in this observation")
            val live = current.key(symbol)
            if (live.bounds != target.bounds || live.resourceId != target.resourceId || !target.sameTargetAs(
                    live.copy(focused = target.focused))) throw PhoneUiException("Key identity changed")
            return live
        }
        if (!stableControls(current)) throw PhoneUiException("Panel changed; remaining clicks discarded")
        val label = target.modelLabel
        val field = if (label.isBlank()) "id" else ""
        val selector = label.ifBlank { target.resourceId }
        val live = current.unique(field, selector)
        if (unique(field, selector) != target || !safe(target) || live == null || !current.safe(live) ||
            live.bounds != target.bounds || live.resourceId != target.resourceId) {
            throw PhoneUiException("Control changed, unsafe, hidden or ambiguous")
        }
        return live
    }
}

internal fun canonicalKey(symbol: Char): Char = when (symbol) {
    '*' -> '×'
    '/' -> '÷'
    '−' -> '-'
    else -> symbol
}
