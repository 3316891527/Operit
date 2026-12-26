package com.ai.assistance.operit.ui.features.conversation.workspace

import com.ai.assistance.operit.core.workspace.files.OpenFileInfo
import com.ai.assistance.operit.core.workspace.files.key
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceLocation
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.workspaceChild
import com.ai.assistance.operit.core.workspace.files.isImage
import com.ai.assistance.operit.core.workspace.files.workspaceMimeTypeForPath

/** 只使用已做完权限、隐藏项、搜索及排序处理的目录。归档临时文件和外部跳转不会扩展目录。 */
internal fun visibleImageSiblings(
    directory: WorkspaceLocation,
    visible: List<DirectoryEntry>,
    opened: OpenFileInfo,
): List<OpenFileInfo> {
    if (!opened.isImage || opened.environment != directory.environment) return emptyList()
    val files = visible.mapNotNull { entry ->
        if (entry.isDirectory || entry.name == "." || entry.name == ".." || '/' in entry.name || '\u0000' in entry.name) {
            return@mapNotNull null
        }
        val path = workspaceChild(directory, entry.name).path
        if (path == opened.path) return@mapNotNull opened.copy()
        val mime = workspaceMimeTypeForPath(path)
        if (!mime.startsWith("image/")) return@mapNotNull null
        OpenFileInfo(path, "", opened.lastModified, mimeType = mime, environment = directory.environment)
    }
    return if (files.size > 1 && files.any { it.key == opened.key }) files else emptyList()
}
