package com.ai.assistance.operit.ui.features.management.settings.components.picker

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.isHighContrast
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptSurface
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.themeScriptFill
import com.ai.assistance.operit.ui.theme.script.themeScriptShape
import kotlin.math.roundToInt

internal val pickerPresets = listOf(
    0xFFFF2540, 0xFFE71176, 0xFF9C27B0, 0xFF673AB7, 0xFF4052B5,
    0xFF1976D2, 0xFF03A9F4, 0xFF00BCD4, 0xFF00897B, 0xFF00A444,
    0xFF70B52B, 0xFFCDCF00, 0xFFFFCE00, 0xFFFFAE00, 0xFFFF8800,
    0xFFFF4400, 0xFF78554C, 0xFF526F7B, 0xFF111827, 0xFFFFFFFF,
).map { it.toInt() }

@Composable
internal fun ColorEditorDialog(
    title: String,
    editor: ColorEditorState,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
    recentColors: List<Int> = emptyList(),
    presets: List<Int> = pickerPresets,
    onInherit: (() -> Unit)? = null,
    onSample: (() -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = themeScriptShape("dialog", RoundedCornerShape(20.dp))
        val surface = themeScriptFill("dialog", MaterialTheme.colorScheme.surfaceContainer)
        BoxWithConstraints(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp).widthIn(max = 356.dp).fillMaxWidth()
                .clip(shape).background(surface),
        ) {
            val planeHeight = (maxWidth * .38f).coerceIn(96.dp, 144.dp).coerceAtMost(maxHeight * .28f)
            ThemeScriptSurface("dialog", drawFill = false, originalShape = shape) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.Close, stringResource(R.string.close), Modifier.size(20.dp))
                        }
                    }
                    // 键盘或横屏缩小时只有中间内容滚动，取消、保存不跟随色板滑走。
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        ColorSummary(editor)
                        Spacer(Modifier.height(10.dp))
                        PickerPlane(editor, planeHeight)
                        PickerInputs(editor)
                        Swatches(editor, presets, recentColors)
                        if (onSample != null) {
                            TextButton(onClick = onSample) { Text(stringResource(R.string.studio_sample_image)) }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    ) {
                        if (onInherit != null) {
                            TextButton(onClick = onInherit, modifier = Modifier.weight(1f, fill = false)) {
                                Text(stringResource(R.string.studio_inherit))
                            }
                        }
                        TextButton(onClick = onDismiss, modifier = Modifier.weight(1f, fill = false)) {
                            Text(stringResource(R.string.colorpicker_cancel))
                        }
                        Button(
                            onClick = { if (editor.valid) onSave(editor.color.argb) }, enabled = editor.valid,
                            modifier = Modifier.testTag("picker.save"), contentPadding = PaddingValues(horizontal = 22.dp),
                        ) { Text(stringResource(R.string.save)) }
                    }
                }
            }
        }
    }
}

private fun ink(color: Color): Color = if (color.luminance() > .179f) Color.Black else Color.White

@Composable
private fun ColorSummary(editor: ColorEditorState) {
    val color = editor.color
    val fill = Color(color.argb)
    val original = Color(editor.initial.argb)
    val bg = MaterialTheme.colorScheme.surfaceContainer
    val shown = fill.compositeOver(bg)
    val foreground = ink(shown)
    val focus = LocalFocusManager.current
    val reset = stringResource(R.string.reset) + " · " + colorHex(editor.initial.argb)
    val caption = if (editor.mode == PickerMode.HSV) {
        "H ${color.hue.roundToInt()}°  ·  S ${(color.saturation * 100).roundToInt()}%  ·  V ${(color.value * 100).roundToInt()}%"
    } else "R ${color.red}  ·  G ${color.green}  ·  B ${color.blue}"
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(11.dp))) {
        Box(
            Modifier.width(42.dp).fillMaxHeight().testTag("picker.reset").clickable(role = Role.Button) {
                focus.clearFocus()
                editor.pick(editor.initial)
            }, contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.matchParentSize()) {
                if (original.alpha < 1f) checkerboard()
                drawRect(original)
            }
            Icon(Icons.AutoMirrored.Filled.Undo, reset, Modifier.size(18.dp), tint = ink(original.compositeOver(Color.LightGray)))
        }
        Row(
            Modifier.weight(1f).background(shown).padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(colorHex(color.argb), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, color = foreground)
                Text(caption, fontSize = 11.sp, lineHeight = 16.sp, color = foreground.copy(alpha = .86f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                stringResource(if (isHighContrast(shown)) R.string.colorpicker_high_contrast else R.string.colorpicker_low_contrast),
                Modifier.widthIn(max = 76.dp).background(foreground.copy(alpha = .12f), CircleShape)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                color = foreground, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Swatches(editor: ColorEditorState, presets: List<Int>, recentColors: List<Int>) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    var recent by remember { mutableStateOf(false) }
    val showRecent = recent && recentColors.isNotEmpty()
    val swatches = remember(showRecent, recentColors, presets) { if (showRecent) recentColors.take(14) else presets }
    // 绝大多数拖动帧都不命中色块，不让整组预设跟随手势重复排版。
    val selectedIndex by remember(editor, swatches) { derivedStateOf { swatches.indexOf(editor.color.argb) } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            val options = if (recentColors.isEmpty()) listOf(false) else listOf(false, true)
            options.forEach { history ->
                val active = history == showRecent
                Text(
                    stringResource(if (history) R.string.colorpicker_recently_used else R.string.picker_presets),
                    modifier = Modifier.weight(1f, fill = false).selectable(active, role = Role.Tab) { recent = history }
                        .padding(top = 12.dp, end = 14.dp, bottom = 7.dp),
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) colors.onSurface else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(swatches.size.toString(), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            showRecent -> 7
            maxWidth < 246.dp -> 5
            else -> 10
        }
        val cell = maxWidth / columns
        Column {
            swatches.chunked(columns).forEachIndexed { line, row ->
                Row {
                    row.forEachIndexed { index, argb ->
                        val selected = line * columns + index == selectedIndex
                        val shape = RoundedCornerShape(6.dp)
                        Box(
                            Modifier.size(cell, minOf(cell, 34.dp)).clip(shape)
                                .semantics { contentDescription = colorHex(argb) }
                                .selectable(selected, role = Role.Button) { focus.clearFocus(); editor.pickArgb(argb) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size((cell - 5.dp).coerceIn(0.dp, 25.dp)).clip(shape)
                                    .border(1.dp, colors.outlineVariant.copy(alpha = .36f), shape),
                                contentAlignment = Alignment.Center,
                            ) {
                                val fill = Color(argb)
                                Canvas(Modifier.matchParentSize()) {
                                    if (fill.alpha < 1f) checkerboard()
                                    drawRect(fill)
                                }
                                if (selected) Icon(Icons.Default.Check, null, Modifier.size(15.dp), tint = ink(fill.compositeOver(Color.LightGray)))
                            }
                        }
                    }
                }
            }
        }
    }
}
