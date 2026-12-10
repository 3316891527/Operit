package com.ai.assistance.operit.ui.common.markdown

import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class NestedInlineNodeCacheTest {
    private val cache = NestedInlineNodeCache { content ->
        listOf(MarkdownNodeStable(MarkdownProcessorType.PLAIN_TEXT, content, emptyList()))
    }

    @Test
    fun returnsOversizedContentAndKeepsExistingSmallEntries() {
        val small = cache.getOrParse("短文本")
        val longText = "长段落内容".repeat(60_000)
        val first = cache.getOrParse(longText)
        val second = cache.getOrParse(longText)
        assertEquals(longText, first.single().content)
        assertEquals(first, second)
        assertNotSame(first, second)
        assertSame(small, cache.getOrParse("短文本"))
    }

    @Test
    fun evictsOlderEntriesWhenTheirTextsExceedTheBudget() {
        val paragraph = "聊天历史".repeat(10_000)
        val firstKey = "第一篇$paragraph"
        val first = cache.getOrParse(firstKey)
        repeat(6) { cache.getOrParse("中间第$it 篇$paragraph") }
        val recentKey = "最近的一篇$paragraph"
        val recent = cache.getOrParse(recentKey)
        assertSame(recent, cache.getOrParse(recentKey))
        assertNotSame(first, cache.getOrParse(firstKey))
    }

    @Test
    fun capsShortEntriesAndKeepsRecentlyAccessedResults() {
        val first = cache.getOrParse("第 0 项")
        val second = cache.getOrParse("第 1 项")
        for (index in 2..255) cache.getOrParse("第 $index 项")
        assertSame(first, cache.getOrParse("第 0 项"))
        cache.getOrParse("第 256 项")
        assertSame(first, cache.getOrParse("第 0 项"))
        assertNotSame(second, cache.getOrParse("第 1 项"))
    }
}
