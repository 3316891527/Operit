package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.rendering

import com.ai.assistance.operit.core.chat.media.MediaLinkParser
import com.ai.assistance.operit.core.chat.protocol.ConversationMarkupManager
import com.ai.assistance.operit.data.preferences.ToolCollapseMode
import com.ai.assistance.operit.ui.common.markdown.MarkdownGroupedItem
import com.ai.assistance.operit.ui.common.markdown.completedResponseProcess
import com.ai.assistance.operit.ui.features.conversation.chat.waifu.WaifuMessageProcessor
import com.ai.assistance.operit.ui.features.conversation.chat.waifu.WaifuProcessItem
import com.ai.assistance.operit.ui.features.conversation.chat.waifu.isWaifuReplyNode
import com.ai.assistance.operit.ui.features.conversation.chat.waifu.isWaifuStandaloneNode
import com.ai.assistance.operit.ui.features.conversation.chat.waifu.waifuProcessItems
import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatImageReferenceTest {
    private val id = "34b54f15-8f43-4d0b-a7ed-f8d580754bd2"
    private val image = """<link type="image" id="$id"></link>"""
    private fun xml(value: String) = MarkdownNodeStable(MarkdownProcessorType.XML_BLOCK, value, emptyList())
    private val call = xml("""<tool_a1 name="read_file"></tool_a1>""")
    private val result = xml("""<tool_result_a1 name="read_file"><content>截图</content></tool_result_a1>""")
    private val body = xml("正文").copy(type = MarkdownProcessorType.PLAIN_TEXT)
    private val parallel = listOf(call, call, result, xml(image), result, xml(image))

    @Test fun actualModelProjectionRemainsReadableButCreatesNoRow() {
        val (_, links) = ConversationMarkupManager.splitImageLinksForModel("截图 $image") { it == id }
        assertEquals(image, links)
        val nodes = listOf(xml(links))
        val groups = ThinkToolsXmlNodeGrouper(true).group(nodes, "read")
        assertTrue(buildThinkToolsRows(groups, nodes, emptyMap()) { error("引用不生成标题") }.isEmpty())
        assertEquals(listOf(id), MediaLinkParser.extractImageLinkIds(nodes.single().content))
    }

    @Test fun onlyEmptyProtocolXmlIsHiddenIncludingTheStreamingClose() {
        val start = image.substringBefore("</link>")
        for (end in listOf("", "<", "</li", "</link>")) {
            assertFalse(isVisibleChatXmlContent(start + end, true, true))
        }
        assertFalse(isVisibleChatXmlContent("  <link id='$id' type='image' />\n", true, true))
        val visible = listOf(
            image.replace(id, "error"), image.replace(id, "示例"), image.replace("image", "file"),
            image.replace("image", "audio"), image.replace("image", "video"), image.replace("type=", "data-type="),
            "${start}说明</link>", image + "正文", "<link href='a'>普通链接</link>", "<box>$image</box>",
        )
        visible.forEach { assertTrue(it, isVisibleChatXmlContent(it, true, true)) }
        for (type in listOf(MarkdownProcessorType.PLAIN_TEXT, MarkdownProcessorType.CODE_BLOCK)) {
            assertTrue(isVisibleChatMarkdownNode(xml(image).copy(type = type), true, true))
        }
    }

    @Test fun parallelResultsKeepTheirIndicesAndOneHeaderInEveryMode() {
        for (mode in ToolCollapseMode.values()) {
            val grouper = ThinkToolsXmlNodeGrouper(true, toolCollapseMode = mode)
            val groups = grouper.group(parallel, "read")
            val group = groups.single() as MarkdownGroupedItem.Group
            val info = grouper.describeGroup(group, parallel, isMessageStreaming = true)
            assertEquals(2, info.toolCount)
            assertTrue(info.autoExpand)
            val rows = buildThinkToolsRows(groups, parallel, emptyMap()) { info }
            assertEquals(listOf(0, 1, 2, 4), rows.filterIsInstance<ThinkToolsRow.Content>().map { it.index })
            val folded = buildThinkToolsRows(groups, parallel, mapOf(group.stableKey to false)) { info }
            assertTrue(folded.single() is ThinkToolsRow.Header)
        }
    }

    @Test fun imageIsNeitherProgressTextNorTheFinalAnswer() {
        assertNull(completedResponseProcess(parallel))
        assertEquals(parallel.lastIndex, checkNotNull(completedResponseProcess(parallel + body)).foldEnd)
        val grouper = ThinkToolsXmlNodeGrouper(true, toolCollapseMode = ToolCollapseMode.FULL)
        val first = grouper.group(parallel.take(3), "read").single() as MarkdownGroupedItem.Group
        assertTrue(grouper.describeGroup(first, parallel, true).autoExpand)
        assertFalse(grouper.describeGroup(first, parallel + body, true).autoExpand)
        assertFalse(grouper.describeGroup(first, parallel + xml("<link>正文</link>"), true).autoExpand)
    }

    @Test fun thinkingAndSearchStayGroupedButTextStillSplitsBatches() {
        val grouper = ThinkToolsXmlNodeGrouper(true)
        val search = xml("<search>资料</search>")
        val nodes = listOf(xml("<think>检查</think>")) + parallel + body + listOf(search, xml(image), search)
        val groups = grouper.group(nodes, "read").filterIsInstance<MarkdownGroupedItem.Group>()
        assertEquals(2, groups.size)
        assertEquals(2, grouper.describeGroup(groups.first(), nodes, false).toolCount)
        assertEquals(2, grouper.describeGroup(groups.last(), nodes, false).searchCount)
    }

    @Test fun waifuReferenceDoesNotTakeTheAvatarOrInterruptSameNamePairing() {
        assertFalse(isWaifuReplyNode(xml(image)))
        assertFalse(isWaifuStandaloneNode(xml(image)) { true })
        assertTrue(isWaifuStandaloneNode(xml("<link>卡片</link>")) { true })
        assertTrue(WaifuMessageProcessor.isProcessOnlyMessage(parallel.joinToString("\n") { it.content }))
        val process = waifuProcessItems(parallel, true)
        assertEquals(listOf(WaifuProcessItem.Tool(0, 2), WaifuProcessItem.Tool(1, 4)), process.items)
    }
}
