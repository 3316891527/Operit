package com.ai.assistance.operit.ui.components.textfield

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.material3.TextFieldLabelScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.UiComposable
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Density
import com.ai.assistance.operit.ui.theme.script.text.LocalThemeTextStroke
import com.ai.assistance.operit.ui.theme.script.text.ResolvedThemeTextStroke
import com.ai.assistance.operit.ui.theme.script.text.ThemeBasicTextField

/** 简单表单直接交还字符串，输入法组合仍由原生编辑器管理。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
@UiComposable
internal fun OKTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable @UiComposable (() -> Unit)? = null,
    placeholder: @Composable @UiComposable (() -> Unit)? = null,
    leadingIcon: @Composable @UiComposable (() -> Unit)? = null,
    trailingIcon: @Composable @UiComposable (() -> Unit)? = null,
    prefix: @Composable @UiComposable (() -> Unit)? = null,
    suffix: @Composable @UiComposable (() -> Unit)? = null,
    supportingText: @Composable @UiComposable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = OKTextFieldDefaults.shape,
    colors: TextFieldColors = OKTextFieldDefaults.colors(),
    textStroke: ResolvedThemeTextStroke? = LocalThemeTextStroke.current,
    contentPadding: PaddingValues = OKTextFieldDefaults.padding,
) {
    OKTextFieldDecoration(
        modifier = modifier, enabled = enabled, isError = isError,
        attachedLabel = label != null, hasSupportingText = supportingText != null,
        interactionSource = interactionSource, textStyle = textStyle, shape = shape, colors = colors,
    ) { fieldModifier, fieldStyle, source, container ->
        ThemeBasicTextField(
            value = value, onValueChange = onValueChange, modifier = fieldModifier,
            enabled = enabled, readOnly = readOnly, textStyle = fieldStyle,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
            singleLine = singleLine, maxLines = maxLines, minLines = minLines,
            visualTransformation = visualTransformation, interactionSource = source,
            cursorBrush = SolidColor(if (isError) colors.errorCursorColor else colors.cursorColor),
            textStroke = textStroke,
            decorationBox = { inner ->
                OutlinedTextFieldDefaults.DecorationBox(
                    value = value, innerTextField = inner, enabled = enabled,
                    singleLine = singleLine, visualTransformation = visualTransformation,
                    interactionSource = source, isError = isError, label = label,
                    placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
                    prefix = prefix, suffix = suffix, supportingText = supportingText, colors = colors,
                    contentPadding = contentPadding, container = container,
                )
            },
        )
    }
}

/** 保留调用方持有的选区、组合范围和视觉转换，不转换成字符串回写。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
@UiComposable
internal fun OKTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable @UiComposable (() -> Unit)? = null,
    placeholder: @Composable @UiComposable (() -> Unit)? = null,
    leadingIcon: @Composable @UiComposable (() -> Unit)? = null,
    trailingIcon: @Composable @UiComposable (() -> Unit)? = null,
    prefix: @Composable @UiComposable (() -> Unit)? = null,
    suffix: @Composable @UiComposable (() -> Unit)? = null,
    supportingText: @Composable @UiComposable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = OKTextFieldDefaults.shape,
    colors: TextFieldColors = OKTextFieldDefaults.colors(),
    textStroke: ResolvedThemeTextStroke? = LocalThemeTextStroke.current,
) {
    OKTextFieldDecoration(
        modifier = modifier, enabled = enabled, isError = isError,
        attachedLabel = label != null, hasSupportingText = supportingText != null,
        interactionSource = interactionSource, textStyle = textStyle, shape = shape, colors = colors,
    ) { fieldModifier, fieldStyle, source, container ->
        ThemeBasicTextField(
            value = value, onValueChange = onValueChange, modifier = fieldModifier,
            enabled = enabled, readOnly = readOnly, textStyle = fieldStyle,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
            singleLine = singleLine, maxLines = maxLines, minLines = minLines,
            visualTransformation = visualTransformation, interactionSource = source,
            cursorBrush = SolidColor(if (isError) colors.errorCursorColor else colors.cursorColor),
            textStroke = textStroke,
            decorationBox = { inner ->
                OutlinedTextFieldDefaults.DecorationBox(
                    value = value.text, innerTextField = inner, enabled = enabled,
                    singleLine = singleLine, visualTransformation = visualTransformation,
                    interactionSource = source, isError = isError, label = label,
                    placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
                    prefix = prefix, suffix = suffix, supportingText = supportingText, colors = colors,
                    contentPadding = OKTextFieldDefaults.padding, container = container,
                )
            },
        )
    }
}

/** 状态式表单沿用外部编辑状态与滚动位置，装饰和输入共享同一输出转换。 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
@UiComposable
internal fun OKTextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    labelPosition: TextFieldLabelPosition = TextFieldLabelPosition.Attached(),
    label: @Composable @UiComposable (TextFieldLabelScope.() -> Unit)? = null,
    placeholder: @Composable @UiComposable (() -> Unit)? = null,
    leadingIcon: @Composable @UiComposable (() -> Unit)? = null,
    trailingIcon: @Composable @UiComposable (() -> Unit)? = null,
    prefix: @Composable @UiComposable (() -> Unit)? = null,
    suffix: @Composable @UiComposable (() -> Unit)? = null,
    supportingText: @Composable @UiComposable (() -> Unit)? = null,
    isError: Boolean = false,
    inputTransformation: InputTransformation? = null,
    outputTransformation: OutputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.Default,
    onTextLayout: (Density.(getResult: () -> TextLayoutResult?) -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(),
    shape: Shape = OKTextFieldDefaults.shape,
    colors: TextFieldColors = OKTextFieldDefaults.colors(),
    contentPadding: PaddingValues = OKTextFieldDefaults.padding,
    interactionSource: MutableInteractionSource? = null,
    textStroke: ResolvedThemeTextStroke? = LocalThemeTextStroke.current,
) {
    OKTextFieldDecoration(
        modifier = modifier, enabled = enabled, isError = isError,
        attachedLabel = label != null && labelPosition !is TextFieldLabelPosition.Above,
        hasSupportingText = supportingText != null,
        interactionSource = interactionSource, textStyle = textStyle, shape = shape, colors = colors,
    ) { fieldModifier, fieldStyle, source, container ->
        ThemeBasicTextField(
            state = state, modifier = fieldModifier,
            enabled = enabled, readOnly = readOnly, textStyle = fieldStyle,
            inputTransformation = inputTransformation, outputTransformation = outputTransformation,
            keyboardOptions = keyboardOptions, onKeyboardAction = onKeyboardAction,
            lineLimits = lineLimits, onTextLayout = onTextLayout, scrollState = scrollState,
            interactionSource = source,
            cursorBrush = SolidColor(if (isError) colors.errorCursorColor else colors.cursorColor),
            textStroke = textStroke,
            decorator = OutlinedTextFieldDefaults.decorator(
                state = state, enabled = enabled, lineLimits = lineLimits,
                outputTransformation = outputTransformation, interactionSource = source,
                labelPosition = labelPosition, label = label, placeholder = placeholder,
                leadingIcon = leadingIcon, trailingIcon = trailingIcon, prefix = prefix,
                suffix = suffix, supportingText = supportingText, isError = isError,
                colors = colors, contentPadding = contentPadding, container = container,
            ),
        )
    }
}
