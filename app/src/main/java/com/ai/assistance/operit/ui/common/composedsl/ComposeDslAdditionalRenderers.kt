package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslParser
import com.ai.assistance.operit.core.tools.packTool.uidsl.normalizeToken
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.drop

// 额外渲染器不参与 Material 声明生成，也不改变宿主允许安装的契约。
internal val composeDslAdditionalRenderers: Map<String, ComposeDslNodeRenderer> = mapOf(
    normalizeToken("OutlinedTextField") to { n, a, p, m -> renderTextFieldNode(n, a, p, m) },
    normalizeToken("SegmentedControl") to { n, a, _, m -> SegmentsNode(n, a, m) },
    normalizeToken("PopupMenu") to { n, a, p, m -> PopupNode(n, a, p, m) },
    normalizeToken("ActivityDots") to { n, _, _, m -> DotsNode(n, m) },
    normalizeToken("GradientRule") to { n, _, _, m -> GradientNode(n, m) },
    normalizeToken("HoverRegion") to { n, a, p, m -> HoverNode(n, a, p, m, region = true) },
    normalizeToken("HoverOnly") to { n, a, p, m -> HoverNode(n, a, p, m, region = false) },
    normalizeToken("Draggable") to { n, a, p, m -> DraggableNode(n, a, p, m) },
    normalizeToken("DragTarget") to { n, a, p, m -> DropTargetNode(n, a, p, m) },
    normalizeToken("SwipeActions") to { n, a, p, m -> SwipeNode(n, a, p, m) },
    normalizeToken("GlowBorder") to { n, _, _, m -> GlowNode(n, m) },
    normalizeToken("AutomationCursor") to { n, _, _, m -> AutomationCursorNode(n, m) },
    normalizeToken("ScrollArea") to { n, a, p, m -> ScrollAreaNode(n, a, p, m) },
    normalizeToken("FlowRow") to { n, a, p, m -> FlowRowNode(n, a, p, m) },
    normalizeToken("Slider") to { n, a, _, m -> SliderNode(n, a, m) },
    normalizeToken("HorizontalPager") to { n, a, p, m -> PagerNode(n, a, p, m) },
    normalizeToken("MenuAnchor") to { n, a, p, m -> MenuAnchorNode(n, a, p, m) },
    normalizeToken("Tooltip") to { n, a, p, m -> TooltipNode(n, a, p, m) },
    normalizeToken("InputDecorator") to { n, a, p, m -> DecoratorNode(n, a, p, m) },
    normalizeToken("InkWell") to { n, a, p, m -> InkNode(n, a, p, m) },
    normalizeToken("LoadingIndicator") to { n, _, _, m ->
        val size = n.props.dp("size", 32.dp)
        CircularProgressIndicator(
            modifier = applyScopedCommonModifier(Modifier, n.props, m).dslSize(size, size),
            color = n.props.colorOrNull("color") ?: MaterialTheme.colorScheme.primary
        )
    },
    normalizeToken("SelectableText") to { n, _, _, m -> SelectableNode(n, m) },
    normalizeToken("RichText") to { n, _, _, m -> StyledTextNode(n, m, code = false) },
    normalizeToken("CodeText") to { n, _, _, m -> StyledTextNode(n, m, code = true) },
    normalizeToken("CodeEditor") to { n, a, p, m -> CodeViewerNode(n, a, p, m) },
    normalizeToken("Svg") to { n, _, _, m -> SvgNode(n, m) }
)

internal val ToolPkgComposeDslNode.contentNodes: List<ToolPkgComposeDslNode>
    get() = slots["content"] ?: children

internal fun ToolPkgComposeDslNode.action(name: String): String? =
    ToolPkgComposeDslParser.extractActionId(props[name])

@Composable
private fun ScrollIndicator(state: ScrollState, horizontal: Boolean, props: Map<String, Any?>): Modifier {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val track = props.bool("trackVisibility", false)
    val thumb = props.bool("thumbVisibility", false)
    return Modifier.drawWithContent {
        drawContent()
        val length = if (horizontal) size.width else size.height
        val max = state.maxValue
        if (length > 0 && max > 0 && max != Int.MAX_VALUE && (thumb || track || state.isScrollInProgress)) {
            val width = 3.dp.toPx()
            val span = (length * length / (length + max)).coerceIn(minOf(length, 16.dp.toPx()), length)
            val offset = (length - span) * state.value / max
            fun bar(position: Float, extent: Float, alpha: Float) {
                drawRoundRect(
                    color.copy(alpha = alpha),
                    if (horizontal) Offset(position, size.height - width) else Offset(size.width - width, position),
                    if (horizontal) Size(extent, width) else Size(width, extent), CornerRadius(width / 2)
                )
            }
            if (track) bar(0f, length, 0.12f)
            bar(offset, span, 0.55f)
        }
    }
}

