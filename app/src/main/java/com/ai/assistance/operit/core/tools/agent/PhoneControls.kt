package com.ai.assistance.operit.core.tools.agent

// 按 Operit2 automatic_ui_base/src/freefall.ts 的 uniqueControls、stableControls 和 visibleKeys 移植。
// 相关上游：walidboulanouar/freefall，Copyright (c) 2026 Freefall contributors，许可见 assets/licenses/Freefall-LICENSE.txt。

internal val sensitivePhoneAction = Regex("发送|支付|付款|转账|删除|提交|发布|购买|确认|同意|授权|允许|登录|密码|验证码|拨打|下单|安装|卸载|清空|订阅|分享|退出|注销|重置|保存|send|pay|transfer|delete|submit|publish|purchase|confirm|agree|allow|login|password|install|reset|subscribe|share|save|remove|buy|accept|sign in|post", RegexOption.IGNORE_CASE)
internal fun PhoneUiSnapshot.sameWindow(other: PhoneUiSnapshot): Boolean =
    packageName == other.packageName && activity == other.activity && windowId == other.windowId &&
        screenBounds == other.screenBounds
internal fun PhoneUiSnapshot.sameVisiblePage(other: PhoneUiSnapshot): Boolean =
    sameWindow(other) && nodes == other.nodes

internal fun PhoneUiSnapshot.sameControls(other: PhoneUiSnapshot): Boolean {
    fun controls(page: PhoneUiSnapshot) = page.nodes.filter {
        page.isVisible(it) && (it.clickable || it.editable || it.scrollable || it.password)
    }
    return sameWindow(other) && controls(this) == controls(other)
}

internal enum class PhoneStaleReason {
    PACKAGE, WINDOW, SIZE, BLOCKER, PASSWORD, FOREIGN, NODES, LAYOUT, TRANSITION, TARGET, LOCAL_PIXELS, ROUTE,
    NODE_COUNT, NODE_BOUNDS, NODE_FOCUS, NODE_LABEL, NODE_STATE,
}
// 只记录第一个不一致字段的类别，不输出节点身份、文案或图片内容。
internal fun PhoneUiSnapshot.difference(other: PhoneUiSnapshot): PhoneStaleReason {
    if (!sameWindow(other)) return PhoneStaleReason.WINDOW
    if (nodes.size != other.nodes.size) return PhoneStaleReason.NODE_COUNT
    for (i in nodes.indices) {
        val old = nodes[i]
        val current = other.nodes[i]
        if (old == current) continue
        return when {
            old.bounds != current.bounds -> PhoneStaleReason.NODE_BOUNDS
            old.focused != current.focused -> PhoneStaleReason.NODE_FOCUS
            old.text != current.text || old.description != current.description -> PhoneStaleReason.NODE_LABEL
            else -> PhoneStaleReason.NODE_STATE
        }
    }
    return PhoneStaleReason.NODES
}

internal class PhonePlanChanged(val reason: PhoneStaleReason, val stage: String) :
    PhoneUiException("页面已变化，丢弃旧队列")

internal data class PhoneSurface(val width: Int, val height: Int, val sample: PhoneFrame, val link: String) {
    fun point(p: PhoneLiveCommand.Point): Pair<Int, Int> {
        if (p.x !in 0 until width || p.y !in 0 until height) throw PhoneUiException("坐标超出本轮画面")
        return (p.x.toLong() * sample.width / width).toInt() to (p.y.toLong() * sample.height / height).toInt()
    }
}

private val switches = setOf("Switch", "SwitchCompat", "CheckBox", "RadioButton", "ToggleButton")
private val warning = Regex("警告|危险|风险|权限|错误|warning|danger|alert|permission|error", RegexOption.IGNORE_CASE)
private fun PhoneUiNode.isProtectedAction() = password || className.endsWith("Dialog") ||
    warning.containsMatchIn("$text $description") || sensitivePhoneAction.containsMatchIn("$text $description")
private fun PhoneUiNode.isSwitch() = checkable || className.substringAfterLast('.') in switches
private fun PhoneBounds.contains(x: Int, y: Int) = x in left until right && y in top until bottom

