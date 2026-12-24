package com.ai.assistance.operit.ui.common.a2ui

import androidx.a2ui.compose.runtime.*
import androidx.a2ui.compose.ui.A2uiComponent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 使用相对方向，跟随宿主的布局方向，而不是固定物理左右。 */
internal fun cardLayerAlignment(token: String): Alignment = when (token) {
    "topStart" -> Alignment.TopStart
    "topCenter" -> Alignment.TopCenter
    "topEnd" -> Alignment.TopEnd
    "centerStart" -> Alignment.CenterStart
    "center" -> Alignment.Center
    "centerEnd" -> Alignment.CenterEnd
    "bottomStart" -> Alignment.BottomStart
    "bottomCenter" -> Alignment.BottomCenter
    "bottomEnd" -> Alignment.BottomEnd
    else -> error("Invalid layer alignment")
}

internal object CardStack : A2uiComponent {
    override val name = "Stack"
    override val description = "Overlapping components in back-to-front order."
    private val children = A2uiProperty.childList("children", required = true)
    override val properties = listOf(children)

    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        val refs = properties.bindChildReferences(children).orEmpty()
        CompositionLocalProvider(LocalCardRowFill provides null) {
            Box(modifier) {
                refs.forEach { ref ->
                    key(ref.id, ref.baseDataPath) {
                        // 每个引用占一个布局节点，避免复合内容被拆成多个互相遮挡的层。
                        when (val state = observeA2uiComponentState(ref)) {
                            is A2uiComponentState.Success -> {
                                val model = state.component
                                val placement = if (model.type == CardLayer.name) {
                                    Modifier.align(cardLayerAlignment(requireNotNull(model.properties[CardLayer.align])))
                                } else Modifier
                                Box(placement) { A2uiComponent(model) }
                            }
                            is A2uiComponentState.Error -> LaunchedEffect(state.exception) { reportError(state.exception) }
                            A2uiComponentState.Loading -> Unit
                        }
                    }
                }
            }
        }
    }
}

internal object CardLayer : A2uiComponent {
    override val name = "Layer"
    override val description = "One aligned direct child of a Stack."
    val align = A2uiProperty.string("align", required = true)
    private val child = A2uiProperty.string("child", required = true)
    override val properties = listOf(align, child)

    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        CompositionLocalProvider(LocalCardRowItem provides true) {
            Box(modifier) { CardChild(requireNotNull(properties[child])) }
        }
    }
}

// 列宽由当前表格传入。复用同一行声明时，宽度不会写回节点或影响其他表格。
internal val LocalCardTableWidths = compositionLocalOf<List<Int>> { error("TableRow requires Table") }

internal object CardTableRow : A2uiComponent {
    override val name = "TableRow"
    override val description = "One component per column of a Table."
    private val children = A2uiProperty.childList("children", required = true)
    override val properties = listOf(children)

    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        val widths = LocalCardTableWidths.current
        val refs = properties.bindChildReferences(children).orEmpty()
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            refs.forEachIndexed { index, ref ->
                key(ref.id, ref.baseDataPath) {
                    Box(Modifier.width(widths[index].dp).padding(8.dp)) { CardChild(ref.id) }
                }
            }
        }
    }
}