@Composable
private fun ScrollAreaNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    val state = rememberScrollState()
    val horizontal = node.props.string("axis") == "horizontal"
    val modifier = applyScopedCommonModifier(Modifier, node.props, resolver)
    val indicator = ScrollIndicator(state, horizontal, node.props)
    BoxWithConstraints(modifier) {
        // 同向外层滚动已经给出无限约束时，不创建第二个无限测量的滚动容器。
        if (horizontal) {
            val scroll = if (constraints.hasBoundedWidth) indicator.horizontalScroll(state) else Modifier
            Row(scroll) { renderRowScopeNodeChildren(node.copy(children = node.contentNodes), action, path) }
        } else {
            val scroll = if (constraints.hasBoundedHeight) indicator.verticalScroll(state) else Modifier
            Column(scroll) {
                renderComposeDslNodes(node.contentNodes, action, path) { base, props -> columnComposeDslModifierResolver(base, props) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    val props = node.props
    FlowRow(
        modifier = applyScopedCommonModifier(Modifier, props, resolver),
        horizontalArrangement = props.horizontalArrangement("horizontalArrangement", props.dp("spacing")),
        verticalArrangement = props.verticalArrangement("verticalArrangement", props.dp("runSpacing")),
        itemVerticalAlignment = props.verticalAlignment("itemVerticalAlignment")
    ) {
        renderComposeDslNodes(node.contentNodes, action, path) { base, child -> rowComposeDslModifierResolver(base, child) }
    }
}

@Composable
private fun SliderNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, resolver: ComposeDslModifierResolver) {
    val props = node.props
    val min = props.floatOrNull("min")
    val max = props.floatOrNull("max")
    val value = props.floatOrNull("value")
    val divisions = props.int("divisions", 0)
    if (min == null || max == null || value == null || !min.isFinite() || !max.isFinite() ||
        min >= max || value !in min..max || (props["divisions"] != null && divisions <= 0)) {
        Text("Invalid Slider bounds", color = MaterialTheme.colorScheme.error)
        return
    }
    val change = node.action("onValueChange")
    val finish = node.action("onValueChangeFinished")
    var local by remember(props["key"], min, max) { mutableFloatStateOf(value) }
    var moving by remember(props["key"], min, max) { mutableStateOf(false) }
    val label = props.stringOrNull("label")
    val modifier = applyScopedCommonModifier(Modifier, props, resolver)
    Slider(
        value = if (moving) local else value,
        onValueChange = { next ->
            moving = true
            local = next
            if (change != null) action(change, next)
        },
        onValueChangeFinished = {
            val selected = if (moving) local else value
            moving = false
            if (finish != null) action(finish, selected)
        },
        valueRange = min..max,
        steps = (divisions - 1).coerceAtLeast(0),
        enabled = props.bool("enabled", true) && change != null,
        modifier = if (label == null) modifier else modifier.semantics { contentDescription = label }
    )
}

@Composable
private fun PagerNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    val pages = node.contentNodes
    if (pages.isEmpty()) return
    val selected = node.props.int("currentPage", 0).coerceIn(pages.indices)
    val state = rememberPagerState(initialPage = selected) { pages.size }
    val change by rememberUpdatedState(node.action("onPageChanged"))
    val send by rememberUpdatedState(action)
    val current by rememberUpdatedState(selected)
    LaunchedEffect(state, selected, pages.size) {
        if (state.currentPage != selected) state.scrollToPage(selected)
    }
    LaunchedEffect(state) {
        snapshotFlow { state.settledPage }.distinctUntilChanged().drop(1).collect { index ->
            if (index != current) change?.let { send(it, index) }
        }
    }
    HorizontalPager(state, modifier = applyScopedCommonModifier(Modifier, node.props, resolver)) { index ->
        renderComposeDslNode(pages[index], action, "$path/$index")
    }
}

@Composable
private fun MenuAnchorNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    val select = node.action("onSelect")
    val meta = node.props["items"] as? List<*>
    var expanded by remember(node.props["key"]) { mutableStateOf(false) }
    val tooltip = node.props.stringOrNull("tooltip")
    Box(applyScopedCommonModifier(Modifier, node.props, resolver)) {
        val label = if (tooltip != null) Modifier.semantics { contentDescription = tooltip } else Modifier
        Row(label.clickable(enabled = select != null) { expanded = true }) {
            renderSlotChildren(node, "anchor", action, path, modifierResolver = { base, props -> rowComposeDslModifierResolver(base, props) })
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            node.contentNodes.forEachIndexed { index, child ->
                val info = meta?.getOrNull(index) as? Map<*, *>
                val height = (info?.get("height") as? Number)?.toFloat()?.dp
                if (info?.get("divider") == true) {
                    Box(Modifier.dslSize(height = height ?: 6.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { HorizontalDivider() }
                } else {
                    DropdownMenuItem(
                        text = { renderComposeDslNode(child, action, "$path:menu/$index") },
                        enabled = info?.get("enabled") != false,
                        modifier = Modifier.dslSizeIn(minHeight = height ?: node.props.dp("itemHeight", 32.dp)),
                        onClick = { expanded = false; if (select != null) action(select, index) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TooltipNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
        state = rememberTooltipState(),
        modifier = applyScopedCommonModifier(Modifier, node.props, resolver),
        tooltip = { PlainTooltip { Text(node.props.string("message")) } }
    ) { renderComposeDslNodes(node.contentNodes, action, path) }
}

@Composable
private fun InkNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    val click = node.action("onClick")
    val modifier = applyScopedCommonModifier(Modifier, node.props, resolver).clip(node.props.shapeOrNull() ?: RectangleShape)
    Box(if (click == null) modifier else modifier.clickable { action(click, null) }) {
        renderComposeDslNodes(node.contentNodes, action, path) { base, props -> boxComposeDslModifierResolver(base, props) }
    }
}

@Composable
private fun DecoratorNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    val enabled = node.props.bool("enabled", true)
    OutlinedCard(modifier = applyScopedCommonModifier(Modifier, node.props, resolver)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(node.props.string("label"), style = MaterialTheme.typography.labelSmall,
                color = LocalContentColor.current.copy(alpha = if (enabled) 0.75f else 0.38f))
            renderComposeDslNodes(node.contentNodes, action, path) { base, props -> columnComposeDslModifierResolver(base, props) }
        }
    }
}
