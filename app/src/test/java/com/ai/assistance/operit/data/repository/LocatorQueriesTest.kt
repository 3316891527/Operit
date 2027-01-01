package com.ai.assistance.operit.data.repository

import com.ai.assistance.operit.data.model.LocatorPreviewRow
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocatorQueriesTest {
    private fun row(time: Long, preview: String?) = LocatorPreviewRow(
        time, "user", "NORMAL", true, preview, preview?.length ?: 0,
    )

    @Test fun searchCountsUnmatchedAndHiddenRowsAndKeepsTimestampTies() = runBlocking {
        val rows = listOf(row(1, null), row(2, null), row(2, "甲"), row(2, "乙"), row(4, "丙"))
        val result = indexLocatorRows(rows)
        assertEquals(listOf(1, 1, 4), result.map { it.messageIndex })
        assertEquals(listOf("甲", "乙", "丙"), result.map { it.previewContent })
        assertTrue(result.all { it.isFavorite })
    }

    @Test fun emptyPreviewIsNotASearchMiss() = runBlocking {
        val hidden = row(1, "").copy(displayMode = "HIDDEN_PLACEHOLDER")
        val result = indexLocatorRows(listOf(hidden, row(2, "正文")))
        assertEquals(listOf(0, 1), result.map { it.messageIndex })
        assertEquals(0, result.first().contentLength)
        assertTrue(indexLocatorRows(emptyList()).isEmpty())
    }

    @Test fun fourReadersShareOneScanAndCompletedResultsAreNotCached() = runBlocking {
        withTimeout(5000) {
            val starts = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val queries = LocatorQueries { _, term ->
                starts.incrementAndGet()
                started.complete(Unit)
                release.await()
                indexLocatorRows(listOf(row(1, term)))
            }
            val readers = List(4) { n ->
                async(start = CoroutineStart.UNDISPATCHED) { queries.load("a", if (n == 0) " x " else "x") }
            }
            started.await()
            readers.first().cancelAndJoin()
            release.complete(Unit)
            for (reader in readers.drop(1)) assertEquals("x", reader.await().single().previewContent)
            assertEquals(1, starts.get())
            queries.load("a", "x")
            assertEquals(2, starts.get())
        }
    }

    @Test fun lastReaderCancelsActiveWorkAndQueuedSearchCanBeDropped() = runBlocking {
        withTimeout(5000) {
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val queries = LocatorQueries { chat, term ->
                if (chat == "a") {
                    started.complete(Unit)
                    try { awaitCancellation() } finally { cancelled.complete(Unit) }
                }
                check(term != "过期")
                indexLocatorRows(listOf(row(1, chat)))
            }
            val current = async(start = CoroutineStart.UNDISPATCHED) { queries.load("a", "") }
            started.await()
            val stale = async(start = CoroutineStart.UNDISPATCHED) { queries.load("b", "过期") }
            val next = async(start = CoroutineStart.UNDISPATCHED) { queries.load("b", "") }
            stale.cancelAndJoin()
            current.cancelAndJoin()
            cancelled.await()
            assertEquals("b", next.await().single().previewContent)
        }
    }

    @Test fun failedRequestPropagatesAndReleasesSlot() = runBlocking {
        val calls = AtomicInteger()
        val queries = LocatorQueries { _, _ ->
            if (calls.incrementAndGet() == 1) error("模拟查询异常")
            emptyList()
        }
        assertTrue(runCatching { queries.load("a", "") }.exceptionOrNull() is IllegalStateException)
        assertTrue(queries.load("a", "").isEmpty())
    }
}
