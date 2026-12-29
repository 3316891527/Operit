package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import com.ai.assistance.operit.core.tools.packTool.uidsl.ComposeDslViewportSpec
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslParser
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate

/** 保留完整可滚动长度，只有位于脚本窗口内的项目才具有真实子树与动作。 */
@Composable
internal fun RenderComposeViewport(
    node: ToolPkgComposeDslNode,
    onAction: (String, Any?) -> Unit,
    nodePath: String,
    resolver: ComposeDslModifierResolver,
    horizontal: Boolean
) {
    val props = node.props
    val spec = ComposeDslViewportSpec.parse(props["viewport"], node.children.size)
    if (spec == null) {
        Text("Invalid Compose lazy viewport", color = MaterialTheme.colorScheme.error)
        return
    }
    val state = rememberComposeDslLazyListState(nodePath, node.type, props["key"])
    val window = LocalWindowInfo.current
    // 同向滚动嵌套时，父级传入无限约束。以当前窗口为测量上限，不展开整个数据集。
    val modifier = applyScopedCommonModifier(Modifier, props, resolver).layout { measurable, constraints ->
        val bounded = when {
            horizontal && !constraints.hasBoundedWidth ->
                constraints.copy(maxWidth = window.containerSize.width.coerceAtLeast(constraints.minWidth))
            !horizontal && !constraints.hasBoundedHeight ->
                constraints.copy(maxHeight = window.containerSize.height.coerceAtLeast(constraints.minHeight))
            else -> constraints
        }
        val child = measurable.measure(bounded)
        layout(child.width, child.height) { child.place(0, 0) }
    }
    val padding = props.paddingValuesOrNull("contentPadding") ?: PaddingValues(0.dp)
    val spacing = props.dp("spacing")
    val extent = spec.extent.dp
    val callback by rememberUpdatedState(LocalComposeDslSuspendingActionHandler.current)
    val current by rememberUpdatedState(spec)
    // 等待上一次派发完成。快速滑动期间只保留最后一个窗口，不向已换代的动作发送旧区间。
    LaunchedEffect(state) {
        fun request(): Map<String, Int>? {
            val visible = state.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) return null
            return current.request(visible.first().index, visible.last().index + 1)
        }
        snapshotFlow { request() }.conflate().collect { range ->
            if (range != null && range == request()) callback(current.action, range)
        }
    }
    val item: @Composable (Int) -> Unit = { index ->
        val child = spec.childIndex(index)?.let { node.children[it] }
        val bounds = if (horizontal) Modifier.dslSize(width = extent) else Modifier.dslSize(height = extent)
        if (child == null) {
            Spacer(bounds)
        } else {
            val sized = if (index < spec.prefix || spec.variable) Modifier else bounds
            Box(sized) {
                key(child.props["key"], index) { renderComposeDslNode(child, onAction, "$nodePath/$index") }
            }
        }
    }
    if (horizontal) {
        LazyRow(modifier, state, contentPadding = padding, horizontalArrangement = props.horizontalArrangement("horizontalArrangement", spacing)) {
            items(spec.size) { item(it) }
        }
    } else {
        LazyColumn(modifier, state, contentPadding = padding, verticalArrangement = props.verticalArrangement("verticalArrangement", spacing)) {
            items(spec.size) { item(it) }
        }
    }
}

internal fun composeDslKeyboardOptions(props: Map<String, Any?>): KeyboardOptions {
    val action = when (props.string("imeAction").lowercase()) {
        "done" -> ImeAction.Done
        "next" -> ImeAction.Next
        "previous" -> ImeAction.Previous
        "search" -> ImeAction.Search
        "send" -> ImeAction.Send
        "go" -> ImeAction.Go
        "none", "newline" -> ImeAction.None
        else -> return KeyboardOptions.Default
    }
    return KeyboardOptions.Default.copy(imeAction = action)
}

internal fun composeDslKeyboardActions(props: Map<String, Any?>, submit: (String) -> Unit): KeyboardActions {
    val action = ToolPkgComposeDslParser.extractActionId(props["onSubmitted"]) ?: return KeyboardActions.Default
    return KeyboardActions(
        onDone = { submit(action) }, onGo = { submit(action) }, onNext = { submit(action) },
        onPrevious = { submit(action) }, onSearch = { submit(action) }, onSend = { submit(action) }
    )
}
