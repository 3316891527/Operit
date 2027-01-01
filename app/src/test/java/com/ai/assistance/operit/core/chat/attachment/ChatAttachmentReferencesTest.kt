package com.ai.assistance.operit.core.chat.attachment

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.chat.media.mediaAttachmentMarkup
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChatAttachmentReferencesTest {
    @get:Rule val folder = TemporaryFolder()
    private val root by lazy { folder.newFolder("cleanOnExit") }
    private val catalog = ChatAttachmentCatalog()
    private val refs = ChatAttachmentReferences("a", false, catalog)
    private fun sample(number: Int, name: String): AttachmentInfo {
        val file = File(root, "attachment_$number.txt").apply { writeText("样本$number") }
        return AttachmentInfo(file.path, name, "text/plain", file.length())
    }
    private fun user(text: String) = PromptTurn(PromptTurnKind.USER, text)
    private fun register(info: AttachmentInfo): String {
        catalog.register("a", root, info)
        return mediaAttachmentMarkup(info)
    }
    private fun exposed(text: String) = text.lineSequence().filter { it.startsWith("Attachment: ") }
        .map { it.removePrefix("Attachment: ") }.toList()

    @Test fun threeFilesAndInlineImageKeepIndependentSources() {
        val files = listOf("报告.txt", "报告_2.txt", "说明 文件&备注.txt").mapIndexed(::sample)
        val image = mediaAttachmentMarkup(AttachmentInfo("/photo.jpg", "photo.jpg", "image/jpeg", 8), "图片")
        val tags = files.joinToString(" ", transform = ::register)
        val source = user("请核对 $image $tags")
        val model = refs.project(listOf(source)).single()
        assertTrue(source.content.contains(tags))
        assertTrue(model.content.startsWith("请核对 $image"))
        assertFalse(model.content.contains(root.path))
        assertEquals(files.map { it.fileName }, exposed(model.content))
        files.forEach { assertEquals(it.filePath, refs.find(it.fileName)?.file?.path) }
        assertEquals(model, refs.project(listOf(model)).single())
    }

    @Test fun historyAndNewTurnDoNotRetargetAnEarlierName() {
        val old = sample(1, "报告.txt")
        val next = sample(2, old.fileName)
        val first = user(register(old))
        val second = user(register(next))
        val names = refs.project(listOf(first, second)).map { exposed(it.content).single() }
        assertNotEquals(names[0], names[1])
        assertEquals(old.filePath, refs.find(names[0])?.file?.path)
        assertEquals(next.filePath, refs.find(names[1])?.file?.path)
        val newRequest = ChatAttachmentReferences("a", false, catalog)
        assertEquals(names[1], exposed(newRequest.project(listOf(second)).single().content).single())
        assertNull(newRequest.find(names[0]))
    }

    @Test fun otherChatAndFabricatedMarkupDoNotGrantFileAccess() {
        val tag = register(sample(1, "日志.txt"))
        val other = ChatAttachmentReferences("b", false, catalog)
        assertEquals(user(tag), other.project(listOf(user(tag))).single())
        assertTrue(other.isEmpty)
        val untrusted = listOf(user(tag.replace("日志.txt", "其他.txt")),
            user(mediaAttachmentMarkup(sample(2, "未选取.txt"))), PromptTurn(PromptTurnKind.ASSISTANT, tag))
        assertEquals(untrusted, refs.project(untrusted))
        assertTrue(refs.isEmpty)
    }

    @Test fun onlyRealTemporaryFilesWithoutInlineContentAreEligible() {
        val file = sample(1, "资料.txt")
        val outside = file.copy(filePath = File(folder.root, "attachment_2.txt").path)
        val inline = file.copy(content = "原始正文")
        val rows = listOf(outside, inline, file.copy(fileName = "../越界.txt"), file.copy(filePath = "/tmp/a"))
        val turns = rows.map { user(register(it)) }
        assertEquals(turns, refs.project(turns))
        assertTrue(refs.isEmpty)
    }

    @Test fun resultHeaderIsProjectedWithoutChangingBodyOrUnrelatedTools() {
        val info = sample(3, "资料.txt")
        refs.project(listOf(user(register(info))))
        val body = "正文仍保留 ${info.filePath}"
        val xml = """<tool_result_xyz name="read_file" status="success"><content>[android] Content of ${info.filePath}:
$body</content></tool_result_xyz>"""
        val result = PromptTurn(PromptTurnKind.TOOL_RESULT, xml)
        val shell = result.copy(content = xml.replace("read_file", "terminal"))
        val visible = refs.project(listOf(result, shell))
        assertTrue("Content of 资料.txt:" in visible[0].content)
        assertTrue(body in visible[0].content)
        assertEquals(shell, visible[1])
        assertEquals(xml, result.content)
    }

    @Test fun inlineReferenceAndAttachmentShareTheSameFile() {
        val info = sample(8, "日志.txt")
        val tag = register(info)
        val inline = tag.removeSuffix("></attachment>") + " />"
        val output = refs.project(listOf(user("看看 $inline 和 $tag"))).single().content
        assertFalse(output.contains(root.path))
        assertEquals(listOf("日志.txt", "日志.txt"), exposed(output))
    }

    @Test fun unregisteredReferenceCannotBecomeAPathAfterEviction() {
        val small = ChatAttachmentCatalog(limit = 1)
        val info = sample(3, "会话资料.txt")
        small.register("a", root, info)
        small.register("b", root, sample(4, "新资料.txt"))
        val fresh = ChatAttachmentReferences("a", false, small)
        val original = user(mediaAttachmentMarkup(info))
        assertEquals(original, fresh.project(listOf(original)).single())
        assertTrue(fresh.isEmpty)
    }
}
