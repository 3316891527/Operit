package com.ai.assistance.operit.data.model

import com.ai.assistance.operit.core.chat.message.MessageTimestampSequence
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.ai.assistance.operit.core.chat.message.ChatMessageTimestampAllocator

class ChatMessageTimestampAllocatorTest {

    @Test fun `next returns positive timestamp`() {
        val ts = ChatMessageTimestampAllocator.next()
        assertTrue(ts > 0)
    }

    @Test fun `next returns monotonically increasing values`() {
        val t1 = ChatMessageTimestampAllocator.next()
        val t2 = ChatMessageTimestampAllocator.next()
        val t3 = ChatMessageTimestampAllocator.next()
        assertTrue(t2 > t1)
        assertTrue(t3 > t2)
    }

    @Test fun `next with explicit base timestamp`() {
        val base = 1000L
        val ts = ChatMessageTimestampAllocator.next(base)
        assertTrue(ts >= base)
    }

    @Test fun `next respects larger explicit base`() {
        val ts = ChatMessageTimestampAllocator.next(999999999L)
        assertTrue(ts >= 999999999L)
    }

    @Test fun `observed past identifiers remain behind local issuance`() {
        val large = 987654321L
        ChatMessageTimestampAllocator.observe(large)
        val next = ChatMessageTimestampAllocator.next()
        assertTrue(next > large)
    }

    @Test fun `observe with smaller value does nothing`() {
        val t1 = ChatMessageTimestampAllocator.next()
        ChatMessageTimestampAllocator.observe(t1 - 1)
        val t2 = ChatMessageTimestampAllocator.next()
        assertTrue(t2 > t1)
    }

    @Test fun `sequential next calls produce unique values`() {
        val timestamps = (1..100).map { ChatMessageTimestampAllocator.next() }
        val unique = timestamps.toSet()
        assertEquals(100, unique.size)
    }

    @Test fun `next handles base timestamp smaller than current`() {
        val t1 = ChatMessageTimestampAllocator.next()
        val t2 = ChatMessageTimestampAllocator.next(t1 - 10)
        assertTrue(t2 > t1)
    }

    @Test fun `next with current time base`() {
        val before = System.currentTimeMillis()
        val ts = ChatMessageTimestampAllocator.next()
        assertTrue(ts >= before)
        assertTrue(ts > 0)
    }

    @Test fun `observe then next is monotonic`() {
        ChatMessageTimestampAllocator.observe(500L)
        val ts = ChatMessageTimestampAllocator.next()
        assertTrue(ts >= 500L)
    }

    @Test fun `repeated observe with increasing values`() {
        ChatMessageTimestampAllocator.observe(100L)
        ChatMessageTimestampAllocator.observe(200L)
        ChatMessageTimestampAllocator.observe(300L)
        val ts = ChatMessageTimestampAllocator.next()
        assertTrue(ts >= 300L)
    }

    @Test fun `next without explicit base is near current time`() {
        val now = System.currentTimeMillis()
        val ts = ChatMessageTimestampAllocator.next()
        val diff = ts - now
        assertTrue(diff >= -1) // timestamp should be >= now (approximately)
    }
    @Test fun `reading distant history does not move the clock`() {
        val now = 1_797_939_810_460L
        val sequence = MessageTimestampSequence(now - 1)
        sequence.observe(56_509_827_478_899L)
        sequence.observe(Long.MAX_VALUE)
        assertEquals(now, sequence.next(now))
        assertEquals(now + 1, sequence.next(now))
    }

    @Test fun `only collisions advance issuance across a contiguous run`() {
        val sequence = MessageTimestampSequence(10)
        listOf(0L, -1L, 5L, 11L, 12L, 12L, 14L, 25L).forEach(sequence::observe)
        assertEquals(13L, sequence.next(11))
        assertEquals(15L, sequence.next(10))
        assertEquals(24L, sequence.next(24))
        assertEquals(26L, sequence.next(25))
    }

    @Test fun `clock rollback cannot reuse issued or observed identifiers`() {
        val sequence = MessageTimestampSequence(1)
        sequence.observe(10)
        assertEquals(20L, sequence.next(20))
        sequence.observe(21)
        assertEquals(22L, sequence.next(1))
    }

    @Test fun `concurrent issue and repeated observation preserve uniqueness`() {
        val sequence = MessageTimestampSequence(100)
        sequence.observe(120)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val work = List(200) { Callable { sequence.observe(120); sequence.next(100) } }
            val issued = pool.invokeAll(work).map { it.get() }.sorted()
            assertEquals((101L..301L).filterNot { it == 120L }, issued)
        } finally {
            pool.shutdownNow()
        }
    }


    @Test fun `failed high base does not release reservations`() {
        val sequence = MessageTimestampSequence(2)
        sequence.observe(3)
        sequence.observe(Long.MAX_VALUE)
        val error = runCatching { sequence.next(Long.MAX_VALUE) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(4L, sequence.next(3))
    }

    @Test(expected = IllegalStateException::class)
    fun `exhausted clock never rolls over`() {
        val sequence = MessageTimestampSequence(Long.MAX_VALUE - 1)
        sequence.observe(Long.MAX_VALUE)
        sequence.next(Long.MAX_VALUE)
    }
}
