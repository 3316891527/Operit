package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import java.util.Locale

private enum class WorkspaceSpecialBinaryKind { FONT, SQLITE }

private fun workspaceSpecialBinaryKind(path: String): WorkspaceSpecialBinaryKind? =
    when (path.substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "ttf", "otf" -> WorkspaceSpecialBinaryKind.FONT
        "db", "sqlite", "sqlite3" -> WorkspaceSpecialBinaryKind.SQLITE
        else -> null
    }

internal fun isWorkspaceSpecialBinaryPreview(path: String): Boolean = workspaceSpecialBinaryKind(path) != null

// 显式以文本打开时保留文本会话，预览类型由实际打开路由决定。
internal val OpenFileInfo.isFontPreview: Boolean
    get() = !mimeType.startsWith("text/", ignoreCase = true) && workspaceSpecialBinaryKind(path) == WorkspaceSpecialBinaryKind.FONT

internal val OpenFileInfo.isSqlitePreview: Boolean
    get() = !mimeType.startsWith("text/", ignoreCase = true) && workspaceSpecialBinaryKind(path) == WorkspaceSpecialBinaryKind.SQLITE

internal val OpenFileInfo.delimitedPreviewSeparator: Char?
    get() = when (path.substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "csv" -> ','
        "tsv" -> '\t'
        else -> null
    }
