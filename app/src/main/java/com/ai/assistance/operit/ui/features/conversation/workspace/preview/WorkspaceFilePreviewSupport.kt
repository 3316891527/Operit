package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import android.content.Context
import android.net.Uri
import com.ai.assistance.operit.core.tools.builtin.ToolGetter
import android.webkit.MimeTypeMap
import java.io.File
import java.nio.file.Files
import java.util.Locale
import com.ai.assistance.operit.util.files.KnownTextFiles
import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.textmate.TextMateCatalog
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.highlight.EditorHighlightConfiguration
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.highlight.EditorHighlightFiles
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.WorkspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.workspaceFileRoute

private const val LOCAL_WORKSPACE_HOST = "127.0.0.1"

internal suspend fun workspaceMimeTypeForFile(
    context: Context,
    path: String,
    environment: String?,
): String {
    val mimeType = workspaceDetectedMimeType(context, path, environment)
    if (workspaceFileRoute(path, mimeType) != WorkspaceFileRoute.SYSTEM) return mimeType
    return if (workspaceHasTextAssociation(context, path, environment)) "text/plain" else mimeType
}

/** 内容识别与列表、聊天链接的打开策略分开，避免把系统的通用文本类型当成高亮关联。 */
internal suspend fun workspaceDetectedMimeType(context: Context, path: String, environment: String?): String {
    val mimeType = workspaceMimeTypeForPath(path)
    if (shouldProbeWorkspaceSqlite(path, mimeType)) {
        val header = if (environment.isNullOrBlank() || environment == "android") {
            val file = File(path)
            if (Files.isRegularFile(file.toPath()) && file.canRead()) file.inputStream().use(::readWorkspaceSqliteHeader) else null
        } else {
            ToolGetter.getFileSystemTools(context).openBinaryInput(path, environment).use { readWorkspaceSqliteHeader(it.stream) }
        }
        if (header != null) return WORKSPACE_SQLITE_MIME
    }
    // 内置源码与媒体后缀冲突时沿用内容采样；普通媒体和归档保持原打开方式。
    if (TextMateCatalog.detectLanguage(path) != "text" && workspaceShouldOpenAsDirectPreview(path, mimeType)) {
        val isText = ToolGetter.getFileSystemTools(context).isTextFile(path, environment)
        return workspaceMimeTypeForContent(path, mimeType, isText)
    }
    return mimeType
}

/** 只为未匹配的文件读取高亮配置，二进制内容不因自定义关联而进入文本编辑器。 */
internal suspend fun workspaceHasTextAssociation(context: Context, path: String, environment: String?): Boolean {
    val configuration = EditorHighlightFiles.load(EditorHighlightFiles.directory(context))
    return configuration.matchesWorkspaceText(path) {
        ToolGetter.getFileSystemTools(context).isTextFile(path, environment)
    }
}

internal suspend fun EditorHighlightConfiguration.matchesWorkspaceText(path: String, isText: suspend () -> Boolean): Boolean =
    associatedLanguage(path) != null && isText()

internal fun workspaceMimeTypeForContent(path: String, mimeType: String, isText: Boolean): String {
    val sourceConflict = TextMateCatalog.detectLanguage(path) != "text" && workspaceShouldOpenAsDirectPreview(path, mimeType)
    return if (isText && sourceConflict) "text/plain" else mimeType
}

internal fun shouldProbeWorkspaceSqlite(path: String, mimeType: String = workspaceMimeTypeForPath(path)): Boolean {
    val name = path.substringAfterLast('/')
    if (listOf("-wal", "-shm", "-journal").any { name.endsWith(it, ignoreCase = true) }) return false
    return isWorkspaceSqliteName(path) || name.indexOf('.') <= 0 || mimeType == "application/octet-stream"
}

internal fun workspaceMimeTypeForPath(path: String): String {
    KnownTextFiles.mimeType(path)?.let { return it }
    val extension = path.substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)
    if (extension.isBlank()) return "application/octet-stream"
    return when (extension) {
        "ts" -> "video/mp2t"

        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        "heic" -> "image/heic"
        "heif" -> "image/heif"
        "avif" -> "image/avif"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "webm" -> "video/webm"
        "mp4", "m4v" -> "video/mp4"
        "mov" -> "video/quicktime"
        "mkv" -> "video/x-matroska"
        "avi" -> "video/x-msvideo"
        "3gp" -> "video/3gpp"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "pdf" -> "application/pdf"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "db", "sqlite", "sqlite3" -> WORKSPACE_SQLITE_MIME
        "oktheme" -> "application/zip"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "application/octet-stream"
    }
}

internal val OpenFileInfo.isHtml: Boolean
    get() = mimeType == "text/html" || name.endsWith(".html", ignoreCase = true) || name.endsWith(".htm", ignoreCase = true)

internal val OpenFileInfo.isMarkdown: Boolean
    get() = name.endsWith(".md", ignoreCase = true) ||
        name.endsWith(".markdown", ignoreCase = true)

internal val OpenFileInfo.isImage: Boolean
    get() = resolvedMimeType.startsWith("image/", ignoreCase = true)

internal val OpenFileInfo.isAudio: Boolean
    get() = resolvedMimeType.startsWith("audio/", ignoreCase = true)

