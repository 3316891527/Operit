package com.ai.assistance.operit.core.chat.runtime

import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationRoundManagerTest {
    private val previousLogging = AppLogger.enableSystemLog

    @After fun restoreLogging() {
        AppLogger.enableSystemLog = previousLogging
    }

    private fun rounds() = ConversationRoundManager().also { AppLogger.enableSystemLog = false }

    @Test fun currentBufferIsSharedOnlyUntilTheRoundIsSealed() {
        val rounds = rounds()
        assertEquals("", rounds.getDisplayContent())
        assertEquals("", rounds.startNewRound())
        val first = rounds.appendChunk("文本")
        assertSame(first.toString(), rounds.getDisplayContent())
        rounds.updateContent("更正")
        assertSame(first, rounds.currentRoundBuffer())
        assertEquals("\n", rounds.startNewRound())
        first.append("过期写入")
        assertEquals("\n", rounds.startNewRound())
        rounds.appendChunk("🔧")
        val snapshot = rounds.getDisplayContent()
        rounds.updateContent("完成")
        assertEquals("更正\n\n🔧", snapshot)
        assertEquals("更正\n\n完成", rounds.getDisplayContent())
        assertEquals("--- Round 1 ---\n更正\n--- Round 2 ---\n\n--- Round 3 ---\n完成", rounds.getRawContent())
    }

    @Test fun resetAndClearDoNotLeakPrefixesOrChangeRoundNumbers() {
        val rounds = rounds()
        rounds.appendChunk("零")
        assertEquals("\n", rounds.startNewRound())
        rounds.appendChunk("一")
        assertEquals("零\n一", rounds.getDisplayContent())
        rounds.clearContent()
        assertEquals(1, rounds.getCurrentRound())
        assertEquals("", rounds.startNewRound())
        rounds.updateContent("二")
        assertEquals("--- Round 2 ---\n二", rounds.getRawContent())
        rounds.initializeNewConversation()
        assertEquals(0, rounds.getCurrentRound())
        assertEquals("", rounds.getDisplayContent())
    }

    @Test fun largeToolBoundariesRemainCompleteAcrossReplacements() {
        val rounds = rounds()
        val payload = "返回值🔧".repeat(4096)
        var length = 0
        repeat(144) { i ->
            length += rounds.startNewRound().length
            rounds.appendChunk("待回滚")
            val call = "<tool name=\"demo\">$i</tool>"
            rounds.updateContent(call)
            length += call.length
            val snapshot = rounds.getDisplayContent()
            assertEquals(length, snapshot.length)
            assertTrue(snapshot.endsWith(call))
            val result = "\n<tool_result>$i:$payload</tool_result>"
            rounds.appendChunk(result)
            length += result.length
        }
        val full = rounds.getDisplayContent()
        assertEquals(length, full.length)
        assertTrue(full.startsWith("<tool name=\"demo\">0</tool>"))
        assertTrue(full.endsWith("143:$payload</tool_result>"))
    }

    @Test fun longContinuationStopsAtFirstUnsampledRound() = runBlocking {
        var processed = 0
        runResponseRounds {
            if (++processed % 256 == 0) yield()
            processed < 50_000
        }
        assertEquals(50_000, processed)
    }

    @Test fun cancellationBetweenRoundsAndInsideSamplingPropagates() = runBlocking {
        var count = 0
        val job = launch {
            runResponseRounds {
                count++
                cancel()
                true
            }
        }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(1, count)
        val failure = CancellationException("停止")
        assertSame(failure, runCatching { runResponseRounds { throw failure } }.exceptionOrNull())
    }
}
