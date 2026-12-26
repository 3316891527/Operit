package com.ai.assistance.operit.data.theme.studio

import android.content.Context
import android.graphics.*
import android.os.Build
import com.ai.assistance.operit.core.theme.studio.*
import com.ai.assistance.operit.data.resources.theme.themeGifPixels
import com.ai.assistance.operit.data.theme.script.*
import com.caverock.androidsvg.SVG
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import pl.droidsonroids.gif.GifDrawable
import pl.droidsonroids.gif.GifError
import java.io.File
import kotlin.math.*

internal class AndroidStudioAssets(
    private val context: Context,
    private val inputs: StudioInputs,
    private val turn: StudioMediaTurn?,
) : StudioAssetPort {
    override fun read(input: JsonObject, path: String, remainingBytes: Long): ByteArray = inputs.read(input,
        if (ThemeAssetFormats.extension(path) == "svg") ThemeResourceLimit.SvgBytes else ThemeResourceLimit.AssetBytes, remainingBytes,
        imageAllowed = !ThemeAssetFormats.isFont(path))

    private inline fun <T> decode(block: () -> T): T = try { block() }
    catch (e: CancellationException) { throw e }
    catch (e: StudioFailure) { throw e }
    catch (e: ThemeResourceLimitException) { throw StudioSources.limitFailure(e) }
    catch (e: Exception) { reject("SOURCE_INVALID", "Asset cannot be decoded as the declared type") }

    private fun bounds(bytes: ByteArray): BitmapFactory.Options {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        require(options.outWidth > 0 && options.outHeight > 0)
        ThemeResourceLimit.BitmapPixels.check(options.outWidth.toLong() * options.outHeight)
        return options
    }

    private fun bitmap(bytes: ByteArray, edge: Int): Bitmap {
        val options = bounds(bytes)
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (max(options.outWidth, options.outHeight) / options.inSampleSize > 2 * edge) options.inSampleSize *= 2
        return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
    }

    private inline fun <T> gif(bytes: ByteArray, block: (GifDrawable) -> T): T {
        val pixels = themeGifPixels("assets/preview.gif", bytes)
        if (pixels > 8_000_000L) reject("RESOURCE_LIMIT", "GIF exceeds the frame buffer budget")
        val drawable = GifDrawable(bytes)
        try {
            drawable.stop()
            require(drawable.error == GifError.NO_ERROR && drawable.numberOfFrames > 0)
            require(drawable.intrinsicWidth.toLong() * drawable.intrinsicHeight == pixels)
            return block(drawable)
        } finally { drawable.recycle() }
    }

    override fun describe(path: String, bytes: ByteArray, verify: Boolean): JsonObject = decode {
        val ext = ThemeAssetFormats.extension(path)
        buildJsonObject {
            when (ext) {
                "gif" -> gif(bytes) {
                    put("width_px", it.intrinsicWidth); put("height_px", it.intrinsicHeight)
                    put("frames", it.numberOfFrames); put("duration_ms", it.duration); put("animated", it.numberOfFrames > 1)
                }
                "svg" -> {
                    val svg = SVG.getFromString(bytes.decodeToString(throwOnInvalidSequence = true))
                    if (verify) svg.renderToPicture(512, 512)
                    svg.documentWidth.takeIf { it > 0 && it.isFinite() }?.let { put("width_px", it.roundToInt()) }
                    svg.documentHeight.takeIf { it > 0 && it.isFinite() }?.let { put("height_px", it.roundToInt()) }
                }
                in ThemeAssetFormats.fonts -> {
                    val signature = String(bytes, 0, 4, Charsets.US_ASCII)
                    require((signature == "OTTO") == (ext == "otf"))
                    withFont(context.cacheDir, bytes) { _, face ->
                        putJsonObject("font_metadata") {
                            put("italic", face.isItalic); put("bold", face.isBold)
                            if (Build.VERSION.SDK_INT >= 28) put("weight", face.weight)
                        }
                    }
                }
                else -> {
                    val info = bounds(bytes)
                    require(info.outMimeType == StudioAsset("", path, bytes).mime)
                    if (verify) bitmap(bytes, 512).recycle()
                    put("width_px", info.outWidth); put("height_px", info.outHeight)
                }
            }
        }
    }

    override fun display(action: String, project: String, revision: String, params: JsonObject, selected: List<StudioAsset>): JsonObject {
        val current = turn ?: reject("IMAGE_DELIVERY_FAILED", "No active conversation")
        val delivery = params.text("delivery") ?: "model"
        current.authorize(delivery)
        val frames = mutableListOf<Bitmap>()
        val tags = mutableListOf<JsonObject>()
        fun add(bitmap: Bitmap, tag: JsonObject) { frames.add(bitmap); tags.add(tag) }
        try {
            val report = decode {
                if (action == "asset_view") pictures(params, selected, ::add)
                else StudioFontSheet.render(context, selected, params, ::add)
            }
            val ids = StudioImageStore.register(context.cacheDir, current, project, revision, delivery, frames)
            return buildJsonObject {
                report.forEach { (key,value) -> put(key,value) }
                put("delivery", delivery)
                putJsonArray("images") { frames.forEachIndexed { i, image -> addJsonObject {
                    put("image_id", ids[i]); put("mime", "image/png"); put("width_px", image.width); put("height_px", image.height)
                    tags[i].forEach { (k,v) -> put(k,v) }
                } } }
            }
        } finally { frames.forEach { it.recycle() } }
    }

    private fun pictures(args: JsonObject, selected: List<StudioAsset>, add: (Bitmap, JsonObject) -> Unit): JsonObject {
        val layout = args.text("layout") ?: "single"
        val edge = args.number("max_edge_px") ?: 1440
        if (edge !in 1..1440) reject("RESOURCE_LIMIT", "Maximum picture edge is 1440 px")
        val film = layout == "filmstrip"
        val single = layout == "single"
        val count = if (film) args.number("frames") ?: 6 else selected.size
        val columns = ceil(sqrt(count.toDouble())).toInt()
        val rows = (count + columns - 1) / columns
        val cell = edge / columns
        if (!single && cell < 96) reject("RESOURCE_LIMIT", "Increase max_edge_px for numbered tiles")
        val tiles = mutableListOf<JsonObject>()
        val tag = buildJsonObject { put("role", layout) }
        var sheet: Bitmap? = null
        var duration: Int? = null
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun tile(i: Int, asset: StudioAsset, src: Bitmap, time: Int? = null, frame: Int? = null) {
            val label = if (single) 0 else 34
            val ratio = minOf(cell.toFloat() / src.width, (cell - label).toFloat() / src.height, if (single) 1f else Float.MAX_VALUE)
            val width = max(1, (src.width * ratio).roundToInt()); val height = max(1, (src.height * ratio).roundToInt())
            val output = sheet ?: Bitmap.createBitmap(if (single) width else cell * columns,
                if (single) height else cell * rows, Bitmap.Config.ARGB_8888).also {
                sheet = it; add(it, tag); if (!single) it.eraseColor(Color.rgb(239, 241, 245))
            }
            val canvas = Canvas(output)
            val x = (i % columns) * cell; val y = (i / columns) * cell
            val left = if (single) 0 else x + (cell - width) / 2
            val top = if (single) 0 else y + label + (cell - label - height) / 2
            val rect = Rect(left, top, left + width, top + height)
            if (!single) {
                paint.color = Color.rgb(31, 36, 46); paint.textSize = 20f
                canvas.drawText("#${i + 1}", x + 8f, y + 24f, paint)
            }
            canvas.drawBitmap(src, null, rect, paint)
            tiles.add(buildJsonObject {
                put("asset_id", asset.id); put("number", i + 1)
                putJsonArray("rect_px") { add(left); add(top); add(rect.width()); add(rect.height()) }
                time?.let { put("time_ms", it) }; frame?.let { put("frame_index", it) }
            })
        }
        selected.forEachIndexed { index, asset ->
            if (asset.extension == "gif") gif(asset.bytes) { animation ->
                val ms = animation.duration
                if (film) duration = ms
                repeat(if (film) count else 1) { i ->
                    val time = if (film) (ms.toLong() * i / count).toInt() else args.number("time_ms") ?: 0
                    if (time !in 0 until max(1, ms)) reject("INVALID_ARGUMENT", "GIF time lies outside the animation")
                    val frame = animation.seekToPositionAndGet(time)
                    try {
                        require(animation.error == GifError.NO_ERROR)
                        tile(if (film) i else index, asset, frame, time, animation.currentFrameIndex)
                    } finally { frame.recycle() }
                }
            } else {
                val image = if (asset.extension == "svg") {
                    val svg = SVG.getFromString(asset.bytes.decodeToString(throwOnInvalidSequence = true))
                    val ratio = svg.documentAspectRatio
                    val w = if (ratio.isFinite() && ratio > 0f && ratio < 1f) max(1, (cell * ratio).roundToInt()) else cell
                    val h = if (ratio.isFinite() && ratio > 1f) max(1, (cell / ratio).roundToInt()) else cell
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { svg.renderToCanvas(Canvas(it)) }
                } else bitmap(asset.bytes, cell)
                try { tile(index, asset, image) } finally { image.recycle() }
            }
        }
        return buildJsonObject {
            put("tiles", JsonArray(tiles)); duration?.let { put("duration_ms", it); put("frame_policy", "uniform_time") }
        }
    }
}

/** 临时字体文件只在排版期间存在，构造失败不使用系统字体代替。 */
internal inline fun <T> withFont(cache: File, bytes: ByteArray, block: (File, Typeface) -> T): T {
    val file = File.createTempFile("studio-font-", ".font", cache)
    try {
        file.writeBytes(bytes)
        val face = Typeface.Builder(file).build() ?: reject("SOURCE_INVALID", "Unable to load font")
        return block(file, face)
    } finally { file.delete() }
}