/** 使用真实节点而不是摘要索引。文字本身可以由父项代理触摸，不能要求其自身可点击。 */
internal class PhoneControls(val page: PhoneUiSnapshot) {
    private val nodes = page.nodes.mapIndexed { i, n -> n.copy(ref = i + 1) }
    private fun ancestors(node: PhoneUiNode) = generateSequence(node) { n ->
        n.parentRef?.takeIf { it in 1 until n.ref }?.let { nodes[it - 1] }
    }
    private fun available(node: PhoneUiNode): Boolean {
        val bounds = node.bounds ?: return false
        if (!bounds.isUsable || bounds.right - bounds.left <= 1 || bounds.bottom - bounds.top <= 1 ||
            page.screenBounds?.let { it.intersect(bounds) != bounds } == true || !page.isVisible(node)) return false
        return ancestors(node).none { !it.enabled || it.password || it.packageName != page.packageName }
    }
    private val names by lazy {
        val index = linkedMapOf<String, PhoneUiNode?>()
        for (node in nodes) for (label in setOf(node.text, node.description)) {
            if (label.isNotBlank()) index[label] = node.takeIf { label !in index && !it.editable && available(it) }
        }
        index
    }
    val visibleKeys by lazy { names.filter { (s, node) -> s.length == 1 && node?.text == s }.keys.toList() }

    fun key(symbol: Char): PhoneUiNode {
        val minus = visibleKeys.filter { it == "-" || it == "−" }
        val label = if (symbol in "-−" && minus.size == 1) minus.single() else symbol.toString()
        return names[label]?.takeIf { it.text == label }?.also { verifyTarget(it, batch = true) }
            ?: throw PhoneUiException("按键缺失、被遮挡或不唯一")
    }
    fun menu(label: String): PhoneUiNode = names[label]?.also { verifyTarget(it, batch = true) }
        ?: throw PhoneUiException("菜单目标不可用或不唯一")
    fun hasLabel(label: String) = label in names

    fun resolve(click: PhoneLiveCommand.Click, batch: Boolean): PhoneUiNode {
        val value = click.value
        val target = nodes.singleOrNull { n -> when (click.field) {
            "id" -> n.resourceId == value
            "desc" -> n.description == value
            "bounds" -> n.bounds?.selector() == value
            else -> n.text == value
        } }
        if (target == null || !available(target)) throw PhoneUiException("目标不可用或不唯一，请重新观察")
        verifyTarget(target, batch)
        return target
    }

    fun input(): PhoneUiNode = nodes.singleOrNull { it.focused && it.editable && page.isVisible(it) }
        ?.takeIf { available(it) } ?: throw PhoneUiException("需要唯一、可见且已聚焦的普通输入框")

    fun checkPoint(x: Int, y: Int) {
        if (page.screenBounds?.contains(x, y) != true) throw PhoneUiException("触点不在当前屏幕内")
        if (nodes.any { n -> page.isVisible(n) && n.bounds?.contains(x, y) == true &&
                (n.packageName != page.packageName || n.isProtectedAction() || !n.enabled && (n.clickable || n.editable)) }) {
            throw PhoneUiException("触点处有受保护或不可用的控件，需要用户确认")
        }
    }

    private fun verifyTarget(target: PhoneUiNode, batch: Boolean) {
        val bounds = requireNotNull(target.bounds)
        if (ancestors(target).any { it.isProtectedAction() || batch && (it.isSwitch() || it.editable) }) {
            throw PhoneUiException("敏感操作或独立控件不能连用，请先确认")
        }
        val x = bounds.centerX
        val y = bounds.centerY
        if (nodes.any { other ->
            other.ref != target.ref && page.isVisible(other) && other.bounds?.contains(x, y) == true &&
                !page.isAncestor(other, target) && (!page.isAncestor(target, other) || other.clickable || other.editable || other.isProtectedAction()) &&
                (other.clickable || other.editable || other.isSwitch() || other.password || other.text.isNotBlank() ||
                    other.description.isNotBlank() || other.packageName != page.packageName)
        }) throw PhoneUiException("目标中心存在重叠控件")
    }

    // 仅允许原位置、原类型的非交互显示文字刷新，不能忽略父按钮的标签、警告和输入框状态。
    private fun passive(n: PhoneUiNode): Boolean = n.className.endsWith("TextView") &&
        n.resourceId.isNotBlank() && page.isVisible(n) && ancestors(n).none {
            it.clickable || it.editable || it.isSwitch() || it.focused || it.selected || it.isProtectedAction()
        } && !n.scrollable

