package com.ai.assistance.operit.core.chat

import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AIMessageManagerSummaryThresholdTest {
    private var previousSystemLogEnabled = true
    private var previousFileLogEnabled = true

    @Before
    fun disableAndroidLogging() {
        previousSystemLogEnabled = AppLogger.enableSystemLog
        previousFileLogEnabled = AppLogger.enableFileLogging
        AppLogger.enableSystemLog = false
        AppLogger.enableFileLogging = false
    }

    @After
    fun restoreAndroidLogging() {
        AppLogger.enableSystemLog = previousSystemLogEnabled
        AppLogger.enableFileLogging = previousFileLogEnabled
    }

    @Test
    fun summaryDisabledSkipsCountEvenWhenTokenThresholdIsMet() = runBlocking {
        assertFalse(shouldSummarize(tokens = 800, enabled = false) { error("不应读取消息计数") })
    }

    @Test
    fun tokenThresholdAndDisabledCountRuleSkipDatabaseRead() = runBlocking {
        assertTrue(shouldSummarize(tokens = 800) { error("不应读取消息计数") })
        assertFalse(shouldSummarize(tokens = 799, countEnabled = false) { error("不应读取消息计数") })
    }

    @Test
    fun messageThresholdReadsCountOncePerDecision() = runBlocking {
        var reads = 0
        assertFalse(shouldSummarize(tokens = 799) { reads++; 2 })
        assertTrue(shouldSummarize(tokens = 799) { reads++; 3 })
        assertEquals(2, reads)
    }

    @Test
    fun cancellationInterruptsPendingCount() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var completed = false
        val decision = launch {
            shouldSummarize(tokens = 799) {
                started.complete(Unit)
                awaitCancellation()
            }
            completed = true
        }
        started.await()
        decision.cancelAndJoin()
        assertTrue(decision.isCancelled)
        assertFalse(completed)
    }

    private suspend fun shouldSummarize(
        tokens: Long,
        enabled: Boolean = true,
        countEnabled: Boolean = true,
        count: suspend () -> Int,
    ): Boolean = AIMessageManager.shouldGenerateSummary(
        currentTokens = tokens,
        maxTokens = 1_000,
        tokenUsageThreshold = 0.8,
        enableSummary = enabled,
        enableSummaryByMessageCount = countEnabled,
        summaryMessageCountThreshold = 3,
        countUserMessagesSinceLatestSummary = count,
    )
}
