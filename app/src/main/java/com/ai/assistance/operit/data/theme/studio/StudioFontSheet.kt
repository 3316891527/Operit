package com.ai.assistance.operit.data.theme.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.text.TextRunShaper
import android.os.Build
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import com.ai.assistance.operit.core.theme.studio.*
import java.io.File
import java.text.BreakIterator
import java.util.Locale
import kotlinx.serialization.json.*

/** 只对选定字体和样文排版。覆盖率描述样文字形，不推断整个字体库。 */
internal object StudioFontSheet {
    private const val WIDTH = 1440
    private const val PAD = 24
    private data class Row(val id: String?, val size: Float, val weight: Int, val native: Int?,
        val label: String, val layout: StaticLayout) {
        val height = layout.height + 46
    }
    private class Coverage {
        val missing = linkedSetOf<String>()
        val substituted = linkedSetOf<String>()
        var unknown = false
        val status get() = when {
            missing.isNotEmpty() || substituted.isNotEmpty() -> "partial"
            unknown -> "unknown"
            else -> "complete"
        }
        fun inspect(text: String, file: File, paint: Paint) {
            val breaks = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
            var start = breaks.first()
            while (true) {
                val end = breaks.next()
                if (end == BreakIterator.DONE) break
                val glyph = text.substring(start, end)
                start = end
                if (glyph.isBlank()) continue
                if (Build.VERSION.SDK_INT < 31) {
                    unknown = true
                    if (!paint.hasGlyph(glyph)) missing.add(glyph)
                    continue
                }
                val shaped = TextRunShaper.shapeTextRun(glyph, 0, glyph.length, 0, glyph.length, 0f, 0f, false, paint)
                if (shaped.glyphCount() == 0) unknown = true
                for (i in 0 until shaped.glyphCount()) {
                    val actual = shaped.getFont(i).file
                    when {
                        shaped.getGlyphId(i) == 0 -> missing.add(glyph)
                        actual == null -> unknown = true
                        actual.absoluteFile != file.absoluteFile -> substituted.add(glyph)
                    }
                }
            }
        }
    }

    fun render(context: Context, selected: List<StudioAsset>, params: JsonObject, add: (Bitmap, JsonObject) -> Unit): JsonObject {
        val text = params.text("text") ?: "今晚见。Operit Aa 0123，。！？"
        val sizes = params["sizes_sp"]?.jsonArray?.map { it.jsonPrimitive.float } ?: listOf(14f, 18f, 24f)
        val modes = params["modes"]?.jsonArray?.map { it.jsonPrimitive.content } ?: listOf("light", "dark")
        val weights = params["weights"]?.jsonArray?.map { it.jsonPrimitive.int } ?: listOf(400)
        val compare = params.flag("compare_system")
        if (text.length !in 1..256 || text.isBlank() || sizes.any { it !in 1f..96f } ||
            sizes.size.toLong() * weights.size * (selected.size + if (compare) 1 else 0) > 32) {
            reject("RESOURCE_LIMIT", "Use at most 256 UTF-16 units, 32 rows and sizes up to 96 sp")
        }
        val rows = mutableListOf<Row>()
        val coverage = Coverage()
        val warnings = linkedSetOf<String>()
        fun prepare(id: String?, file: File?, face: Typeface) {
            val native = if (Build.VERSION.SDK_INT >= 28) face.weight else null
            for (weight in weights) {
                val requested = if (Build.VERSION.SDK_INT >= 28) Typeface.create(face, weight, face.isItalic)
                else if (weight == 400) face else reject("UNSUPPORTED_CAPABILITY", "Font weight selection requires Android 9")
                if (id != null && native != null && weight != native) warnings.add("REQUESTED_WEIGHT_DIFFERS_FROM_FILE")
                for (size in sizes) {
                    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = requested
                        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, context.resources.displayMetrics)
                    }
                    if (file != null) coverage.inspect(text, file, paint)
                    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, WIDTH - PAD * 2).build()
                    val label = "${id ?: "System"}  ·  $size sp  ·  $weight"
                    rows.add(Row(id, size, weight, native, label, layout))
                }
            }
        }
        selected.forEach { asset -> withFont(context.cacheDir, asset.bytes) { file, face -> prepare(asset.id, file, face) } }
        if (compare) prepare(null, null, Typeface.DEFAULT)
        val pages = mutableListOf<MutableList<Row>>()
        var height = PAD
        for (row in rows) {
            if (row.height + PAD > WIDTH) reject("RESOURCE_LIMIT", "Shorten the sample or reduce its size")
            if (pages.isEmpty() || height + row.height > WIDTH) {
                pages.add(mutableListOf()); height = PAD
            }
            pages.last().add(row); height += row.height
        }
        if (pages.size * modes.size > 4) reject("RESOURCE_LIMIT", "Reduce the sample to at most four sheets")
        val samples = mutableListOf<JsonObject>()
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f }
        for (mode in modes) {
            val dark = mode == "dark"
            val fg = if (dark) Color.rgb(240, 242, 248) else Color.rgb(24, 28, 36)
            label.color = if (dark) Color.rgb(183, 189, 201) else Color.rgb(81, 90, 107)
            pages.forEachIndexed { page, entries ->
                val bitmap = Bitmap.createBitmap(WIDTH, PAD + entries.sumOf { it.height }, Bitmap.Config.ARGB_8888)
                add(bitmap, buildJsonObject { put("role", "font_sample"); put("mode", mode); put("page", page + 1) })
                val canvas = Canvas(bitmap)
                canvas.drawColor(if (dark) Color.rgb(22, 25, 31) else Color.WHITE)
                var y = PAD
                for (row in entries) {
                    canvas.drawText(row.label, PAD.toFloat(), y + 20f, label)
                    row.layout.paint.color = fg
                    canvas.save(); canvas.translate(PAD.toFloat(), y + 30f); row.layout.draw(canvas); canvas.restore()
                    samples.add(buildJsonObject {
                        if (row.id == null) put("system", true) else put("asset_id", row.id)
                        put("size_sp", row.size); put("weight", row.weight); put("mode", mode); put("page", page + 1)
                        row.native?.let { put("file_weight", it) }
                        put("weight_source", if (row.native == row.weight) "native" else "unknown")
                    })
                    y += row.height
                }
            }
        }
        if (coverage.substituted.isNotEmpty()) warnings.add("FONT_SUBSTITUTION")
        if (coverage.unknown) warnings.add("FONT_COVERAGE_UNKNOWN")
        return buildJsonObject {
            put("samples", JsonArray(samples)); put("coverage", coverage.status)
            put("missing_glyphs", coverage.missing.strings()); put("system_glyphs", coverage.substituted.strings())
            put("warnings", warnings.strings())
        }
    }
}
