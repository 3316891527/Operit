package com.ai.assistance.operit.ui.features.conversation.workspace.archive

import com.ai.assistance.operit.ui.features.conversation.workspace.editor.textmate.TextMateCatalog
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.WORKSPACE_SQLITE_MIME
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.isWorkspaceSpecialBinaryPreview
import com.ai.assistance.operit.util.files.KnownTextFiles
import java.util.Locale

internal enum class WorkspaceArchiveKind { ZIP, SEVEN_Z, RAR, TAR, TAR_GZIP, TAR_BZIP2, TAR_XZ, TAR_ZSTD, DETECT }
internal enum class WorkspaceFileRoute { ARCHIVE, TEXT, PREVIEW, SYSTEM }

private val apkSuffix = Regex("""\.apk(?:\.[0-9]+)?\z""", RegexOption.IGNORE_CASE)
internal fun isWorkspaceApk(path: String) = apkSuffix.containsMatchIn(path)
internal fun workspaceApkName(name: String) = if (isWorkspaceApk(name)) name.replace(apkSuffix, ".apk") else "$name.apk"

private val zipContainers = setOf("zip", "jar", "apk", "war", "ear", "xapk", "apks", "apkm", "toolpkg",
    "aab", "ipa", "whl", "vsix", "epub", "cbz", "nupkg", "oktheme")

internal fun isWorkspaceThemeArchive(path: String): Boolean = path.endsWith(".oktheme", ignoreCase = true)

/** 长后缀先匹配；容器别名共用 ZIP 能力，文档扩展名仍走文档预览。 */
internal fun workspaceArchiveKind(path: String): WorkspaceArchiveKind? {
    val name = path.substringAfterLast('/').lowercase(Locale.ROOT)
    return when {
        name.endsWith(".tar.gz") || name.endsWith(".tgz") -> WorkspaceArchiveKind.TAR_GZIP
        name.endsWith(".tar.bz2") || name.endsWith(".tbz2") || name.endsWith(".tbz") -> WorkspaceArchiveKind.TAR_BZIP2
        name.endsWith(".tar.xz") || name.endsWith(".txz") -> WorkspaceArchiveKind.TAR_XZ
        name.endsWith(".tar.zst") || name.endsWith(".tzst") -> WorkspaceArchiveKind.TAR_ZSTD
        isWorkspaceApk(name) || name.substringAfterLast('.', "") in zipContainers -> WorkspaceArchiveKind.ZIP
        name.endsWith(".7z") -> WorkspaceArchiveKind.SEVEN_Z
        name.endsWith(".rar") || name.endsWith(".cbr") -> WorkspaceArchiveKind.RAR
        name.endsWith(".tar") -> WorkspaceArchiveKind.TAR
        else -> null
    }
}

internal fun workspaceFileRoute(
    path: String,
    mimeType: String = "",
    allowImplicitText: Boolean = true,
): WorkspaceFileRoute {
    if (workspaceArchiveKind(path) != null) return WorkspaceFileRoute.ARCHIVE
    if (mimeType.equals(WORKSPACE_SQLITE_MIME, ignoreCase = true)) return WorkspaceFileRoute.PREVIEW
    val name = path.substringAfterLast('/')
    val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    if (name.indexOf('.') <= 0 && KnownTextFiles.mimeType(name) != null) return WorkspaceFileRoute.TEXT
    if (isWorkspaceSpecialBinaryPreview(path) && !mimeType.startsWith("text/", ignoreCase = true)) {
        return WorkspaceFileRoute.PREVIEW
    }
    val mime = mimeType.lowercase(Locale.ROOT)
    if (mime.startsWith("image/") || mime.startsWith("audio/") || mime.startsWith("video/") ||
        mime in setOf("application/pdf", "application/msword", "application/vnd.ms-excel") ||
        mime in setOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet") ||
        extension in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "heic", "heif", "avif",
            "mp3", "wav", "m4a", "aac", "ogg", "opus", "flac", "mp4", "mkv", "webm", "avi", "mov", "3gp", "pdf", "doc", "docx", "xls", "xlsx")) {
        return WorkspaceFileRoute.PREVIEW
    }
    if (KnownTextFiles.mimeType(name) != null || extension == "lock" || TextMateCatalog.detectLanguage(name) != "text") {
        return WorkspaceFileRoute.TEXT
    }
    // 文件列表需要明确的关联。链接和系统传入的文件仍可按无后缀或文本 MIME 打开。
    if (allowImplicitText && (name.indexOf('.') <= 0 || mime.startsWith("text/") ||
        mime in setOf("application/json", "application/xml", "application/javascript", "application/yaml"))) {
        return WorkspaceFileRoute.TEXT
    }
    return WorkspaceFileRoute.SYSTEM
}
