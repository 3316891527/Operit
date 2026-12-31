package com.ai.assistance.operit.data.resources.theme

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.net.Uri
import com.ai.assistance.operit.data.theme.script.ThemeAssetFormats
import com.ai.assistance.operit.data.theme.script.ThemeResourceLimit
import com.ai.assistance.operit.data.theme.script.ThemeResourceLimitException
import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import com.ai.assistance.operit.data.theme.script.ThemeScriptManifest
import com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** 内部资源束与角色引用分离；复制角色时只复制引用，导出时重新枚举全部素材。 */
data class ThemeScriptBundle(
    val manifest: ThemeScriptManifest,
    val source: String,
    val assets: Map<String, ByteArray>,
)

/** 只供本机工作室读取的原文。持有归档不代表可以执行、应用或导出。 */
internal data class ThemeScriptArchive(
    val manifestText: String,
    val entry: String,
    val source: String,
    val assets: Map<String, ByteArray>,
) {
    fun checkedBundle(): ThemeScriptBundle {
        val manifest = ThemeScriptContract.decodeManifest(manifestText)
        if (manifest.entry != entry) throw ThemeContractException(listOf("entry"), "Script entry does not match the archive")
        if (manifest.assets.values.toSet() != assets.keys) {
            throw ThemeContractException(listOf("assets"), "Resource paths do not match the archive")
        }
        return ThemeScriptBundle(manifest, source, assets).also(ThemeScriptBundleStore::validate)
    }
}

object ThemeScriptBundleStore {
    val presetIds = setOf("forest", "paper")
    private val svgTags = setOf(
        "svg", "g", "path", "rect", "circle", "ellipse", "line", "polyline", "polygon",
        "defs", "linearGradient", "radialGradient", "stop", "clipPath", "title", "desc",
    )

    /** 内置模板和导入包使用相同模型与校验，不向角色主题直接写入。 */
    fun readPreset(assets: AssetManager, id: String): ThemeScriptBundle {
        require(id in presetIds) { "Unknown theme preset" }
        val root = "theme-script/presets/$id"
        fun bytes(path: String, budget: ThemeResourceLimit): ByteArray =
            assets.open("$root/$path").use { readLimited(it, budget.maximum.toInt(), budget, resource = path) }
        val manifest = ThemeScriptContract.decodeManifest(decodeUtf8(bytes("manifest.json", ThemeResourceLimit.ManifestBytes)))
        val source = decodeUtf8(bytes(manifest.entry, ThemeResourceLimit.SourceBytes))
        val images = manifest.assets.values.toSet().associateWith { bytes(it, ThemeResourceLimit.AssetBytes) }
        return ThemeScriptBundle(manifest, source, images).also(::validate)
    }

    fun fileForReference(filesDir: File, reference: String, previewRoot: File? = null): File {
        val uri = Uri.parse(reference)
        require(uri.scheme == "file" && uri.authority.isNullOrEmpty() && uri.query == null && uri.fragment == null) {
            "Theme script reference must be an internal resource"
        }
        val file = File(requireNotNull(uri.path)).canonicalFile
        val internal = file.parentFile == filesDir.canonicalFile
        val preview = previewRoot != null && file.toPath().startsWith(previewRoot.canonicalFile.toPath())
        require((internal || preview) && file.name.startsWith("theme_script_") && file.extension == "zip") {
            "Theme script is outside its storage"
        }
        return file
    }

    fun fromFiles(manifest: ThemeScriptManifest, files: Map<String, File>): ThemeScriptBundle {
        ThemeScriptContract.validate(manifest)
        val entry = requireNotNull(files[manifest.entry]) { "Theme script entry is missing" }
        ThemeResourceLimit.SourceBytes.check(entry.length(), resource = manifest.entry)
        val source = decodeUtf8(entry.readBytes())
        ThemeResourceLimit.BundleBytes.check(manifest.assets.values.toSet().sumOf { path ->
            requireNotNull(files[path]) { "Theme script asset is missing: $path" }.length()
        }, used = entry.length())
        val assets = manifest.assets.values.toSet().associateWith { path ->
            val file = requireNotNull(files[path]) { "Theme script asset is missing: $path" }
            ThemeResourceLimit.AssetBytes.check(file.length(), resource = path)
            file.readBytes()
        }
        return ThemeScriptBundle(manifest, source, assets).also(::validate)
    }

    fun validate(bundle: ThemeScriptBundle) {
        ThemeScriptContract.validate(bundle.manifest)
        require(bundle.source.isNotBlank()) { "Theme script is empty" }
        val bytes = bundle.source.toByteArray(Charsets.UTF_8)
        ThemeResourceLimit.SourceBytes.check(bytes.size.toLong(), resource = bundle.manifest.entry)
        require(bundle.assets.keys == bundle.manifest.assets.values.toSet()) { "Theme script asset set does not match its manifest" }
        ThemeResourceLimit.BundleBytes.check(bundle.assets.values.sumOf { it.size.toLong() }, used = bytes.size.toLong())
        var pixels = 0L
        bundle.assets.forEach { (path, data) ->
            val incoming = validateAsset(path, data)
            ThemeResourceLimit.BitmapPixels.check(incoming, used = pixels, resource = path)
            pixels += incoming
        }
    }