internal val OpenFileInfo.isVideo: Boolean
    get() = resolvedMimeType.startsWith("video/", ignoreCase = true)

internal val OpenFileInfo.isMediaPreviewable: Boolean
    get() = isImage || isAudio || isVideo

internal val OpenFileInfo.isPdf: Boolean
    get() = resolvedMimeType.equals("application/pdf", ignoreCase = true)

internal val OpenFileInfo.isWordDocument: Boolean
    get() = resolvedMimeType.equals("application/msword", ignoreCase = true) ||
        resolvedMimeType.equals(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ignoreCase = true
        )

internal val OpenFileInfo.isSpreadsheetDocument: Boolean
    get() = resolvedMimeType.equals("application/vnd.ms-excel", ignoreCase = true) ||
        resolvedMimeType.equals(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            ignoreCase = true
        )

internal val OpenFileInfo.isReadOnlyDocumentPreviewable: Boolean
    get() = isPdf || isWordDocument || isSpreadsheetDocument

internal val OpenFileInfo.isReadOnlyPreview: Boolean
    get() = isMediaPreviewable || isReadOnlyDocumentPreviewable || isFontPreview || isSqlitePreview

internal val OpenFileInfo.resolvedMimeType: String
    get() = mimeType.ifBlank { workspaceMimeTypeForPath(path) }
internal fun workspaceShouldOpenAsDirectPreview(
    path: String,
    mimeType: String = workspaceMimeTypeForPath(path)
): Boolean {

    return mimeType.equals(WORKSPACE_SQLITE_MIME, ignoreCase = true) ||
        (isWorkspaceSpecialBinaryPreview(path) && !mimeType.startsWith("text/", ignoreCase = true)) ||
        mimeType.startsWith("image/", ignoreCase = true) ||
        mimeType.startsWith("audio/", ignoreCase = true) ||
        mimeType.startsWith("video/", ignoreCase = true) ||
        mimeType.equals("application/pdf", ignoreCase = true) ||
        mimeType.equals("application/msword", ignoreCase = true) ||
        mimeType.equals(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ignoreCase = true
        ) ||
        mimeType.equals("application/vnd.ms-excel", ignoreCase = true) ||
        mimeType.equals(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            ignoreCase = true
        )
}

internal fun buildWorkspacePreviewUri(
    filePath: String,
    workspaceRootPath: String,
    workspaceEnv: String?,
    cacheBustToken: String? = null
): Uri? {
    val relativePath = resolveWorkspacePreviewRelativePath(filePath, workspaceRootPath, workspaceEnv)
    if (relativePath != null) {
        val builder = Uri.Builder()
            .scheme("http")
            .encodedAuthority("$LOCAL_WORKSPACE_HOST:${LocalWebServer.WORKSPACE_PORT}")
            .path(relativePath)
        if (!cacheBustToken.isNullOrBlank()) {
            builder.appendQueryParameter("v", cacheBustToken)
        }
        return builder.build()
    }

    if (workspaceEnv.isNullOrBlank()) {
        return Uri.fromFile(File(filePath))
    }

    return null
}

private fun resolveWorkspacePreviewRelativePath(
    filePath: String,
    workspaceRootPath: String,
    workspaceEnv: String?
): String? {
    return if (workspaceEnv.isNullOrBlank()) {
        resolveLocalWorkspaceRelativePath(filePath, workspaceRootPath)
    } else {
        resolveVirtualWorkspaceRelativePath(filePath, workspaceRootPath)
    }
}

private fun resolveLocalWorkspaceRelativePath(filePath: String, workspaceRootPath: String): String? {
    val canonicalFile = runCatching { File(filePath).canonicalPath.normalizeWorkspacePath() }
        .getOrElse { filePath.normalizeWorkspacePath() }
    val canonicalRoot = runCatching { File(workspaceRootPath).canonicalPath.normalizeWorkspacePath() }
        .getOrElse { workspaceRootPath.normalizeWorkspacePath() }
        .trimEnd('/')
        .ifBlank { "/" }

    if (canonicalFile == canonicalRoot) {
        return "/"
    }

    return if (canonicalFile.startsWith("$canonicalRoot/")) {
        "/" + canonicalFile.removePrefix("$canonicalRoot/").trimStart('/')
    } else {
        null
    }
}

private fun resolveVirtualWorkspaceRelativePath(filePath: String, workspaceRootPath: String): String? {
    val normalizedFile = filePath.normalizeWorkspacePath()
    val normalizedRoot = workspaceRootPath.normalizeWorkspacePath().trimEnd('/').ifBlank { "/" }

    if (normalizedFile == normalizedRoot) {
        return "/"
    }

    return if (normalizedRoot == "/") {
        normalizedFile.ensureLeadingSlash()
    } else if (normalizedFile.startsWith("$normalizedRoot/")) {
        "/" + normalizedFile.removePrefix("$normalizedRoot/").trimStart('/')
    } else {
        null
    }
}

private fun String.normalizeWorkspacePath(): String {
    val withForwardSlash = replace('\\', '/')
    val collapsed = withForwardSlash.replace(Regex("/+"), "/")
    return collapsed.ensureLeadingSlash()
}

private fun String.ensureLeadingSlash(): String {
    return if (startsWith("/")) this else "/$this"
}
