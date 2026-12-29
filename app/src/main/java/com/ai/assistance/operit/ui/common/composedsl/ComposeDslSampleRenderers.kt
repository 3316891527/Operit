package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

// 参考端渲染器和实际样本使用了未出现在具名声明清单中的节点。仅在当前组合树共享悬停状态。
private class HoverScope {
    var menu by mutableStateOf<Any?>(null)
    var pointer by mutableStateOf(false)
    val active: Boolean get() = pointer || menu != null
}

private val LocalHoverScope = staticCompositionLocalOf<HoverScope?> { null }

@Composable
internal fun HoverNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String,
    resolver: ComposeDslModifierResolver, region: Boolean) {
    var modifier = applyScopedCommonModifier(Modifier, node.props, resolver)
    val scope = if (region) remember(node.props["key"]) { HoverScope() } else LocalHoverScope.current
    if (region && scope != null) {
        val interaction = remember { MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        SideEffect { scope.pointer = hovered }
        modifier = modifier.hoverable(interaction)
        val background = node.props.colorOrNull("hoverBackground")
        if (scope.active && background != null) modifier = modifier.background(background, node.props.shapeOrNull() ?: RectangleShape)
    }
    // Android 触摸设备上的 HoverOnly 与参考端一致，按钮始终可见且可点击。
    CompositionLocalProvider(LocalHoverScope provides scope) {
        Box(modifier) {
            renderComposeDslNodes(node.contentNodes, action, path) { base, props -> boxComposeDslModifierResolver(base, props) }
        }
    }
}

@Composable
internal fun PopupNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    val props = node.props
    val selected = node.action("onSelected")
    val items = props["items"] as? List<*> ?: emptyList<Any>()
    val scope = LocalHoverScope.current
    val enabled = props.bool("enabled", true)
    var open by remember(props["key"], enabled) { mutableStateOf(false) }
    if (open && scope != null) {
        DisposableEffect(scope) {
            val owner = Any()
            scope.menu = owner
            onDispose { if (scope.menu === owner) scope.menu = null }
        }
    }
    val hint = props.stringOrNull("tooltip")
    val min = props.dp("menuMinWidth", 118.dp).coerceAtLeast(0.dp)
    val max = props.dp("menuMaxWidth", 150.dp).coerceAtLeast(min)
    val modifier = applyScopedCommonModifier(Modifier, props, resolver)
        .semantics { if (hint != null) contentDescription = hint }
        .clickable(enabled = enabled && items.isNotEmpty()) { open = true }
    Box(modifier, contentAlignment = Alignment.Center) {
        renderComposeDslNodes(node.contentNodes, action, path)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.dslSizeIn(minWidth = min, maxWidth = max)) {
            items.forEachIndexed { index, raw ->
                val item = raw as? Map<*, *> ?: return@forEachIndexed
                if (item["dividerBefore"] == true) HorizontalDivider()
                val icon = item["icon"] as? String
                val scheme = MaterialTheme.colorScheme
                val tint = if (item["danger"] == true) scheme.error else scheme.onSurface
                DropdownMenuItem(
                    text = { Text(item["label"] as? String ?: "", color = tint, maxLines = 1) },
                    leadingIcon = if (icon != null) {
                        { Icon(iconFromName(icon), contentDescription = null, tint = tint, modifier = Modifier.size(16.dp)) }
                    } else null,
                    onClick = { open = false; if (selected != null) action(selected, index) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SegmentsNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, resolver: ComposeDslModifierResolver) {
    val options = node.props["options"] as? List<*> ?: return
    val change = node.action("onValueChange")
    val selected = node.props.string("value")
    FlowRow(modifier = applyScopedCommonModifier(Modifier, node.props, resolver), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (item in options) {
            val (value, label) = when (item) {
                is String -> item to item
                is Map<*, *> -> {
                    val key = item["value"]?.toString().orEmpty()
                    key to (item["label"]?.toString() ?: key)
                }
                else -> continue
            }
            FilterChip(selected = value == selected, enabled = node.props.bool("enabled", true) && change != null,
                onClick = { if (change != null) action(change, value) }, label = { Text(label) })
        }
    }
}

@Composable
internal fun GradientNode(node: ToolPkgComposeDslNode, resolver: ComposeDslModifierResolver) {
    val start = node.props.colorOrNull("startColor") ?: Color.Transparent
    val end = node.props.colorOrNull("endColor") ?: Color.Transparent
    Box(applyScopedCommonModifier(Modifier, node.props, resolver).fillMaxSize().background(Brush.horizontalGradient(listOf(start, end))))
}

@Composable
internal fun DotsNode(node: ToolPkgComposeDslNode, resolver: ComposeDslModifierResolver) {
    val running = node.props.bool("running", false)
    val selected = node.props.bool("selected", false)
    val hovered = LocalHoverScope.current?.active == true
    val resting = node.props.colorOrNull("restingColor") ?: MaterialTheme.colorScheme.onSurfaceVariant
    val active = node.props.colorOrNull("activeColor") ?: MaterialTheme.colorScheme.primary
    val phase = if (running) rememberInfiniteTransition(label = "活动状态").animateFloat(0f, 6f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "移动位置") else null
    Canvas(applyScopedCommonModifier(Modifier, node.props, resolver).size(10.dp, 13.5.dp)) {
        if (!running && !hovered && !selected) return@Canvas
        for (index in 0..5) {
            val point = Offset(size.width * (if (index < 3) 0.25f else 0.75f),
                size.height * (0.18f + 0.32f * minOf(index, 5 - index)))
            val strength = (1f - (((phase?.value ?: 0f) - index + 6f) % 6f) / 3.2f).coerceAtLeast(0f)
            val dot = if (running) lerp(resting.copy(alpha = 0.18f), active, strength)
                else resting.copy(alpha = if (hovered) 0.72f else 0.36f)
            drawCircle(dot, size.width * 0.115f, point)
        }
    }
}
