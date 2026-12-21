package com.ai.assistance.operit.services.core

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ChatMessagePageMetadata
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatDisplayPageMetadataTest {
    @Test
    fun newerPageReadsOnlyOneWindowAndNeverDecodesTheOtherSeventyRows() = runBlocking {
        val metadata = (201L..280L).map { ChatMessagePageMetadata(if (it % 2L == 1L) "user" else "ai", it) }
        val reads = mutableListOf<LongRange>()
        val messages = loadNextDisplayPage(metadata) { first, last ->
            reads.add(first..last)
            (first..last).map { ChatMessage(sender = "ai", timestamp = it) }
        }
        assertEquals(listOf(201L..210L), reads)
        assertEquals((201L..210L).toList(), messages.map { it.timestamp })
    }

    @Test
    fun forwardPagingMatchesOldBoundariesForSummaryAndPartialBatches() = runBlocking {
        for (senders in listOf(
            listOf("ai", "summary", "user", "ai", "summary", "ai"),
            List(80) { "ai" },
            List(33) { if (it % 3 == 0) "user" else "ai" },
            listOf("summary"),
        )) {
            val rows = senders.mapIndexed { index, sender -> ChatMessage(sender = sender, timestamp = index * 3L + 1) }
            val metadata = rows.map { ChatMessagePageMetadata(it.sender, it.timestamp) }
            val page = loadNextDisplayPage(metadata) { start, end -> rows.filter { it.timestamp in start..end } }
            assertEquals(takeOldestDisplayPages(rows, 1), page)
        }
        assertTrue(loadNextDisplayPage(emptyList()) { _, _ -> error("空窗口不应读取正文") }.isEmpty())
    }

    @Test
    fun repeatedTurnsAfterSearchKeepOneAdjacentPageAndDoNotSkipMessages() = runBlocking {
        val history = (1L..600L).map { ChatMessage(sender = if (it % 2L == 1L) "user" else "ai", timestamp = it) }
        val metadata = history.map { ChatMessagePageMetadata(it.sender, it.timestamp) }
        val ranges = resolveDisplayPageRangesFromMetadata(metadata)
        val target = ranges.first { 105L in it.startTimestampInclusive..it.endTimestampInclusive }
        val initial = history.drop(target.startIndex).take(20)
        var window = initial
        repeat(30) {
            val previous = takeNewestDisplayPages(history.filter { it.timestamp < window.first().timestamp }, 1)
            window = previous + takeOldestDisplayPages(window, 1)
            val newer = loadNextDisplayPage(metadata.filter { it.timestamp > window.last().timestamp }.take(80)) { first, last ->
                history.filter { it.timestamp in first..last }
            }
            window = takeNewestDisplayPages(window, 1) + newer
            assertEquals(initial, window)
            assertEquals(2, countDisplayPages(window))
        }
    }

    @Test
    fun displayLoadingGateRejectsAnotherTurnUntilReleased() {
        val controller = CurrentChatWindowController()
        assertTrue(controller.beginLoadingDisplayWindow())
        assertEquals(false, controller.beginLoadingDisplayWindow())
        controller.finishLoadingDisplayWindowFailure()
        assertTrue(controller.beginLoadingDisplayWindow())
        controller.reset()
        assertEquals(false, controller.isLoadingDisplayWindow.value)
    }

    @Test
    fun latestPageSelectsTenMessagesFromEightyMetadataRows() {
        val messages = (1L..80L).map { timestamp ->
            ChatMessagePageMetadata(
                sender = if (timestamp % 2L == 1L) "user" else "ai",
                timestamp = timestamp,
            )
        }
        val latest = resolveDisplayPageRangesFromMetadata(messages).last()
        assertEquals(71L, latest.startTimestampInclusive)
        assertEquals(80L, latest.endTimestampInclusive)
        assertEquals(10, latest.endIndexExclusive - latest.startIndex)
    }

    @Test
    fun summaryStartsPageBeforeFiveUserMessages() {
        val messages = listOf("user", "ai", "user", "ai", "summary", "ai", "user", "ai")
            .mapIndexed { index, sender -> ChatMessagePageMetadata(sender, index.toLong() + 1L) }
        val pages = resolveDisplayPageRangesFromMetadata(messages)
        assertEquals(2, pages.size)
        assertEquals(5L, pages.last().startTimestampInclusive)
        assertEquals(8L, pages.last().endTimestampInclusive)
        assertEquals(4L, pages.first().endTimestampInclusive)
    }

    @Test
    fun emptyAndAiOnlyHistoriesKeepTheirBoundaries() {
        assertTrue(resolveDisplayPageRangesFromMetadata(emptyList()).isEmpty())
        val messages = (1L..3L).map { ChatMessagePageMetadata("ai", it) }
        val page = resolveDisplayPageRangesFromMetadata(messages).single()
        assertEquals(1L, page.startTimestampInclusive)
        assertEquals(3L, page.endTimestampInclusive)
    }
}
