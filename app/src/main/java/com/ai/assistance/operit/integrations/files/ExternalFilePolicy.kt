package com.ai.assistance.operit.integrations.files

import com.ai.assistance.operit.util.files.KnownTextFiles
import org.json.JSONObject

internal enum class ExternalFileKind { APK, TEXT, PACKAGE, SCRIPT, THEME, ATTACHMENT }

internal object ExternalFilePolicy {
    private val apkSuffix = Regex("""\.apk(?:\.[0-9]+)?\z""", RegexOption.IGNORE_CASE)
    private val metadata = Regex("""^\s*/\*\s*METADATA\s*([\s\S]*?)\*/""")
    private val extraText = setOf("ts", "mts", "cts", "vue", "svelte", "scss", "less", "sass", "lock", "tex", "pyi", "xsd", "mdx")

    fun isApk(name: String) = apkSuffix.containsMatchIn(name)
    fun apkName(name: String) = if (isApk(name)) name.replace(apkSuffix, ".apk") else "$name.apk"

    fun safeName(raw: String?): String {
        val leaf = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
            .filterNot { it.isISOControl() || it in '\u202a'..'\u202e' }.trim()
        val bounded = if (leaf.toByteArray().size <= 240) leaf else leaf.takeLast(60)
        return bounded.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "file"
    }

    fun classify(name: String, mime: String?): ExternalFileKind {
        val type = mime.orEmpty().substringBefore(';').lowercase()
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            isApk(name) -> ExternalFileKind.APK
            ext == "toolpkg" -> ExternalFileKind.PACKAGE
            ext == "oktheme" -> ExternalFileKind.THEME
            ext == "js" -> ExternalFileKind.SCRIPT
            ext in setOf("zip", "rar", "7z", "tar", "gz", "xz", "bz2", "jar", "png", "jpg", "jpeg", "gif", "webp", "svg", "mp3", "mp4", "wav", "webm", "mkv", "pdf") -> ExternalFileKind.ATTACHMENT
            type.startsWith("audio/") || type.startsWith("video/") || type.startsWith("image/") -> ExternalFileKind.ATTACHMENT
            KnownTextFiles.mimeType(name) != null || ext in extraText -> ExternalFileKind.TEXT
            type == "application/vnd.android.package-archive" -> ExternalFileKind.APK
            type.startsWith("text/") || type in setOf("application/json", "application/xml", "application/javascript", "application/yaml") -> ExternalFileKind.TEXT
            else -> ExternalFileKind.ATTACHMENT
        }
    }

    /** 仅检查文件头中的声明，不加载或执行脚本。 */
    fun isPlugin(header: String): Boolean {
        val json = metadata.find(header.removePrefix("\uFEFF"))?.groupValues?.get(1) ?: return false
        return try {
            val obj = JSONObject(json)
            (obj.opt("name") as? String)?.isNotBlank() == true && obj.optJSONArray("tools") != null
        } catch (_: org.json.JSONException) {
            false
        }
    }
}
