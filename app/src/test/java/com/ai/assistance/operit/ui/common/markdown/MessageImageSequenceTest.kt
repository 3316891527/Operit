package com.ai.assistance.operit.ui.common.markdown

import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class MessageImageSequenceTest {
    private fun node(type: MarkdownProcessorType, text: String) = MarkdownNodeStable(type, text, emptyList())
    private val image = node(MarkdownProcessorType.IMAGE, "![a](a.png)")
    private val card = node(MarkdownProcessorType.CODE_BLOCK, "```a2ui")
    private val blank = node(MarkdownProcessorType.PLAIN_TEXT, "\n")
    private val markdown = MessagePhoto(PhotoSource.Markdown, "a.png", "a")
    private val studio = MessagePhoto(PhotoSource.Studio, "operit-studio:sample", "")
    private val web = MessagePhoto(PhotoSource.WebCard, "https://example.org/a", "a")

    @Test fun consecutiveImagesPreserveIndicesAndPageOrderAcrossBlankLines() {
        val nodes = listOf(card, blank, image, card, blank, image)
        val sequence = adjacentPhotos(nodes, null, 3, web) { index ->
            when (index) {
                0 -> listOf(studio, web)
                3 -> listOf(web)
                else -> listOf(markdown)
            }
        }
        assertEquals(listOf(studio, web, markdown, web, markdown), sequence.pages)
        assertEquals(3, sequence.initial)
    }

    @Test fun sameUrlInDifferentCellsIsNotDeduplicated() {
        val second = web.copy()
        val sequence = adjacentPhotos(listOf(card), null, 0, second) { listOf(web, second) }
        assertEquals(1, sequence.initial)
        assertSame(second, sequence.pages[sequence.initial])
    }

    @Test fun hiddenAndUnauthorizedNodesDoNotLeakIntoGallery() {
        val nodes = listOf(image, card, image, card, image)
        val result = adjacentPhotos(nodes, setOf(0, 2, 3, 4), 2, markdown) { index ->
            when (index) {
                2 -> listOf(markdown)
                3 -> emptyList()
                else -> error("越过了不可浏览的内容")
            }
        }
        assertEquals(listOf(markdown), result.pages)
        assertEquals(0, result.initial)
    }

    @Test fun textAndNonImageMediaAreBoundaries() {
        val text = node(MarkdownProcessorType.PLAIN_TEXT, "第二组")
        val nodes = listOf(image, text, card, image, image)
        val result = adjacentPhotos(nodes, null, 2, studio) {
            when (it) { 2 -> listOf(studio); 0, 4 -> listOf(markdown); else -> emptyList() }
        }
        assertEquals(listOf(studio), result.pages)
    }
}
