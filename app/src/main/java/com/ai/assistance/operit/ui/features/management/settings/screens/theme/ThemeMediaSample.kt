package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.management.settings.sections.activePair
import com.ai.assistance.operit.ui.features.management.settings.sections.themeHex
import com.ai.assistance.operit.ui.features.management.settings.sections.withPair
import com.ai.assistance.operit.ui.theme.script.ThemeScriptAlertDialog as AlertDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.logging.AppLogger
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class SampleFrame(val image: Bitmap, val candidates: List<Int>)

// 限制解码尺寸，禁止把原视频和原图像素保存在编辑记录中。
private fun loadFrame(context: Context, source: String, video: Boolean): Bitmap {
    val uri = Uri.parse(source)
    require(uri.scheme == "file" || uri.scheme == "content")
    if (video) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, uri)
            if (Build.VERSION.SDK_INT >= 27) {
                val width = requireNotNull(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)).toInt()
                val height = requireNotNull(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)).toInt()
                val factor = 480f / maxOf(width, height).coerceAtLeast(480)
                return requireNotNull(reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    (width * factor).roundToInt().coerceAtLeast(1), (height * factor).roundToInt().coerceAtLeast(1)))
            }
            val frame = requireNotNull(reader.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC))
            val factor = 480f / maxOf(frame.width, frame.height).coerceAtLeast(480)
            return Bitmap.createScaledBitmap(frame, (frame.width * factor).roundToInt().coerceAtLeast(1),
                (frame.height * factor).roundToInt().coerceAtLeast(1), true).also { if (it !== frame) frame.recycle() }
        } finally { reader.release() }
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    fun decode(): Bitmap? = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    decode()
    require(options.outWidth > 0 && options.outHeight > 0)
    options.inSampleSize = 1
    options.inJustDecodeBounds = false
    options.inPreferredConfig = Bitmap.Config.ARGB_8888
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 640) options.inSampleSize *= 2
    return requireNotNull(decode())
}

internal fun themeCandidates(pixels: IntArray): List<Int> {
    val bins = Array(512) { IntArray(4) }
    for (pixel in pixels) {
        if ((pixel ushr 24) < 128) continue
        val r = pixel ushr 16 and 255
        val g = pixel ushr 8 and 255
        val b = pixel and 255
        val bin = bins[(r shr 5) * 64 + (g shr 5) * 8 + (b shr 5)]
        bin[0]++; bin[1] += r; bin[2] += g; bin[3] += b
    }
    val chosen = mutableListOf<Int>()
    for (bin in bins.filter { it[0] > 0 }.sortedByDescending { it[0] }) {
        val r = bin[1] / bin[0]; val g = bin[2] / bin[0]; val b = bin[3] / bin[0]
        val same = chosen.any {
            val dr = (it ushr 16 and 255) - r
            val dg = (it ushr 8 and 255) - g
            val db = (it and 255) - b
            dr * dr + dg * dg + db * db < 36 * 36
        }
        if (!same) chosen.add((255 shl 24) or (r shl 16) or (g shl 8) or b)
        if (chosen.size == 6) break
    }
    return chosen
}

