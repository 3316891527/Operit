package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import com.ai.assistance.operit.ui.common.icons.ImageAssetLoader
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SelectableNode(node: ToolPkgComposeDslNode, resolver: ComposeDslModifierResolver) {
    SelectionContainer(applyScopedCommonModifier(Modifier, node.props, resolver)) {
        Text(node.props.string("text"), style = node.props.resolvedTextStyle("style", includeColor = true),
            maxLines = node.props.int("maxLines", Int.MAX_VALUE).coerceAtLeast(1),
            softWrap = node.props.bool("softWrap", true), overflow = node.props.textOverflow("overflow"))
    }
}

internal fun composeTextAlignment(token: String): TextAlign? = when (token.lowercase()) {
    "start" -> TextAlign.Start
    "end" -> TextAlign.End
    "center" -> TextAlign.Center
    "justify" -> TextAlign.Justify
    "left" -> TextAlign.Left
    "right" -> TextAlign.Right
    else -> null
}

@Composable
internal fun StyledTextNode(node: ToolPkgComposeDslNode, resolver: ComposeDslModifierResolver, code: Boolean) {
    val props = node.props
    val parts = props[if (code) "emphasis" else "spans"] as? List<*>
    val text = AnnotatedString.Builder()
    val source = props["text"] as? String ?: ""
    if (code) text.append(source)
    for (raw in parts.orEmpty()) {
        if (raw !is Map<*, *>) continue
        val span = raw.entries.associate { it.key.toString() to it.value }
        if (code) {
            val start = span.int("start", -1)
            val end = span.int("end", -1)
            if (start < 0 || end < start || end > source.length) {
                Text("Invalid CodeText emphasis", color = MaterialTheme.colorScheme.error)
                return
            }
            text.addStyle(SpanStyle(background = span.colorOrNull("color") ?: Color.Unspecified,
                fontWeight = span.fontWeightOrNull("fontWeight")), start, end)
        } else {
            val run = span.resolvedTextStyle("style", includeColor = true).toSpanStyle()
            text.pushStyle(run.copy(background = span.colorOrNull("textBackgroundColor") ?: Color.Unspecified))
            text.append(span["text"] as? String ?: "")
            text.pop()
        }
    }
    val style = props.resolvedTextStyle("style", includeColor = true)
    Text(text.toAnnotatedString(), modifier = applyScopedCommonModifier(Modifier, props, resolver),
        style = if (code && style.fontFamily == null) style.copy(fontFamily = FontFamily.Monospace) else style,
        softWrap = props.bool("softWrap", true), maxLines = props.int("maxLines", Int.MAX_VALUE).coerceAtLeast(1),
        overflow = props.textOverflow("overflow"))
}

/** 二代此组件展示只读内容，不把插件传入的文件路径当成设备文件读取。 */
@Composable
internal fun CodeViewerNode(node: ToolPkgComposeDslNode, action: (String, Any?) -> Unit, path: String, resolver: ComposeDslModifierResolver) {
    val props = node.props
    val wrap = props.bool("wrapToViewport", true)
    val pan = props.bool("panEnabled", true)
    val low = props.floatOrNull("minScale")?.coerceAtLeast(0.1f) ?: 0.6f
    val high = maxOf(low, props.floatOrNull("maxScale") ?: 2.5f)
    var zoom by remember(props["key"], props["scale"], low, high) {
        mutableFloatStateOf((props.floatOrNull("scale") ?: 1f).coerceIn(low, high))
    }
    val modifier = applyScopedCommonModifier(Modifier, props, resolver)
    val style = props.resolvedTextStyle("style", includeColor = true).copy(
        fontFamily = props.fontFamilyOrNull("fontFamily") ?: FontFamily.Monospace,
        fontSize = ((props.floatOrNull("fontSize") ?: 13f) * zoom).sp
    )
    val source = props["text"] as? String ?: ""
    val numbered = props.bool("showLineNumbers", true)
    val displayed = remember(source, numbered) {
        if (!numbered) source else source.lineSequence().mapIndexed { i, line -> "${i + 1}  $line" }.joinToString("\n")
    }
    val gestures = if (pan) Modifier.pointerInput(low, high) {
        detectTransformGestures { _, _, change, _ -> zoom = (zoom * change).coerceIn(low, high) }
    } else Modifier
    BoxWithConstraints(modifier.then(gestures)) {
        val horizontal = if (pan && !wrap && constraints.hasBoundedWidth) Modifier.horizontalScroll(rememberScrollState()) else Modifier
        if (node.contentNodes.isNotEmpty()) {
            // 嵌套懒列表保留有限高度；不对已有列表再套纵向滚动。
            val width = props.floatOrNull("contentWidth")
            val outer = if (!wrap && width != null) horizontal.dslSize(width = (width * zoom).dp) else Modifier
            Box(outer) { renderComposeDslNodes(node.contentNodes, action, path) }
        } else {
            val vertical = if (pan && constraints.hasBoundedHeight) Modifier.verticalScroll(rememberScrollState()) else Modifier
            SelectionContainer(vertical.then(horizontal)) { Text(displayed, style = style, softWrap = wrap) }
        }
    }
}

@Composable
internal fun SvgNode(node: ToolPkgComposeDslNode, resolver: ComposeDslModifierResolver) {
    val props = node.props
    val source = props.string("source")
    val tint = props.colorOrNull("tint")
    BoxWithConstraints(applyScopedCommonModifier(Modifier, props, resolver)) {
        val natural = with(LocalDensity.current) { 24.dp.roundToPx() }
        val size = when {
            constraints.hasBoundedWidth && constraints.hasBoundedHeight -> maxOf(constraints.maxWidth, constraints.maxHeight)
            constraints.hasBoundedWidth -> constraints.maxWidth
            constraints.hasBoundedHeight -> constraints.maxHeight
            else -> natural
        }.coerceIn(1, 2048)
        key(source, size) {
            val bitmap by produceState<Result<ImageBitmap>?>(null) {
                value = withContext(Dispatchers.Default) {
                    try {
                        val asset = source.byteInputStream().use { ImageAssetLoader.readSvg(it) }
                        Result.success(asset.renderFitted(size).asImageBitmap())
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                }
            }
            val result = bitmap
            if (result != null) {
                val image = result.getOrNull()
                if (image == null) Text("Invalid SVG", color = MaterialTheme.colorScheme.error)
                else Image(image, contentDescription = null, colorFilter = tint?.let { ColorFilter.tint(it) })
            }
        }
    }
}
