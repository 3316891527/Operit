package com.ai.assistance.operit.ui.common.markdown.links

import org.junit.Assert.*
import org.junit.Test

class OfflineAttachmentTest {
    @Test
    fun offlinePolicyPrecedesTheOriginalDocument() {
        val source = "<html><head><title>报告</title></head><body>内容</body></html>"
        val document = offlineDocument(source)
        assertTrue(document.endsWith(source))
        val policy = document.removeSuffix(source)
        assertTrue(policy.contains("Content-Security-Policy"))
        assertTrue(policy.contains("default-src 'none'"))
        assertTrue(policy.contains("form-action 'none'"))
        assertTrue(policy.contains("base-uri 'none'"))
        assertFalse(policy.contains("script-src"))
        assertFalse(policy.contains(".sheet-panel"))
        assertTrue(offlineDocument(source, spreadsheet = true).contains(".sheet-panel{display:block!important}"))
    }

    @Test
    fun longSourceLinesRemainPlainAndDoNotSplitEmoji() {
        val line = "a".repeat(4095) + "📦<b>test</b>"
        val blocks = textBlocks(line)
        assertEquals(line, blocks.joinToString(""))
        assertTrue(blocks.last().startsWith("📦"))
        assertEquals(listOf("a\nb", "x".repeat(4096)), textBlocks("a\nb\n" + "x".repeat(4096)))
    }
}
