package com.ai.assistance.operit.core.chat.tools

import com.ai.assistance.operit.core.chat.attachment.AttachmentDelivery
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
    private fun scope(
        workspace: Boolean = false,
        delivery: AttachmentDelivery = AttachmentDelivery.READ,
    ): Pair<ChatAttachmentReferences, String> {
        val catalog = ChatAttachmentCatalog()
        val info = AttachmentInfo(file.path, name, "application/zip", file.length())
        catalog.register("a", folder.root, info)
        val refs = ChatAttachmentReferences("a", workspace, catalog, delivery)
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

    @Test fun builtInPackageOnlyExpandsTheAndroidSourceBeforeApproval() {
        val (refs, ref) = scope(true, AttachmentDelivery.FILE_PACKAGE)
        fun proxy(target: String, env: String = "android") = AITool("package_proxy", listOf(
            ToolParameter("tool_name", target),
            ToolParameter("params", org.json.JSONObject().put("source", ref).put("destination", ref)
                .put("source_environment", env).put("dest_environment", "linux").put("recursive", false).toString()),
        ))
        val request = proxy("extended_file_tools:copy_file")
        val resolved = AttachmentToolPaths.resolve(request, refs) { true }
        val params = org.json.JSONObject(resolved.parameters.last().value)
        assertEquals(file.path, params.getString("source"))
        assertEquals(ref, params.getString("destination"))
        assertEquals("linux", params.getString("dest_environment"))
        assertFalse(params.getBoolean("recursive"))
        assertSame(request, AttachmentToolPaths.resolve(request, refs) { false })
        assertSame(request, AttachmentToolPaths.resolve(request, scope().first) { true })
        for (other in listOf(proxy("other:copy_file"), proxy("extended_file_tools:move_file"),
            proxy("extended_file_tools:copy_file", "linux"), proxy("copy_file"))) {
            assertSame(other, AttachmentToolPaths.resolve(other, refs) { true })
        }
        file.appendText("失效")
        assertThrows(IllegalArgumentException::class.java) { AttachmentToolPaths.resolve(request, refs) { true } }
    }

    @Test fun qualifiedTextToolResolvesArchiveButNotCommands() {
        val (refs, ref) = scope(true, AttachmentDelivery.FILE_PACKAGE)
        val call = AITool("extended_file_tools:unzip_files", listOf(ToolParameter("source", ref)))
        assertEquals(file.path, AttachmentToolPaths.resolve(call, refs) { true }.parameters.single().value)
        val command = call.copy(name = "extended_file_tools:terminal")
        assertSame(command, AttachmentToolPaths.resolve(command, refs) { true })
    }
}
