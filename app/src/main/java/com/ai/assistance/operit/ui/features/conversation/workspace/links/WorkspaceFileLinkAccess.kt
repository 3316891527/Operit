package com.ai.assistance.operit.ui.features.conversation.workspace.links

import android.content.Context
import java.io.File
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.FileExistsData
import com.ai.assistance.operit.core.tools.permissions.AndroidPermissionLevel
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.data.preferences.androidPermissionPreferences
import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.WorkspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.workspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.FileBrowserOperations
import com.ai.assistance.operit.ui.features.conversation.workspace.changes.WorkspaceChangeAccess
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.workspaceMimeTypeForFile
import com.ai.assistance.operit.ui.features.conversation.workspace.text.readWorkspaceTextFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 只做格式分派，不允许附件进入编辑器、归档写入或系统打开分支。 */
internal enum class AttachmentPreview { HTML, TABLE, TEXT, IMAGE, AUDIO, VIDEO, DOCUMENT, BINARY, ARCHIVE, UNSUPPORTED }

internal fun attachmentPreview(name: String, mime: String): AttachmentPreview = when (workspaceFileRoute(name, mime)) {
    WorkspaceFileRoute.ARCHIVE -> AttachmentPreview.ARCHIVE
    WorkspaceFileRoute.SYSTEM -> AttachmentPreview.UNSUPPORTED
    WorkspaceFileRoute.TEXT -> when (mime) {
        "text/html" -> AttachmentPreview.HTML
        "text/csv", "text/tab-separated-values" -> AttachmentPreview.TABLE
        else -> AttachmentPreview.TEXT
    }
    WorkspaceFileRoute.PREVIEW -> when {
        mime.startsWith("image/") -> AttachmentPreview.IMAGE
        mime.startsWith("audio/") -> AttachmentPreview.AUDIO
        mime.startsWith("video/") -> AttachmentPreview.VIDEO
        mime in setOf("application/pdf", "application/vnd.sqlite3", "font/ttf", "font/otf") -> AttachmentPreview.BINARY
        name.substringAfterLast('.').lowercase() in setOf("doc", "docx", "xls", "xlsx") -> AttachmentPreview.DOCUMENT
        else -> AttachmentPreview.UNSUPPORTED
    }
}

internal data class WorkspaceFileLinkContent(val info: FileExistsData, val file: OpenFileInfo?, val route: WorkspaceFileRoute)

/** 普通链接与差异页共享一次实际读取，差异页成功读取后才创建查看窗口。 */
internal suspend fun readWorkspaceFileLink(context: Context, target: WorkspaceFileLink, expectedBackend: String? = null): WorkspaceFileLinkContent = withContext(Dispatchers.IO) {
    checkWorkspaceFileBackend(context, expectedBackend, target.environment)
    if (expectedBackend != null && target.environment == "android" &&
        androidPermissionPreferences.getPreferredPermissionLevel() !in setOf(AndroidPermissionLevel.ADMIN, AndroidPermissionLevel.ROOT)) {
        try {
            Os.stat(target.path)
            if (!Os.access(target.path, OsConstants.R_OK)) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.PERMISSION)
        } catch (failure: ErrnoException) {
            when (failure.errno) {
                OsConstants.ENOENT, OsConstants.ENOTDIR -> throw WorkspaceFileOpenException(WorkspaceFileOpenReason.MISSING, failure.message)
                OsConstants.EACCES, OsConstants.EPERM -> throw WorkspaceFileOpenException(WorkspaceFileOpenReason.PERMISSION, failure.message)
                else -> throw failure
            }
        }
    }
    val handler = AIToolHandler.getInstance(context)
    val operations = FileBrowserOperations(context)
    val parameters = listOf(
        ToolParameter("path", target.path),
        ToolParameter("environment", target.environment),
    )
    // 链接可能指向目录，需要区分入口；应用可读文件的元数据不经 Shell 查询。
    val info = if (target.environment == "android" && File(target.path).canRead()) {
        val stat = Os.stat(target.path)
        FileExistsData(path = target.path, exists = true, isDirectory = OsConstants.S_ISDIR(stat.st_mode), size = stat.st_size)
    } else {
        val exists = handler.executeTool(AITool("file_exists", parameters))
        check(exists.success) { exists.error.orEmpty() }
        val result = exists.result
        check(result is FileExistsData) { "Invalid file metadata response" }
        result
    }
    if (!info.exists) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.MISSING)
    if (expectedBackend != null && target.editAsText && info.isDirectory) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.DIRECTORY)
    val mimeType = when {
        info.isDirectory -> ""
        target.editAsText -> "text/plain"
        else -> target.resolvedMime ?: workspaceMimeTypeForFile(context, target.path, target.environment)
    }
    val route = if (target.editAsText && !info.isDirectory) WorkspaceFileRoute.TEXT else workspaceFileRoute(target.path, mimeType)
    val openedFile = if (info.isDirectory) null else {
        when {
            route == WorkspaceFileRoute.ARCHIVE -> null
            route == WorkspaceFileRoute.PREVIEW ->
                OpenFileInfo(target.path, "", System.currentTimeMillis(),
                    mimeType = mimeType, environment = target.environment)
            route == WorkspaceFileRoute.TEXT -> {
                val (content, encoding) = readWorkspaceTextFile(context, target.path, target.environment)
                val initialLine = if (target.anchor == null) target.line else {
                    checkNotNull(findWorkspaceMarkdownAnchorLine(content, target.anchor)) {
                        context.getString(R.string.workspace_markdown_anchor_not_found, target.anchor)
                    }
                }
                OpenFileInfo(target.path, content, System.currentTimeMillis(),
                    mimeType = "text/plain", environment = target.environment,
                    initialLine = initialLine, textEncoding = encoding.name)
            }
            else -> { operations.externalOpen(target.path, target.environment, false); null }
        }
    }
    checkWorkspaceFileBackend(context, expectedBackend, target.environment)
    WorkspaceFileLinkContent(info, openedFile, route)
}

internal fun checkWorkspaceFileBackend(context: Context, expected: String?, environment: String) {
    if (expected != null && WorkspaceChangeAccess.backend(context, environment) != expected)
        throw WorkspaceFileOpenException(WorkspaceFileOpenReason.BACKEND)
}

internal fun workspaceFileOpenMessage(context: Context, path: String, failure: Throwable): String {
    val reason = workspaceFileOpenReason(failure)
    val label = context.getString(when (reason) {
        WorkspaceFileOpenReason.MISSING -> R.string.workspace_open_missing
        WorkspaceFileOpenReason.PERMISSION -> R.string.workspace_open_permission
        WorkspaceFileOpenReason.BACKEND -> R.string.workspace_open_backend
        WorkspaceFileOpenReason.DIRECTORY -> R.string.workspace_open_directory
        WorkspaceFileOpenReason.TOO_LARGE -> R.string.workspace_text_memory_low
        WorkspaceFileOpenReason.NOT_TEXT -> R.string.workspace_open_not_text
        WorkspaceFileOpenReason.READ_FAILED -> R.string.workspace_open_failed
    })
    return listOfNotNull(label, path.takeIf { it.isNotBlank() }, failure.message?.takeIf { it.isNotBlank() }).joinToString("\n")
}
