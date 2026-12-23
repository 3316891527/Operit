package com.ai.assistance.operit.ui.features.management.settings.components.picker

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.components.textfield.OKTextField
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.launch

@Composable
internal fun PickerInputs(editor: ColorEditorState) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    Row(
        Modifier.fillMaxWidth().selectableGroup().background(colors.surfaceContainerLowest, RoundedCornerShape(11.dp)).padding(3.dp),
    ) {
        PickerMode.entries.forEach { mode ->
            val selected = editor.mode == mode
            val shape = RoundedCornerShape(8.dp)
            Box(
                Modifier.weight(1f).heightIn(min = 30.dp).clip(shape)
                    .then(if (selected) Modifier.background(colors.primary.copy(alpha = .20f))
                        .border(1.dp, colors.primary.copy(alpha = .48f), shape) else Modifier)
                    .selectable(selected, enabled = editor.valid, role = Role.Tab) { focus.clearFocus(); editor.select(mode) }
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(mode.name, style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) colors.onSurface else colors.onSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    val channels = when (editor.mode) {
        PickerMode.HSV -> listOf(ColorChannel.Hue, ColorChannel.Saturation, ColorChannel.Value)
        PickerMode.RGB -> listOf(ColorChannel.Red, ColorChannel.Green, ColorChannel.Blue)
        PickerMode.HEX -> listOf(ColorChannel.Hex)
    }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        (channels + ColorChannel.Alpha).forEach { channel ->
            key(channel) {
                if (channel == ColorChannel.Hex) HexInput(editor) else NumericChannel(editor, channel)
            }
        }
    }
}

@Composable
private fun NumericChannel(editor: ColorEditorState, channel: ColorChannel) {
    val name = when (channel) {
        ColorChannel.Hue -> stringResource(R.string.picker_hue)
        ColorChannel.Saturation -> stringResource(R.string.picker_saturation)
        ColorChannel.Value -> stringResource(R.string.picker_value)
        ColorChannel.Alpha -> stringResource(R.string.picker_opacity)
        ColorChannel.Red -> "R"
        ColorChannel.Green -> "G"
        ColorChannel.Blue -> "B"
        ColorChannel.Hex -> error("HEX 使用独立输入框")
    }
    val focus = LocalFocusManager.current
    val invalid = editor.invalid(channel)
    val height = with(LocalDensity.current) { maxOf(34.dp, 20.sp.toDp() + 12.dp) }
    val fieldWidth = with(LocalDensity.current) { (68.sp.toDp() + 18.dp).coerceIn(86.dp, 144.dp) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelStrip(editor, channel, name, Modifier.weight(1f).height(height))
        OKTextField(
            value = editor.text(channel), onValueChange = { editor.edit(channel, it) },
            modifier = Modifier.width(fieldWidth).height(height).testTag("picker.field.${channel.name}")
                .semantics { contentDescription = "$name · 0–${channel.maximum}${channel.unit}" }
                .onFocusChanged { if (!it.isFocused) editor.finish(channel) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, textAlign = TextAlign.End, lineHeight = 18.sp),
            shape = RoundedCornerShape(8.dp), isError = invalid, singleLine = true,
            suffix = if (channel.unit.isEmpty()) null else ({ Text(channel.unit, fontSize = 11.sp) }),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (channel.decimal) KeyboardType.Decimal else KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        )
    }
    if (invalid) {
        Text("$name · 0–${channel.maximum}${channel.unit}", color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.labelSmall, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End)
    }
}

@Composable
private fun HexInput(editor: ColorEditorState) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val channel = ColorChannel.Hex
    val invalid = editor.invalid(channel)
    OKTextField(
        value = editor.text(channel), onValueChange = { editor.edit(channel, it) },
        label = { Text("HEX") }, singleLine = true, isError = invalid,
        modifier = Modifier.fillMaxWidth().testTag("picker.field.Hex").onFocusChanged { if (!it.isFocused) editor.finish(channel) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        trailingIcon = {
            Row {
                IconButton(onClick = {
                    scope.launch {
                        val clip = clipboard.getClipEntry()?.clipData ?: return@launch
                        if (clip.itemCount == 0) return@launch
                        val text = clip.getItemAt(0).text?.toString()?.trim() ?: return@launch
                        editor.edit(channel, text)
                        editor.finish(channel)
                    }
                }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.ContentPaste, stringResource(R.string.colorpicker_paste), Modifier.size(18.dp))
                }
                IconButton(onClick = {
                    val hex = colorHex(editor.color.argb)
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("HEX", hex))) }
                }, enabled = !invalid, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.ContentCopy, stringResource(R.string.copy), Modifier.size(18.dp))
                }
            }
        },
    )
    Text("#RGB  ·  #RRGGBB  ·  #AARRGGBB", modifier = Modifier.padding(start = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}