@Composable
private fun WithFrame(uri: String, video: Boolean, sample: Boolean, content: @Composable (SampleFrame) -> Unit) {
    val context = LocalContext.current
    var result by remember(uri, video) { mutableStateOf<SampleFrame?>(null) }
    var failed by remember(uri, video) { mutableStateOf(false) }
    LaunchedEffect(uri, video, sample) {
        try {
            result = withContext(Dispatchers.IO) {
                val bitmap = loadFrame(context, uri, video)
                val colors = if (sample) {
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    themeCandidates(pixels)
                } else emptyList()
                SampleFrame(bitmap, colors)
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            AppLogger.e("ThemeSettings", "读取主题背景缩略图失败", error)
            failed = true
        }
    }
    val image = result
    when {
        failed -> Text(stringResource(R.string.image_load_failed))
        image == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        else -> content(image)
    }
}

@Composable
internal fun ThemePoster(uri: String, modifier: Modifier) {
    WithFrame(uri, video = true, sample = false) { frame ->
        Image(frame.image.asImageBitmap(), null, modifier = modifier, contentScale = ContentScale.Crop)
    }
}

@Composable
internal fun ThemeSampleDialog(session: ThemeEditorSession, uri: String, video: Boolean, close: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var pair by remember(uri) { mutableStateOf(session.currentValues.activePair(colors)) }
    var ready by remember(uri) { mutableStateOf(false) }
    var primary by remember { mutableStateOf(true) }
    var pin by remember { mutableStateOf<Offset?>(null) }
    fun choose(color: Int) {
        pair = if (primary) color to pair.second else pair.first to color
        ready = true
    }
    AlertDialog(onDismissRequest = close,
        title = { Text(stringResource(if (video) R.string.inline_frame else R.string.inline_sample)) },
        text = {
            WithFrame(uri, video, sample = true) { frame ->
                val bitmap = frame.image
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(stringResource(R.string.inline_sample_hint), style = MaterialTheme.typography.bodySmall)
                    Box(Modifier.fillMaxWidth().heightIn(max = 205.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.aspectRatio(bitmap.width.toFloat() / bitmap.height).clip(RoundedCornerShape(10.dp))) {
                            Image(bitmap.asImageBitmap(), null, contentScale = ContentScale.FillBounds,
                                modifier = Modifier.matchParentSize().pointerInput(bitmap, primary) {
                                    fun sampleAt(point: Offset) {
                                        val x = (point.x / size.width).coerceIn(0f, 1f)
                                        val y = (point.y / size.height).coerceIn(0f, 1f)
                                        val pixel = bitmap.getPixel((x * (bitmap.width - 1)).roundToInt(), (y * (bitmap.height - 1)).roundToInt())
                                        if (pixel ushr 24 != 0) {
                                            choose(pixel or 0xff000000.toInt())
                                            pin = Offset(x * size.width, y * size.height)
                                        }
                                    }
                                    awaitEachGesture {
                                        val down = awaitFirstDown()
                                        down.consume()
                                        sampleAt(down.position)
                                        while (true) {
                                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                            if (!change.pressed || change.isConsumed) break
                                            change.consume()
                                            sampleAt(change.position)
                                        }
                                    }
                                })
                            pin?.let { point ->
                                Box(Modifier.offset { IntOffset(point.x.roundToInt() - 11.dp.roundToPx(), point.y.roundToInt() - 11.dp.roundToPx()) }
                                    .size(22.dp).border(2.dp, Color.White, CircleShape).padding(2.dp).border(1.dp, Color.Black, CircleShape))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (color in frame.candidates) {
                            Box(Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(7.dp)).background(Color(color))
                                .semantics { contentDescription = themeHex(color) }.clickable { pin = null; choose(color) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        for (first in listOf(true, false)) {
                            if (!first) IconButton(onClick = { pair = pair.second to pair.first; pin = null; ready = true }) {
                                Icon(Icons.Default.SwapHoriz, stringResource(R.string.inline_swap))
                            }
                            val value = if (first) pair.first else pair.second
                            Column(Modifier.weight(1f).border(1.dp, if (first == primary) colors.primary else colors.outlineVariant,
                                RoundedCornerShape(10.dp)).clickable { primary = first; pin = null }.padding(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(14.dp).background(Color(value), CircleShape))
                                    Spacer(Modifier.width(5.dp))
                                    Text(stringResource(if (first) R.string.theme_primary_color else R.string.theme_secondary_color), style = MaterialTheme.typography.labelSmall)
                                }
                                Text(themeHex(value), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = ready, onClick = {
            if (session.currentValues.string("background_image_uri") == uri) session.update { it.withPair(pair) }
            close()
        }) { Text(stringResource(R.string.apply_changes)) } },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancel_action)) } },
    )
}
