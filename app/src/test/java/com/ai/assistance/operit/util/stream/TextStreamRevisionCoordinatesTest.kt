package com.ai.assistance.operit.util.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TextStreamRevisionCoordinatesTest {
    @Test fun overlappingRangesAndFutureChunksKeepOffsetsConsistent() {
        val tracker = TextStreamRevisionTracker()
        tracker.savepoint("a", 2)
        tracker.append("abcdefgh")
        tracker.rollback("a", 2, 3)
        tracker.savepoint("b", 4)
        tracker.rollback("b", 4, 3)
        assertEquals("abh", tracker.currentContent().toString())
        assertEquals(2, tracker.visibleOffsetAt(6))
        tracker.savepoint("future", 8)
        tracker.rollback("future", 8, 3)
        tracker.append("ij")
        tracker.append("klm")
        assertEquals("abhlm", tracker.currentContent().toString())
    }

    @Test fun applyingHistoryReplacesExistingDiscardRanges() {
        val tracker = TextStreamRevisionTracker()
        tracker.append("abcdef")
        tracker.savepoint("old", 1)
        tracker.rollback("old", 1, 3)
        assertEquals("aef", tracker.currentContent().toString())
        val history = listOf(TextStreamEvent(TextStreamEventType.SAVEPOINT, "new", 2),
            TextStreamEvent(TextStreamEventType.ROLLBACK, "new", 2, 2))
        assertEquals("abef", tracker.applyEventHistory(history).toString())
        tracker.append("g")
        assertEquals("abefg", tracker.currentContent().toString())
    }

    @Test fun incrementalProjectionOnlyCopiesClippedChunksAndKeepsProducerLength() {
        val revisions = StreamingTextRevisions()
        revisions.savepoint("retry", 2)
        revisions.rollback("retry", 2, 3)
        assertEquals("abf", revisions.appendDelta("abcdef"))
        val tail = "尾部".repeat(32)
        assertSame(tail, revisions.appendDelta(tail))
        assertEquals(6 + tail.length, revisions.rawContentLength)
        revisions.savepoint("overlap", 4)
        revisions.rollback("overlap", 4, 3)
        assertEquals("ab" + tail.drop(1), revisions.visibleBuffer.toString())
    }
}
