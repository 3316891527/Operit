package com.ai.assistance.operit.ui.components.textfield

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.UiComposable
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R

/**
 * 由同一个交互源驱动原生编辑、浮动标签与轮廓。焦点切换只改变绘制，不替换编辑节点。
 * 浮动标签的缺口只裁轮廓，底色单独绘制，避免透明背景下出现一块被挖空的色块。
 */
@Composable
@UiComposable
internal fun OKTextFieldDecoration(
    modifier: Modifier,
    enabled: Boolean,
    isError: Boolean,
    attachedLabel: Boolean,
    hasSupportingText: Boolean,
    interactionSource: MutableInteractionSource?,
    textStyle: TextStyle,
    shape: Shape,
    colors: TextFieldColors,
    content: @Composable @UiComposable (
        fieldModifier: Modifier,
        fieldStyle: TextStyle,
        source: MutableInteractionSource,
        container: @Composable @UiComposable () -> Unit,
    ) -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val foreground = textStyle.color.takeOrElse {
        when {
            !enabled -> colors.disabledTextColor
            isError -> colors.errorTextColor
            focused -> colors.focusedTextColor
            else -> colors.unfocusedTextColor
        }
    }
    val fill = when {
        !enabled -> colors.disabledContainerColor
        isError -> colors.errorContainerColor
        focused -> colors.focusedContainerColor
        else -> colors.unfocusedContainerColor
    }
    val outline = when {
        !enabled -> colors.disabledIndicatorColor
        isError -> colors.errorIndicatorColor
        focused -> colors.focusedIndicatorColor
        else -> colors.unfocusedIndicatorColor
    }
    val labelSpace = if (attachedLabel) {
        val height = MaterialTheme.typography.bodySmall.lineHeight
        val top = with(LocalDensity.current) { (if (height.isSp) height else 16.sp).toDp() / 2 }
        Modifier.semantics(mergeDescendants = true) {}.padding(top = top)
    } else Modifier
    val validation = if (isError) {
        val message = stringResource(R.string.error_title)
        Modifier.semantics { error(message) }
    } else Modifier

    // 提示或错误文字位于容器之外。只在需要时记录真实容器高度，不假定提示为单行。
    val fieldHeight = if (attachedLabel && hasSupportingText) remember { mutableIntStateOf(0) } else null
    val background = when {
        !attachedLabel -> Modifier
        fieldHeight == null -> Modifier.background(fill, shape)
        else -> Modifier.drawWithCache {
            val area = Size(size.width, fieldHeight.intValue.toFloat().coerceAtMost(size.height))
            val mask = shape.createOutline(area, layoutDirection, this)
            onDrawBehind { drawOutline(mask, fill) }
        }
    }
    val fieldModifier = modifier.then(labelSpace).then(validation).defaultMinSize(
        minWidth = OutlinedTextFieldDefaults.MinWidth,
        minHeight = OutlinedTextFieldDefaults.MinHeight,
    ).then(background)
    CompositionLocalProvider(LocalTextSelectionColors provides colors.textSelectionColors) {
        content(fieldModifier, textStyle.merge(TextStyle(color = foreground)), source) {
            val borderColor by animateColorAsState(outline, tween(170), label = "OKTextFieldBorder")
            val container = when {
                !attachedLabel -> Modifier.background(fill, shape)
                fieldHeight != null -> Modifier.onSizeChanged { fieldHeight.intValue = it.height }
                else -> Modifier
            }
            val thickness = if (enabled && focused) 1.5.dp else 1.dp
            Box(if (borderColor.alpha == 0f) container else container.border(thickness, borderColor, shape))
        }
    }
}
