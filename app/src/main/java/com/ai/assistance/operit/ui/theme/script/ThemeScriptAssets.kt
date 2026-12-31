package com.ai.assistance.operit.ui.theme.script

import com.ai.assistance.operit.data.resources.theme.themeGifPixels
import android.graphics.BitmapFactory
import android.graphics.Picture
import android.graphics.Typeface
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import com.ai.assistance.operit.data.theme.script.ThemeAssetFormats
import com.ai.assistance.operit.data.theme.script.ThemeResourceLimit
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import com.ai.assistance.operit.data.theme.script.forMode
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.caverock.androidsvg.SVG
import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt

internal sealed interface ThemeScriptImage {
    data class Bitmap(val image: ImageBitmap) : ThemeScriptImage
    data class Vector(val picture: Picture) : ThemeScriptImage
    data class Font(val family: FontFamily, val typeface: Typeface) : ThemeScriptImage
}

/** 素材随不可变资源束准备，绘制阶段不读取文件或重新解析 SVG、字体。 */
internal object ThemeScriptAssets {
    fun prepare(
        bundle: ThemeScriptBundle,
        fontDirectory: File? = null,
        previous: ThemeScriptBundle? = null,
        images: Map<String, ThemeScriptImage> = emptyMap(),
        requested: Set<String> = bundle.manifest.assets.keys,
    ): Map<String, ThemeScriptImage> {
        if (requested.isEmpty()) return emptyMap()
        val paths = requested.associateWith { bundle.manifest.assets.getValue(it) }
        // 连续编辑与撤销保留已解码对象，导入新素材不重复分配整套位图。
        val cached = if (previous == null) emptyMap() else previous.manifest.assets.mapNotNull { (id, path) ->
            images[id]?.let { path to (previous.assets.getValue(path) to it) }
        }.toMap()
        var bitmapPixels = 0L
        // 整包大小、格式和像素上限已由资源仓库校验；这里只解码此次外观引用的唯一路径。
        val decoded = paths.values.toSet().associateWith { path ->
            val bytes = bundle.assets.getValue(path)
            val former = cached[path]
            val image = if (former != null && former.first.contentEquals(bytes)) former.second else when (ThemeAssetFormats.extension(path)) {
                "ttf", "otf" -> {
                    val directory = requireNotNull(fontDirectory) { "Theme font cache directory is required" }
                    require(directory.isDirectory || directory.mkdirs()) { "Cannot create theme font cache" }
                    val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                    val file = File(directory, "$digest.${path.substringAfterLast('.')}")
                    synchronized(this) { if (!file.isFile) file.writeBytes(bytes) }
                    val typeface = Typeface.createFromFile(file)
                    ThemeScriptImage.Font(FontFamily(typeface), typeface)
                }
                "gif" -> {
                    val pixels = themeGifPixels(path, bytes)
                    ThemeResourceLimit.BitmapPixels.check(pixels, used = bitmapPixels, resource = path)
                    ThemeGif(bytes, pixels)
                }
                "svg" -> ThemeScriptImage.Vector(SVG.getFromString(bytes.toString(Charsets.UTF_8)).renderToPicture(512, 512))
                else -> {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    require(options.outMimeType != "image/gif" && options.outWidth > 0 && options.outHeight > 0) { "Invalid theme bitmap: $path" }
                    // Check the cumulative budget before allocating the next decoded bitmap.
                    ThemeResourceLimit.BitmapPixels.check(options.outWidth.toLong() * options.outHeight, used = bitmapPixels, resource = path)
                    val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "Cannot decode theme bitmap" }
                    ThemeScriptImage.Bitmap(bitmap.asImageBitmap())
                }
            }
            val incoming = when (image) {
                is ThemeScriptImage.Bitmap -> image.image.width.toLong() * image.image.height
                is ThemeGif -> image.width.toLong() * image.height
                else -> 0L
            }
            if (incoming > 0L) {
                ThemeResourceLimit.BitmapPixels.check(incoming, used = bitmapPixels, resource = path)
                bitmapPixels += incoming
            }
            image
        }
        return paths.mapValues { (_, path) -> decoded.getValue(path) }
    }

    fun validateAppearance(appearance: ThemeScriptAppearance, images: Map<String, ThemeScriptImage>, prefix: List<String> = emptyList()) {
        fun ensure(path: List<String>, accepted: Boolean, reason: String) {
            if (!accepted) throw com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException(path, reason)
        }
        fun drawable(image: ThemeScriptImage?) = image is ThemeScriptImage.Bitmap ||
            image is ThemeScriptImage.Vector || image is ThemeGif
        fun text(style: com.ai.assistance.operit.data.theme.script.ThemeAppearanceText, path: List<String>) {
            val family = style.family
            if (family != null && family.startsWith("asset:")) ensure(path + "family", images[family.removePrefix("asset:")] is ThemeScriptImage.Font, "Theme text requires an imported TTF or OTF font resource")
        }
        fun part(surfaces: Map<String, com.ai.assistance.operit.data.theme.script.ThemeScriptSurface>, icons: Map<String, com.ai.assistance.operit.data.theme.script.ThemeAppearanceIcon>, typography: com.ai.assistance.operit.data.theme.script.ThemeAppearanceText?, textStyles: Map<String, com.ai.assistance.operit.data.theme.script.ThemeAppearanceText>, path: List<String>) {
            typography?.let { text(it, path + "typography") }
            textStyles.forEach { (id, style) -> text(style, path + listOf("textStyles", id)) }
            icons.forEach { (id, icon) -> ensure(path + listOf("icons", id, "asset"), drawable(images[icon.asset]), "Icon requires an imported image resource") }
            surfaces.forEach { (id, surface) ->
                val p = path + listOf("surfaces", id)
                text(surface.textStyle, p + "textStyle")
                ensure(p + "backgroundBlur", surface.backgroundBlur == 0f || Build.VERSION.SDK_INT >= 31, "Background blur requires Android 12 (API 31)+; current API is ${Build.VERSION.SDK_INT}")
                surface.layers.forEachIndexed { index, layer ->
                    val l = p + listOf("layers", index.toString())
                    ensure(l + "blur", layer.blur == 0f || Build.VERSION.SDK_INT >= 31, "Layer blur requires Android 12 (API 31)+; current API is ${Build.VERSION.SDK_INT}")
                    if (layer.type == "image") ensure(l + "asset", drawable(images[layer.asset]), "Drawing layer requires an imported image resource")
                    if (layer.type == "nineSlice") {
                        val bitmap = images[layer.asset] as? ThemeScriptImage.Bitmap
                        ensure(l + "asset", bitmap != null, "Nine-slice skins require static bitmap assets; GIF, SVG and fonts are not supported")
                        val image = requireNotNull(bitmap).image
                        val edge = layer.slices
                        ensure(l + "slices", edge.start.roundToInt() + edge.end.roundToInt() < image.width && edge.top.roundToInt() + edge.bottom.roundToInt() < image.height, "Nine-slice insets must leave a nonempty image center (${image.width} × ${image.height} px)")
                    }
                }
            }
        }
        part(appearance.surfaces, appearance.icons, appearance.typography, appearance.textStyles, prefix)
        appearance.modes.forEach { (mode, value) -> part(value.surfaces, value.icons, value.typography, value.textStyles, prefix + listOf("modes", mode)) }
    }
}
