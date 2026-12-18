package com.ai.assistance.operit.ui.features.conversation.workspace.browser

import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.WorkspaceArchiveKind
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.WorkspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.workspaceArchiveExtension
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.workspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.WORKSPACE_SQLITE_MIME
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.isAudio
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.isFontPreview
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.isHtml
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.isImage
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.isReadOnlyPreview
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.isSqlitePreview
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.isVideo
import com.ai.assistance.operit.ui.features.conversation.workspace.reopenAs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WorkspaceOpenAsTest {
    private suspend fun known(path: String, mime: String) =
        workspaceBrowserOpen(path, mime) { error("已识别的文件不应加载高亮配置：$path") }

    @Test fun svgUsesTheMenuOnlyForSingleFileOpening() = runBlocking {
        for (path in listOf("/icons/app.SvG", "icon.svg")) {
            assertEquals(WorkspaceBrowserOpen.SvgMenu, known(path, "image/svg+xml"))
            assertEquals(WorkspaceFileRoute.PREVIEW, workspaceFileRoute(path, "image/svg+xml"))
        }
        assertEquals(WorkspaceOpenAs.TEXT.action(), known("/icon.svg/name.txt", "text/plain"))
        assertEquals(WorkspaceBrowserOpen.Choose, workspaceBrowserOpen("svg", "application/octet-stream") { false })
    }

    @Test fun unknownNamesAskEveryTimeWithoutChangingLinkRouting() = runBlocking {
        for (path in listOf("payload.zzzoperit", "payload_90210", ".payload_90210", "Main.class", "icon.svg.zzzoperit")) {
            for (mime in listOf("application/octet-stream", "text/plain", "text/x-unknown")) {
                assertEquals(path, WorkspaceBrowserOpen.Choose, workspaceBrowserOpen(path, mime) { false })
            }
        }
        assertEquals(WorkspaceFileRoute.SYSTEM, workspaceFileRoute("payload.zzzoperit"))
        assertEquals(WorkspaceFileRoute.TEXT, workspaceFileRoute("payload_90210"))
        assertEquals(WorkspaceFileRoute.TEXT, workspaceFileRoute("payload.zzzoperit", "text/plain"))
        assertEquals(WorkspaceOpenAs.TEXT.action(), workspaceBrowserOpen("payload_90210", "text/plain") { true })
        assertEquals(WorkspaceBrowserOpen.Choose, workspaceBrowserOpen("payload_90210", "text/plain") { false })
    }

    @Test fun recognizedTypesKeepTheirActions() = runBlocking {
        for (path in listOf("README", ".env", "src/file.kt", "entry.zig", "data.csv", "yarn.lock", "index.html")) {
            assertEquals(path, WorkspaceOpenAs.TEXT.action(), known(path, "application/octet-stream"))
        }
        assertEquals(WorkspaceOpenAs.TEXT.action(), known("src/app.ts", "text/plain"))
        assertEquals(WorkspaceBrowserOpen.Archive(false, true), known("app.APK.1", ""))
        assertEquals(WorkspaceBrowserOpen.Archive(false, false), known("files.tar.gz", ""))
        for ((path, mime) in mapOf("payload_90210" to WORKSPACE_SQLITE_MIME, "clip.ts" to "video/mp2t",
            "font.otf" to "font/otf", "doc.pdf" to "application/pdf", "song.mp3" to "audio/mpeg", "photo.png" to "image/png")) {
            assertEquals(path, WorkspaceBrowserOpen.File(mime), known(path, mime))
        }
    }

    @Test fun choiceOrderAndReadModesAreExplicit() {
        assertEquals(listOf(
            WorkspaceBrowserOpen.File("text/plain", true), WorkspaceBrowserOpen.Archive(true, false),
            WorkspaceBrowserOpen.File("image/*"), WorkspaceBrowserOpen.File("audio/*"), WorkspaceBrowserOpen.File("video/*"),
            WorkspaceBrowserOpen.File("text/xml", true), WorkspaceBrowserOpen.Archive(true, true), WorkspaceBrowserOpen.File("font/*"),
            WorkspaceBrowserOpen.File("text/html", true), WorkspaceBrowserOpen.SvgMenu, WorkspaceBrowserOpen.File(WORKSPACE_SQLITE_MIME),
        ), WorkspaceOpenAs.entries.map { it.action() })
        assertThrows(IllegalStateException::class.java) { workspaceArchiveExtension(WorkspaceArchiveKind.DETECT) }
    }

    private fun file(choice: WorkspaceOpenAs): OpenFileInfo {
        val action = choice.action() as WorkspaceBrowserOpen.File
        return OpenFileInfo("/example/00.zzzoperit", if (action.readText) "源码" else "", 3L,
            mimeType = action.mime, environment = "linux")
    }

    @Test fun explicitViewersDoNotDependOnTheExtension() {
        assertTrue(file(WorkspaceOpenAs.IMAGE).isImage)
        assertTrue(file(WorkspaceOpenAs.AUDIO).isAudio)
        assertTrue(file(WorkspaceOpenAs.VIDEO).isVideo)
        assertTrue(file(WorkspaceOpenAs.FONT).isFontPreview)
        assertTrue(file(WorkspaceOpenAs.SQLITE).isSqlitePreview)
        assertTrue(file(WorkspaceOpenAs.HTML).isHtml)
        assertFalse(file(WorkspaceOpenAs.XML).isReadOnlyPreview)
        assertFalse(file(WorkspaceOpenAs.TEXT).isHtml)
    }

    @Test fun switchingModesKeepsTheEditingBufferAndProtectsUnsavedText() {
        val text = file(WorkspaceOpenAs.TEXT).copy(content = "未保存内容")
        val image = file(WorkspaceOpenAs.IMAGE)
        assertSame(text, text.reopenAs(file(WorkspaceOpenAs.TEXT), true))
        for (choice in listOf(WorkspaceOpenAs.XML, WorkspaceOpenAs.HTML)) {
            val request = file(choice)
            assertEquals(text.copy(mimeType = request.mimeType), text.reopenAs(request, true))
        }
        assertNull(text.reopenAs(image, true))
        assertSame(image, text.reopenAs(image, false))
        assertSame(text, image.reopenAs(text, false))
        assertEquals(file(WorkspaceOpenAs.VIDEO), image.reopenAs(file(WorkspaceOpenAs.VIDEO), false))
        assertThrows(IllegalArgumentException::class.java) { text.reopenAs(image.copy(environment = "android"), false) }
    }
}
