package com.ai.assistance.operit.integrations.files

import com.ai.assistance.operit.ui.features.conversation.workspace.archive.WorkspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.isWorkspaceApk
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.workspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.text.WORKSPACE_TEXT_PREVIEW_LIMIT_BYTES
import java.io.File
import java.util.zip.ZipFile
import org.json.JSONObject

internal enum class ExternalFileKind { APK, WORKSPACE, PACKAGE, SCRIPT, THEME }

internal object ExternalFilePolicy {
    private val themeSuffix = Regex("""\.oktheme(?:\.zip)?(?:\.[0-9]+)?\z""", RegexOption.IGNORE_CASE)
    private val pluginHeader = Regex("""^\s*/\*\s*METADATA\b""")

    fun isThemeName(name: String) = themeSuffix.containsMatchIn(name.trim())

    fun safeName(raw: String?): String {
        val leaf = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
            .filterNot { it.isISOControl() || it in '\u202a'..'\u202e' }.trim()
        val bounded = if (leaf.toByteArray().size <= 240) leaf else leaf.takeLast(60)
        return bounded.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "file"
    }

    // 只拦截专属入口，其他所有类型的能力判断交给工作区。
    fun classify(name: String, mime: String?): ExternalFileKind = when {
        isWorkspaceApk(name) -> ExternalFileKind.APK
        isThemeName(name) -> ExternalFileKind.THEME
        name.endsWith(".toolpkg", true) -> ExternalFileKind.PACKAGE
        name.endsWith(".js", true) -> ExternalFileKind.SCRIPT
        mime.equals("application/vnd.android.package-archive", true) && !name.contains('.') -> ExternalFileKind.APK
        else -> ExternalFileKind.WORKSPACE
    }

    fun hasPluginHeader(header: String) = pluginHeader.containsMatchIn(header.removePrefix("\uFEFF"))

    /** 名称丢失时只读取归档根清单，不解压资源；完整校验仍由对应导入流程执行。 */
    fun archiveKind(file: File): ExternalFileKind? {
        if (!file.inputStream().use { it.read() == 80 && it.read() == 75 }) return null
        return try {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("manifest.json") ?: return null
                if (entry.size !in 1L..196608L) return null
                val bytes = ByteArray(entry.size.toInt())
                zip.getInputStream(entry).use { input ->
                    java.io.DataInputStream(input).readFully(bytes)
                    if (input.read() != -1) return null
                }
                val obj = JSONObject(String(bytes, Charsets.UTF_8))
                when {
                    obj.optString("format") in setOf("oktheme", "operit-theme-v1") -> ExternalFileKind.THEME
                    obj.optString("toolpkg_id").isNotBlank() && obj.optString("main").isNotBlank() &&
                        zip.getEntry(obj.optString("main")) != null -> ExternalFileKind.PACKAGE
                    else -> null
                }
            }
        } catch (_: java.io.IOException) { null } catch (_: org.json.JSONException) { null }
    }
}

/** 不支持的二进制、超限文本只展示操作页，不能再次分发 VIEW 或自动附加。 */
internal fun externalWorkspaceRoute(name: String, mime: String, size: Long, textSample: () -> Boolean): WorkspaceFileRoute {
    val route = workspaceFileRoute(name, mime)
    if (route == WorkspaceFileRoute.TEXT && (size > WORKSPACE_TEXT_PREVIEW_LIMIT_BYTES ||
            (name.indexOf('.') <= 0 && !textSample()))) return WorkspaceFileRoute.SYSTEM
    return route
}
