package com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio

import com.ai.assistance.operit.ui.theme.script.ThemeGif
import com.ai.assistance.operit.ui.features.management.settings.components.picker.ColorEditorDialog
import com.ai.assistance.operit.ui.features.management.settings.components.picker.ColorEditorState
import com.ai.assistance.operit.ui.features.management.settings.components.picker.pickerPresets
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.ThemeScriptImage
import java.util.Locale
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import com.ai.assistance.operit.data.theme.script.forMode

internal fun studioHex(value: Int): String = String.format(Locale.ROOT, "#%08X", value)

@Composable
internal fun StudioColorChip(value: Color?, modifier: Modifier = Modifier) {
    Canvas(modifier.size(26.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))) {
        val tile = 5.dp.toPx()
        for (x in 0..(size.width / tile).toInt()) for (y in 0..(size.height / tile).toInt()) drawRect(if ((x + y) % 2 == 0) Color(0xFF686C78) else Color(0xFFADB1BE), Offset(x * tile, y * tile), androidx.compose.ui.geometry.Size(tile, tile))
        if (value != null) drawRect(value)
    }
}

@Composable
internal fun StudioColorRow(state: ThemeStudioState, label: String, field: String, onPick: (String, String, String?) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        for (mode in listOf("light", "dark")) {
            val value = state.color(field, mode)
            val available = state.target.kind != StudioKind.Icon || state.icon(forMode = mode) != null
            Row(Modifier.width(102.dp).padding(start = 4.dp).border(1.dp, if (state.mode == mode) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(8.dp)).clickable(enabled = available) { onPick(field, mode, value) }.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                StudioColorChip(value?.let { Color(android.graphics.Color.parseColor(it)) })
                Text(value?.removePrefix("#") ?: stringResource(if (available) R.string.studio_inherit else R.string.studio_unbound), style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
    HorizontalDivider(color = StudioLine.copy(alpha = .6f))
}

@Composable
internal fun StudioColorHead() {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.studio_color), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.studio_light), Modifier.width(102.dp), style = MaterialTheme.typography.labelSmall)
        Text(stringResource(R.string.studio_dark), Modifier.width(102.dp), style = MaterialTheme.typography.labelSmall)
    }
}

// 保留制作器原有的纸色、墨色和透明色快捷选择。
private val studioPresets = pickerPresets.take(14) + listOf(
    0xFFFFFFFF.toInt(), 0xFFFAF2E1.toInt(), 0xFF556A53.toInt(), 0xFFE2D6EE.toInt(), 0xFF000000.toInt(), 0,
)

@Composable
internal fun StudioColorPicker(
    state: ThemeStudioState?,
    title: String,
    initial: String?,
    seed: Color,
    onChange: (String?) -> Unit,
    onClose: () -> Unit,
    allowInherit: Boolean = true,
) {
    val start = remember(initial, seed) { initial?.let(android.graphics.Color::parseColor) ?: seed.toArgb() }
    val editor = remember(start) { ColorEditorState(start) }
    var chooseSample by remember { mutableStateOf(false) }
    var sample by remember { mutableStateOf<String?>(null) }
    ColorEditorDialog(
        title = title, editor = editor, presets = studioPresets, onDismiss = onClose,
        onSave = { color -> onChange(studioHex(color)); onClose() },
        onInherit = if (allowInherit) ({ onChange(null); onClose() }) else null,
        onSample = if (state != null) ({ chooseSample = true }) else null,
    )
    if (chooseSample && state != null) StudioAssetPicker(state, fontsOnly = false, title = stringResource(R.string.studio_sample_image), onClose = { chooseSample = false }, onChoose = { id -> chooseSample = false; sample = id })
    if (state != null) sample?.let { id -> StudioImageSampler(state.images.getValue(id), onClose = { sample = null }, onPicked = { value -> editor.pickArgb(value); sample = null }) }
}

@Composable
internal fun StudioImageSampler(image: ThemeScriptImage, onClose: () -> Unit, onPicked: (Int) -> Unit) {
    val bitmap = remember(image) { when (image) {
        is ThemeGif -> image.sample()
        is ThemeScriptImage.Bitmap -> image.image.asAndroidBitmap()
        is ThemeScriptImage.Vector -> Bitmap.createBitmap(image.picture.width, image.picture.height, Bitmap.Config.ARGB_8888).also { AndroidCanvas(it).drawPicture(image.picture) }
        is ThemeScriptImage.Font -> error("Cannot sample a font resource")
    } }
    var picked by remember { mutableStateOf<Int?>(null) }
    StudioFullSheet(stringResource(R.string.studio_sample_image), onClose) {
        StudioHint(stringResource(R.string.studio_sample_hint))
        Canvas(Modifier.fillMaxWidth().weight(1f).pointerInput(bitmap) {
            detectTapGestures { point ->
                val scale = min(size.width.toFloat() / bitmap.width, size.height.toFloat() / bitmap.height)
                val left = (size.width - bitmap.width * scale) / 2f; val top = (size.height - bitmap.height * scale) / 2f
                val x = floor((point.x - left) / scale).toInt(); val y = floor((point.y - top) / scale).toInt()
                if (x in 0 until bitmap.width && y in 0 until bitmap.height) picked = bitmap.getPixel(x, y)
            }
        }) {
            val scale = min(size.width / bitmap.width, size.height / bitmap.height)
            val w = (bitmap.width * scale).roundToInt(); val h = (bitmap.height * scale).roundToInt()
            drawImage(bitmap.asImageBitmap(), dstOffset = IntOffset(((size.width - w) / 2f).roundToInt(), ((size.height - h) / 2f).roundToInt()), dstSize = IntSize(w, h))
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StudioColorChip(picked?.let(::Color)); Text(picked?.let(::studioHex).orEmpty(), Modifier.weight(1f))
            Button(onClick = { onPicked(requireNotNull(picked)) }, enabled = picked != null) { Text(stringResource(R.string.studio_use_color)) }
        }
    }
}
