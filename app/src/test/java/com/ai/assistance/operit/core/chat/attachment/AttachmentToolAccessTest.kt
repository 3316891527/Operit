package com.ai.assistance.operit.core.chat.attachment

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.tools.prompt.ToolParameterSchema
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AttachmentToolAccessTest {
    private fun tool(name: String, vararg fields: String) = ToolPrompt(
        name, "文件工具", parametersStructured = fields.map { ToolParameterSchema(it, description = it) },
    )
    private val read = tool("read_file", "path")
    private val copy = tool("copy_file", "source", "destination")
    private val tools = listOf(read, copy)
    private val system = PromptTurn(PromptTurnKind.SYSTEM, tools.joinToString("\n"))
    private val access = AttachmentToolAccess()

    private fun route(native: List<ToolPrompt>?, allowed: Boolean = true, packageEnabled: Boolean = false) =
        access.delivery(allowed, native, listOf(system)) { packageEnabled }

    @Test fun requiresOneExposedAndroidReaderAndOnlyAdvertisesRealCopyInputs() {
        assertEquals(AttachmentDelivery.COPY, route(tools))
        assertEquals(AttachmentDelivery.READ, route(listOf(read)))
        assertEquals(AttachmentDelivery.READ, route(listOf(read, tool("copy_file", "source"))))
        assertNull(route(tools, allowed = false))
        for (unsupported in listOf(
            emptyList(), listOf(copy), listOf(tool("proxy", "params")), listOf(tool("read_file", "url"), copy),
            listOf(read, read, copy), listOf(tool("package_proxy", "params"), copy),
        )) assertNull(route(unsupported))
    }

    @Test fun textToolsRequireBothCompositionAndActualSystemDeclaration() {
        assertNull(route(null))
        access.recordTextTools(tools)
        assertEquals(AttachmentDelivery.COPY, route(null))
        assertNull(route(null, allowed = false))
        assertNull(access.delivery(true, null, listOf(system.copy(kind = PromptTurnKind.USER))) { false })
        assertEquals(AttachmentDelivery.READ,
            access.delivery(true, null, listOf(system.copy(content = read.toString()))) { false })
        assertNull(route(emptyList()))
    }

    @Test fun removedToolCannotBeRestoredByMentionOrAnotherLanguage() {
        access.recordTextTools(listOf(copy))
        access.recordTextTools(tools.map { it.copy(description = "File tool") })
        assertNull(route(null))
        assertNull(route(listOf(copy)))
    }

    @Test fun filePackageRequiresBothActivationAndInvocation() {
        val text = listOf(read, tool("use_package", "package_name"))
        val native = text + ToolPrompt("package_proxy", "调用已激活的包", parametersStructured = listOf(
            ToolParameterSchema("tool_name", description = "工具"),
            ToolParameterSchema("params", type = "object", description = "参数"),
        ))
        assertEquals(AttachmentDelivery.READ, route(native))
        assertEquals(AttachmentDelivery.READ, route(text, packageEnabled = true))
        assertEquals(AttachmentDelivery.FILE_PACKAGE, route(native, packageEnabled = true))
        access.recordTextTools(text)
        val prompt = system.copy(content = text.joinToString("\n"))
        assertEquals(AttachmentDelivery.FILE_PACKAGE, access.delivery(true, null, listOf(prompt)) { true })
    }
}
