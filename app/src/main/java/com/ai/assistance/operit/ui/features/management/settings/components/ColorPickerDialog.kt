package com.ai.assistance.operit.ui.features.management.settings.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.management.settings.components.picker.ColorEditorDialog
import com.ai.assistance.operit.ui.features.management.settings.components.picker.ColorEditorState

@Composable
fun ColorPickerDialog(
    showColorPicker: Boolean,
    currentColorPickerMode: String,
    primaryColorInput: Int,
    secondaryColorInput: Int,
    cursorUserBubbleColorInput: Int,
    bubbleUserBubbleColorInput: Int,
    bubbleAiBubbleColorInput: Int,
    bubbleUserTextColorInput: Int,
    bubbleAiTextColorInput: Int,
    recentColors: List<Int>,
    onColorSelected:
            (
                    primaryColor: Int?,
                    secondaryColor: Int?,
                    cursorUserBubbleColor: Int?,
                    bubbleUserBubbleColor: Int?,
                    bubbleAiBubbleColor: Int?,
                    bubbleUserTextColor: Int?,
                    bubbleAiTextColor: Int?
            ) -> Unit,
    onDismiss: () -> Unit,
    titleOverride: String? = null,
    thinkingParticleColorInput: Int = Color.White.toArgb(),
    onSimpleColorSelected: ((Int) -> Unit)? = null,
) {
    if (!showColorPicker) return

    val (initial, title) = when (currentColorPickerMode) {
        "primary" -> primaryColorInput to R.string.colorpicker_select_primary
        "secondary" -> secondaryColorInput to R.string.colorpicker_select_secondary
        "thinkingParticle" -> thinkingParticleColorInput to R.string.colorpicker_select_thinking_particle
        "cursorUserBubble" -> cursorUserBubbleColorInput to R.string.colorpicker_select_cursor_user_bubble
        "bubbleUserBubble" -> bubbleUserBubbleColorInput to R.string.colorpicker_select_bubble_user_bubble
        "bubbleAiBubble" -> bubbleAiBubbleColorInput to R.string.colorpicker_select_bubble_ai_bubble
        "bubbleUserText" -> bubbleUserTextColorInput to R.string.colorpicker_select_bubble_user_text
        "bubbleAiText" -> bubbleAiTextColorInput to R.string.colorpicker_select_bubble_ai_text
        else -> error("未知的取色目标：$currentColorPickerMode")
    }
    val editor = remember(currentColorPickerMode, initial) { ColorEditorState(initial) }
    ColorEditorDialog(
        title = titleOverride ?: stringResource(title), editor = editor,
        recentColors = recentColors, onDismiss = onDismiss,
        onSave = { newColor ->
            when (currentColorPickerMode) {
                "primary" -> onColorSelected(newColor, null, null, null, null, null, null)
                "secondary" -> onColorSelected(null, newColor, null, null, null, null, null)
                "cursorUserBubble" ->
                    onColorSelected(null, null, newColor, null, null, null, null)
                "bubbleUserBubble" ->
                    onColorSelected(null, null, null, newColor, null, null, null)
                "bubbleAiBubble" ->
                    onColorSelected(null, null, null, null, newColor, null, null)
                "bubbleUserText" ->
                    onColorSelected(null, null, null, null, null, newColor, null)
                "bubbleAiText" ->
                    onColorSelected(null, null, null, null, null, null, newColor)
                "thinkingParticle" -> onSimpleColorSelected?.invoke(newColor)
            }
            onDismiss()
        },
    )
}