    fun create(directory: File, bundle: ThemeScriptBundle): File {
        validate(bundle)
        return createArchive(directory, ThemeScriptArchive(ThemeScriptContract.json.encodeToString(bundle.manifest),
            bundle.manifest.entry, bundle.source, bundle.assets))
    }

    internal fun createArchive(directory: File, archive: ThemeScriptArchive): File {
        require(directory.isDirectory || directory.mkdirs()) { "Cannot create theme script storage" }
        val file = File(directory, "theme_script_${UUID.randomUUID()}.zip")
        try {
            ZipOutputStream(file.outputStream()).use { output ->
                fun put(path: String, bytes: ByteArray) {
                    output.putNextEntry(ZipEntry(path))
                    output.write(bytes)
                    output.closeEntry()
                }
                put("manifest.json", archive.manifestText.toByteArray(Charsets.UTF_8))
                put(archive.entry, archive.source.toByteArray(Charsets.UTF_8))
                archive.assets.toSortedMap().forEach { (path, bytes) -> put(path, bytes) }
            }
            return file
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    /** Parameter sharing reads configuration only, without loading the media payload. */
    fun readManifest(file: File): ThemeScriptManifest = ThemeScriptContract.decodeManifest(readManifestText(file))

    internal fun readManifestText(file: File): String {
        require(file.isFile) { "Invalid theme script bundle" }
        ThemeResourceLimit.ArchiveBytes.check(file.length(), resource = file.name)
        return ZipFile(file).use { it.manifestText() }
    }

    fun read(file: File): ThemeScriptBundle = readArchive(file) { zip, entries ->
        val manifest = zip.readArchiveManifest()
        val expected = ThemeScriptContract.references(manifest) + "manifest.json"
        require(entries.keys == expected) { "Unexpected theme script file" }
        val (source, assets) = zip.payload(entries, manifest.entry)
        ThemeScriptBundle(manifest, source, assets).also(::validate)
    }

    /** 本地制作工程由一个入口和素材组成。先验证容器、路径和预算，不用清单中的未知字段决定是否允许编辑。 */
    internal fun readForEditing(file: File): ThemeScriptArchive = readArchive(file) { zip, entries ->
        val paths = entries.keys - "manifest.json"
        require(paths.all(ThemeScriptContract::isAssetPath)) { "Invalid theme project path" }
        val entry = requireNotNull(paths.singleOrNull { it.endsWith(".js") }) { "Expected one theme script" }
        val manifest = zip.manifestText()
        val (source, assets) = zip.payload(entries, entry)
        ThemeScriptArchive(manifest, entry, source, assets)
    }

    private fun <T> readArchive(file: File, read: (ZipFile, Map<String, ZipEntry>) -> T): T {
        require(file.isFile) { "Invalid theme script bundle" }
        ThemeResourceLimit.ArchiveBytes.check(file.length(), resource = file.name)
        return ZipFile(file).use { zip ->
            ThemeResourceLimit.ArchiveEntries.check(zip.size().toLong())
            val entries = zip.entries().toList()
            val entriesByName = entries.associateBy { it.name }
            require(entriesByName.size == entries.size) { "Duplicate theme script entries" }
            require(entries.none { it.isDirectory }) { "Unexpected theme script file" }
            read(zip, entriesByName)
        }
    }

    private fun ZipFile.payload(entries: Map<String, ZipEntry>, entry: String): Pair<String, Map<String, ByteArray>> {
        val sourceEntry = entries.getValue(entry)
        val sourceSize = sourceEntry.checkedSize(ThemeResourceLimit.SourceBytes)
        var used = sourceSize.toLong()
        // 必须先检查所有声明大小，再分配解压缓冲；编辑和运行共用同一组限制。
        val assetSizes = (entries.keys - entry - "manifest.json").associateWith { path ->
            val item = entries.getValue(path)
            val budget = ThemeResourceLimit.AssetBytes
            val size = if (ThemeResourceLimit.BundleBytes.maximum - used < budget.maximum) {
                item.checkedSize(ThemeResourceLimit.BundleBytes, used)
            } else item.checkedSize(budget)
            used += size
            size
        }
        val source = decodeUtf8(readEntry(sourceEntry, sourceSize))
        return source to assetSizes.mapValues { (path, size) -> readEntry(entries.getValue(path), size) }
    }

    /** 制作页路径直接写入归档，重命名和移动只改变清单路径，不改素材标识。 */
    fun exportFiles(bundle: ThemeScriptBundle, directory: File): Pair<ThemeScriptManifest, Map<String, File>> {
        validate(bundle)
        val bytes = bundle.assets + (bundle.manifest.entry to bundle.source.toByteArray(Charsets.UTF_8))
        val targets = bytes.keys.associateWith { path ->
            val target = File(directory, path).canonicalFile
            require(target.toPath().startsWith(directory.canonicalFile.toPath()) && !target.exists()) { "Theme resource path conflicts with another resource: $path" }
            target
        }
        val files = bytes.mapValues { (path, data) ->
            targets.getValue(path).also { target ->
                require(target.parentFile.isDirectory || target.parentFile.mkdirs()) { "Cannot create theme resource directory" }
                target.writeBytes(data)
            }
        }
        return bundle.manifest to files
    }

    private fun ZipFile.readArchiveManifest() = ThemeScriptContract.decodeManifest(manifestText())

    private fun ZipFile.manifestText(): String {
        val entry = requireNotNull(getEntry("manifest.json")) { "Theme script manifest is missing" }
        val size = entry.checkedSize(ThemeResourceLimit.ManifestBytes)
        return decodeUtf8(readEntry(entry, size))
    }

    private fun ZipEntry.checkedSize(budget: ThemeResourceLimit, used: Long = 0L): Int {
        val declaredSize = size
        if (declaredSize < 0L) throw ZipException("Missing theme script entry size: $name")
        budget.check(declaredSize, used, resource = name)
        return declaredSize.toInt()
    }

    private fun ZipFile.readEntry(entry: ZipEntry, size: Int): ByteArray {
        // 直接填充结果数组，避免扩容缓冲与结果同时占用堆。
        return DataInputStream(getInputStream(entry)).use { input ->
            val data = ByteArray(size)
            try {
                input.readFully(data)
            } catch (error: EOFException) {
                throw ZipException("Incomplete theme script entry: ${entry.name}").apply { initCause(error) }
            }
            if (input.read() != -1) throw ZipException("Theme script entry exceeds its declared size: ${entry.name}")
            data
        }
    }

    fun readLimited(
        input: InputStream,
        limit: Int,
        budget: ThemeResourceLimit = ThemeResourceLimit.AssetBytes,
        knownSize: Long? = null,
        used: Long = 0L,
        resource: String? = null,
    ): ByteArray {
        require(limit >= 0 && used >= 0L && (knownSize == null || knownSize >= 0L))
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            // Read only one byte past the cap; a provider without SIZE must stay bounded too.
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), limit.toLong() - output.size() + 1L).toInt())
            if (count < 0) break
            val observed = output.size().toLong() + count
            if (observed > limit) {
                val sizeKnown = knownSize != null && knownSize >= observed
                throw ThemeResourceLimitException(budget, limit.toLong() + used, used,
                    if (sizeKnown) requireNotNull(knownSize) else observed,
                    incomingIsLowerBound = !sizeKnown, resource = resource)
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun decodeUtf8(bytes: ByteArray): String =
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()

    private fun validateAsset(path: String, bytes: ByteArray): Long {
        require(bytes.isNotEmpty()) { "Theme resource is empty: $path" }
        ThemeResourceLimit.AssetBytes.check(bytes.size.toLong(), resource = path)
        return when (ThemeAssetFormats.extension(path)) {
            "gif" -> themeGifPixels(path, bytes)
            in ThemeAssetFormats.bitmaps -> {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                require(options.outMimeType != "image/gif" && options.outWidth > 0 && options.outHeight > 0) { "Invalid theme script bitmap: $path" }
                options.outWidth.toLong() * options.outHeight
            }
            "svg" -> { validateSvg(path, bytes); 0L }
            "ttf", "otf" -> {
                require(bytes.size >= 12) { "Theme font header is incomplete" }
                val magic = bytes.take(4).map { it.toInt() and 255 }
                require(magic == listOf(0, 1, 0, 0) || bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII) in setOf("OTTO", "true")) { "Invalid theme font header" }
                0L
            }
            else -> error("Theme resources must be PNG, JPG/JPEG, GIF, WebP, static SVG, TTF or OTF")
        }
    }

