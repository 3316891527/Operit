package com.ai.assistance.operit.ui.features.conversation.workspace.browser

import com.ai.assistance.operit.ui.features.conversation.workspace.archive.WorkspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.workspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.isWorkspaceApk
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.WORKSPACE_SQLITE_MIME
import com.ai.assistance.operit.ui.features.conversation.workspace.svg.isWorkspaceSvg

/** 顺序即文件浏览器内置打开方式的展示顺序。选择只影响本次打开，不更改文件关联。 */
internal enum class WorkspaceOpenAs { TEXT, ARCHIVE, IMAGE, AUDIO, VIDEO, XML, APK, FONT, HTML, SVG, SQLITE }

internal sealed interface WorkspaceBrowserOpen {
    data object Choose : WorkspaceBrowserOpen
    data object SvgMenu : WorkspaceBrowserOpen
    data class Archive(val manual: Boolean, val apk: Boolean) : WorkspaceBrowserOpen
    data class File(val mime: String, val readText: Boolean = false) : WorkspaceBrowserOpen
}

/** 显式选择优先于后缀，避免查看图像或编辑源码时再次弹出选择器。 */
internal fun WorkspaceOpenAs.action(): WorkspaceBrowserOpen =
    when (this) {
        WorkspaceOpenAs.TEXT -> WorkspaceBrowserOpen.File("text/plain", readText = true)
        WorkspaceOpenAs.ARCHIVE -> WorkspaceBrowserOpen.Archive(manual = true, apk = false)
        WorkspaceOpenAs.IMAGE -> WorkspaceBrowserOpen.File("image/*")
        WorkspaceOpenAs.AUDIO -> WorkspaceBrowserOpen.File("audio/*")
        WorkspaceOpenAs.VIDEO -> WorkspaceBrowserOpen.File("video/*")
        WorkspaceOpenAs.XML -> WorkspaceBrowserOpen.File("text/xml", readText = true)
        WorkspaceOpenAs.APK -> WorkspaceBrowserOpen.Archive(manual = true, apk = true)
        WorkspaceOpenAs.FONT -> WorkspaceBrowserOpen.File("font/*")
        WorkspaceOpenAs.HTML -> WorkspaceBrowserOpen.File("text/html", readText = true)
        WorkspaceOpenAs.SVG -> WorkspaceBrowserOpen.SvgMenu
        WorkspaceOpenAs.SQLITE -> WorkspaceBrowserOpen.File(WORKSPACE_SQLITE_MIME)
    }

/** 关联查询按需执行：已有预览、已知文本和归档不加载自定义高亮配置。 */
internal suspend fun workspaceBrowserOpen(
    path: String,
    mime: String,
    hasTextAssociation: suspend () -> Boolean,
): WorkspaceBrowserOpen {
    if (isWorkspaceSvg(path)) return WorkspaceBrowserOpen.SvgMenu
    return when (workspaceFileRoute(path, mime, allowImplicitText = false)) {
        WorkspaceFileRoute.ARCHIVE -> WorkspaceBrowserOpen.Archive(manual = false, apk = isWorkspaceApk(path))
        WorkspaceFileRoute.TEXT -> WorkspaceOpenAs.TEXT.action()
        WorkspaceFileRoute.PREVIEW -> WorkspaceBrowserOpen.File(mime)
        WorkspaceFileRoute.SYSTEM -> if (hasTextAssociation()) WorkspaceOpenAs.TEXT.action() else WorkspaceBrowserOpen.Choose
    }
}
