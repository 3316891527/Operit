package com.ai.assistance.operit.core.chat.tools

import com.ai.assistance.operit.core.chat.attachment.AttachmentInfo
import com.ai.assistance.operit.core.chat.attachment.ChatAttachmentCatalog
import com.ai.assistance.operit.core.chat.attachment.ChatAttachmentReferences
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.chat.media.mediaAttachmentMarkup
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AttachmentToolPathsTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { folder.newFile("attachment_123.zip").apply { writeText("原件") } }
    private val name = "资料.zip"
    private fun scope(workspace: Boolean = false): Pair<ChatAttachmentReferences, String> {
        val catalog = ChatAttachmentCatalog()
        val info = AttachmentInfo(file.path, name, "application/zip", file.length())
        catalog.register("a", folder.root, info)
        val refs = ChatAttachmentReferences("a", workspace, catalog)
        val prompt = refs.project(listOf(PromptTurn(PromptTurnKind.USER, mediaAttachmentMarkup(info)))).single()
        return refs to prompt.content.substringAfterLast("Attachment: ").trim()
    }

    @Test fun readsResolveBeforePermissionWithoutChangingTheOriginalCall() {
        val (refs, ref) = scope()
        for (tool in listOf("read_file", "read_file_part", "read_file_full", "file_exists", "file_info", "grep_code", "grep_context")) {
            val request = AITool(tool, listOf(ToolParameter("path", ref)))
            assertEquals(file.path, AttachmentToolPaths.resolve(request, refs).parameters.single().value)
            assertEquals(name, request.parameters.single().value)
        }
    }

    @Test fun copyAndArchiveOnlyResolveSource() {
        val (refs, ref) = scope()
        for (tool in listOf("copy_file", "unzip_files", "zip_files")) {
            val call = AITool(tool, listOf(ToolParameter("source", ref), ToolParameter("destination", ref)))
            assertEquals(listOf(file.path, ref), AttachmentToolPaths.resolve(call, refs).parameters.map { it.value })
        }
    }

    @Test fun workspaceAndOtherEnvironmentsKeepTheirNames() {
        val (refs, ref) = scope(true)
        assertNotEquals(name, ref)
        val relative = AITool("read_file", listOf(ToolParameter("path", name)))
        assertSame(relative, AttachmentToolPaths.resolve(relative, refs))
        val bound = AITool("read_file", listOf(ToolParameter("path", ref)))
        assertEquals(file.path, AttachmentToolPaths.resolve(bound, refs).parameters.single().value)
        val linux = relative.copy(parameters = relative.parameters + ToolParameter("environment", "linux"))
        assertSame(linux, AttachmentToolPaths.resolve(linux, scope().first))
    }

    @Test fun commandsAndWritesAreNeverInterpolated() {
        val (refs, ref) = scope()
        for (tool in listOf("terminal", "package_proxy", "run_python", "delete_file", "apply_file", "move_file")) {
            val call = AITool(tool, listOf(ToolParameter("path", ref), ToolParameter("command", "cat $ref")))
            assertSame(call, AttachmentToolPaths.resolve(call, refs))
        }
    }

    @Test fun changedMissingAndStaleReferencesAreRejected() {
        val (refs, ref) = scope(true)
        fun rejected(value: String) = assertThrows(IllegalArgumentException::class.java) {
            AttachmentToolPaths.resolve(AITool("read_file", listOf(ToolParameter("path", value))), refs)
        }
        rejected("attachment://expired/$name")
        file.appendText("变化")
        rejected(ref)
        assertTrue(file.delete())
        rejected(ref)
    }

    @Test fun crossEnvironmentCopyUsesOnlyAndroidSource() {
        val (refs, ref) = scope()
        val call = AITool("copy_file", listOf(
            ToolParameter("source", ref), ToolParameter("destination", "/work/item"),
            ToolParameter("source_environment", "android"), ToolParameter("dest_environment", "linux"),
        ))
        val target = AttachmentToolPaths.resolve(call, refs)
        assertEquals(file.path, target.parameters.first().value)
        assertEquals(call.parameters.drop(1), target.parameters.drop(1))
        val linux = call.copy(parameters = call.parameters + ToolParameter("environment", "linux"))
        assertEquals(file.path, AttachmentToolPaths.resolve(linux, refs).parameters.first().value)
    }
}
