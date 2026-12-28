package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import com.ai.assistance.operit.core.tools.packTool.uidsl.acceptsComposeDrop
import kotlin.math.abs
import kotlin.math.roundToInt

/** 拖放只在本页命中测试，不经过系统剪贴板或应用全局注册表。 */
internal class ComposeDragSession {
    internal class Target {
        var area = Rect.Zero
        var props = emptyMap<String, Any?>()
        var emit: (String, Any?) -> Unit = { _, _ -> }
    }
    val targets = mutableSetOf<Target>()
    var hovered by mutableStateOf<Target?>(null)
    var owner by mutableStateOf<Any?>(null)

    fun move(point: Offset, type: String, data: Any?) {
        val next = targets.lastOrNull { it.area.contains(point) && acceptsComposeDrop(it.props, type, data) }
        if (hovered !== next) hovered?.emit?.invoke("onLeave", data)
        hovered = next
    }

    fun finish(source: Any, data: Any?, drop: Boolean): Boolean {
        if (source !== owner) return false
        val selected = hovered
        hovered = null
        owner = null
        selected?.emit?.invoke(if (drop) "onDrop" else "onLeave", data)
        return selected != null && drop
    }
}

internal val LocalComposeDragSession = staticCompositionLocalOf<ComposeDragSession?> { null }

@Composable
internal fun DropTargetNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    val session = LocalComposeDragSession.current
    val target = remember { ComposeDragSession.Target() }
    SideEffect {
        target.props = node.props
        target.emit = { name, data -> node.action(name)?.let { action(it, data) } }
    }
    DisposableEffect(session, target) {
        session?.targets?.add(target)
        onDispose {
            session?.targets?.remove(target)
            if (session != null && session.hovered === target) session.hovered = null
        }
    }
    var modifier = applyScopedCommonModifier(Modifier, node.props, resolver)
        .onGloballyPositioned { target.area = it.boundsInWindow() }
    if (session?.hovered === target) {
        val shape = node.props.shapeOrNull() ?: RectangleShape
        node.props.colorOrNull("hoverBackground")?.let { modifier = modifier.background(it, shape) }
        node.props.colorOrNull("hoverBorderColor")?.let { modifier = modifier.border(1.dp, it, shape) }
    }
    Box(modifier) { renderComposeDslNodes(node.contentNodes, action, path) }
}

@Composable
internal fun DraggableNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    val props = node.props
    val session = LocalComposeDragSession.current
    val source = remember(props["key"]) { Any() }
    val density = LocalDensity.current.density
    val latest by rememberUpdatedState(node)
    val send by rememberUpdatedState(action)
    val data = props["data"]
    val type = props.string("dragType")
    val axis = props.string("axis")
    val longPress = props.bool("longPress", false)
    val enabled = props.bool("enabled", true) && props.int("maxSimultaneousDrags", 1) > 0
    var origin by remember { mutableStateOf(Offset.Zero) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val modifier = applyScopedCommonModifier(Modifier, props, resolver).onGloballyPositioned { origin = it.positionInWindow() }
    val drag = if (!enabled || session == null) Modifier else Modifier.pointerInput(source, session, type, data, axis, longPress) {
        val tracker = VelocityTracker()
        fun start(at: Offset) {
            if (session.owner != null) return
            tracker.resetTracking()
            session.owner = source
            offset = at
            latest.action("onDragStarted")?.let { send(it, data) }
            session.move(origin + offset, type, data)
        }
        fun move(change: PointerInputChange, delta: Offset) {
            if (session.owner !== source) return
            change.consume()
            tracker.addPosition(change.uptimeMillis, change.position)
            offset += when (axis) {
                "horizontal" -> Offset(delta.x, 0f)
                "vertical" -> Offset(0f, delta.y)
                else -> delta
            }
            session.move(origin + offset, type, data)
        }
        fun end(drop: Boolean) {
            if (session.owner !== source) return
            val accepted = session.finish(source, data, drop)
            val point = origin + offset
            val velocity = tracker.calculateVelocity()
            latest.action("onDragEnd")?.let { id ->
                send(id, mapOf("data" to data, "dragType" to type, "wasAccepted" to accepted,
                    "x" to point.x / density, "y" to point.y / density,
                    "velocityX" to velocity.x / density, "velocityY" to velocity.y / density))
            }
        }
        try {
            if (longPress) detectDragGesturesAfterLongPress(::start, { end(true) }, { end(false) }, ::move)
            else detectDragGestures(onDragStart = ::start, onDragEnd = { end(true) }, onDragCancel = { end(false) }, onDrag = ::move)
        } finally {
            session.finish(source, data, false)
        }
    }
    val dragging = session?.owner === source
    Box(modifier.then(drag).zIndex(if (dragging) 1f else 0f)) {
        val alternate = node.slots["childWhenDragging"]
        if (dragging && alternate != null) renderComposeDslNodes(alternate, action, "$path:dragging")
        else Box(Modifier.alpha(if (dragging) 0.35f else 1f)) { renderComposeDslNodes(node.contentNodes, action, path) }
        if (dragging) {
            Box(Modifier.matchParentSize().offset { IntOffset(offset.x.roundToInt(), offset.y.roundToInt()) }) {
                renderComposeDslNodes(node.slots["feedback"] ?: node.contentNodes, action, "$path:feedback")
            }
        }
    }
}

@Composable
internal fun SwipeNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    val enabled = node.props.bool("enabled", true)
    val threshold = (node.props.floatOrNull("actionThreshold") ?: 0.5f).coerceIn(0.05f, 1f)
    val start by rememberUpdatedState(node.action("onStartAction"))
    val end by rememberUpdatedState(node.action("onEndAction"))
    val send by rememberUpdatedState(action)
    var offset by remember(node.props["key"], enabled) { mutableFloatStateOf(0f) }
    val modifier = applyScopedCommonModifier(Modifier, node.props, resolver).clipToBounds()
    val swipe = if (!enabled) Modifier else Modifier.pointerInput(node.props["key"], threshold) {
        detectHorizontalDragGestures(
            onDragCancel = { offset = 0f },
            onDragEnd = {
                val id = if (offset > 0) start else end
                if (id != null && size.width > 0 && abs(offset) >= size.width * threshold) send(id, null)
                offset = 0f
            }
        ) { change, distance ->
            val limit = size.width.toFloat()
            offset = (offset + distance).coerceIn(if (end == null) 0f else -limit, if (start == null) 0f else limit)
            if (offset != 0f) change.consume()
        }
    }
    Box(modifier.then(swipe)) {
        if (offset != 0f) Box(Modifier.matchParentSize()) {
            renderSlotChildren(node, if (offset > 0) "startBackground" else "endBackground", action, path)
        }
        Box(Modifier.offset { IntOffset(offset.roundToInt(), 0) }) { renderComposeDslNodes(node.contentNodes, action, path) }
    }
}