    private fun validateSvg(path: String, bytes: ByteArray) {
        ThemeResourceLimit.SvgBytes.check(bytes.size.toLong(), resource = path)
        val text = decodeUtf8(bytes)
        require(!Regex("<!DOCTYPE|<!ENTITY", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            "Theme SVG cannot declare external content"
        }
        val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var nodes = 0
        var hasRoot = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            require(event != XmlPullParser.DOCDECL && event != XmlPullParser.ENTITY_REF) { "Theme SVG cannot declare external content" }
            if (event == XmlPullParser.START_TAG) {
                if (!hasRoot) { require(parser.name == "svg") { "Theme vector must have an SVG root" }; hasRoot = true }
                require(++nodes <= 2048 && parser.depth <= 24 && parser.name in svgTags) { "Unsupported theme SVG element" }
                for (index in 0 until parser.attributeCount) {
                    val name = parser.getAttributeName(index)
                    val value = parser.getAttributeValue(index)
                    require(!name.startsWith("on", ignoreCase = true) && name !in setOf("href", "src", "style")) { "Unsupported SVG attribute" }
                    require(!value.contains("url", ignoreCase = true) || Regex("url\\(#[A-Za-z_][A-Za-z0-9_.-]*\\)").matches(value)) {
                        "SVG paint references must be local"
                    }
                }
            }
            event = parser.nextToken()
        }
        require(hasRoot) { "Theme SVG is empty" }
    }
}