    // 仅接受数字读数的刷新。标题、作者、控件描述或布局变化仍然是场景变化。
    private fun sameReadout(a: String, b: String): Boolean = a.length == b.length &&
        a.indices.all { i -> a[i] == b[i] || a[i].isDigit() && b[i].isDigit() }

    fun sameScene(other: PhoneControls, point: Pair<Int, Int>? = null): Boolean {
        if (!page.sameWindow(other.page) || nodes.size != other.nodes.size) return false
        return nodes.indices.all { i ->
            val a = nodes[i]
            val b = other.nodes[i]
            a == b || (point == null || a.bounds?.contains(point.first, point.second) != true) &&
                passive(a) && other.passive(b) && sameReadout(a.text, b.text) && a.copy(text = b.text) == b
        }
    }

    // 自绘界面可能只有一棵不带可点击属性的窗口树。窗口范围只证明页面归属，不授权触摸。
    fun hasSurface(): Boolean = nodes.any { n ->
        n.packageName == page.packageName && page.isVisible(n) && n.enabled && !n.password
    }

    fun hasAnchor(): Boolean = nodes.any { n ->
        (n.clickable || n.scrollable || n.editable) && available(n) && !n.isProtectedAction()
    }

    fun coversPoint(x: Int, y: Int): Boolean {
        val hits = nodes.filter { it.bounds?.contains(x, y) == true && page.isVisible(it) }
        if (hits.none { available(it) } || hits.any { !it.enabled || it.isProtectedAction() }) return false
        val targets = hits.filter { it.clickable || it.editable || it.isSwitch() || it.text.isNotBlank() || it.description.isNotBlank() }
        val leaf = targets.lastOrNull() ?: return true
        return targets.all { it == leaf || page.isAncestor(it, leaf) }
    }

    /** 运动区域只允许明确的长距离滚动。整个手势的外接框必须留在唯一滚动区，不能穿过其他目标。 */
    fun scrollTarget(from: Pair<Int, Int>, to: Pair<Int, Int>): PhoneUiNode? {
        val screen = page.screenBounds ?: return null
        val span = PhoneBounds(minOf(from.first, to.first), minOf(from.second, to.second),
            maxOf(from.first, to.first) + 1, maxOf(from.second, to.second) + 1)
        val dx = span.right - span.left - 1
        val dy = span.bottom - span.top - 1
        if (maxOf(dx, dy) < minOf(screen.right, screen.bottom) / 4 || maxOf(dx, dy) < 3 * minOf(dx, dy)) return null
        val owner = nodes.singleOrNull { it.scrollable && available(it) && it.bounds?.intersect(span) == span }
            ?: return null
        if (ancestors(owner).any { it.isProtectedAction() || it.editable || it.isSwitch() }) return null
        if (nodes.any { it != owner && page.isVisible(it) && it.bounds?.intersect(span) != null &&
                (it.isProtectedAction() || it.clickable || it.editable || it.isSwitch() || it.scrollable) }) return null
        return owner
    }

    // 比较控件本身、代理区域和状态，不把焦点闪动、非交互显示文本变化当作整个面板换页。
    private val signature by lazy {
        nodes.mapNotNull { n ->
            val actionable = n.clickable || n.editable || n.isSwitch() || n.scrollable || n.isProtectedAction()
            val textLabel = n.text.isNotBlank() || n.description.isNotBlank()
            val nested = textLabel && ancestors(n).drop(1).any { it.clickable || it.isSwitch() }
            val addressable = n.resourceId.isNotBlank() && (textLabel || n.className.endsWith("TextView")) ||
                textLabel && n.text.length == 1
            if (!actionable && !nested && !addressable) return@mapNotNull null
            // 静态显示区可能从空串变成单个字符，不能按字数推断它是否是按钮。
            val static = !actionable && !nested && n.className.endsWith("TextView")
            n.copy(ref = 0, parentRef = null, focused = false,
                text = if (static) "" else n.text, description = if (static) "" else n.description,
                bounds = if (static) null else n.bounds)
        }
    }
    fun stableControls(other: PhoneControls): Boolean = page.sameWindow(other.page) &&
        signature.isNotEmpty() && signature == other.signature
}
