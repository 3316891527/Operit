package com.ai.assistance.operit.ui.common.a2ui

import com.ai.assistance.operit.core.chat.a2ui.runtime.CardDelivery
import com.ai.assistance.operit.core.chat.a2ui.runtime.expandCardReferences

import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.core.chat.runtime.ConversationRoundManager
import com.ai.assistance.operit.util.assertPropagatedException
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.stream.MutableSharedStream
import com.ai.assistance.operit.util.stream.TextStreamEvent
import com.ai.assistance.operit.util.stream.TextStreamEventCarrier
import com.ai.assistance.operit.util.stream.TextStreamEventType.ROLLBACK
import com.ai.assistance.operit.util.stream.TextStreamEventType.SAVEPOINT
import com.ai.assistance.operit.util.stream.applyRevisionEvents
import com.ai.assistance.operit.util.stream.collectRevisionAppliedText
import com.ai.assistance.operit.util.stream.collectWithRevisionRelay
import com.ai.assistance.operit.util.stream.stream
import com.ai.assistance.operit.util.stream.withEventChannel
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CardReferenceStreamTest {
    private var previousLogEnabled = true

    @Before fun disableAndroidLog() {
        previousLogEnabled = AppLogger.enableSystemLog
        AppLogger.enableSystemLog = false
    }

    @After fun restoreAndroidLog() {
        AppLogger.enableSystemLog = previousLogEnabled
    }

    @Test fun rollbackUsesExpandedCoordinatesAndPreservesEarlierText() = runTest {
        val events = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        val reference = "```a2ui-ref\ncard-1\n```\n"
        val source = stream {
            emit("kept\n")
            events.emit(TextStreamEvent(SAVEPOINT, "attempt", 5))
            emit(reference.take(12))
            emit(reference.drop(12))
            events.emit(TextStreamEvent(ROLLBACK, "attempt", 5, reference.length))
            emit("retry")
        }.withEventChannel(events)

        val expanded = source.expandCardReferences { "expanded-card-".repeat(40) }
        assertEquals("kept\nretry", expanded.collectRevisionAppliedText())
        assertEquals(0, events.subscriptionCount)
    }

    @Test fun rollbackCanArriveBeforeTheDiscardedTextChunks() = runTest {
        val events = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        val reference = "```a2ui-ref\ncard-1\n```\n"
        val source = stream {
            events.emit(TextStreamEvent(SAVEPOINT, "attempt", 0))
            events.emit(TextStreamEvent(ROLLBACK, "attempt", 0, reference.length))
            emit(reference)
            emit("correct")
        }.withEventChannel(events)

        assertEquals("correct", source.expandCardReferences { "obsolete" }.collectRevisionAppliedText())
    }

    @Test fun queuedFinalRollbackDoesNotNeedAnotherTextChunk() = runTest {
        val events = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        val source = stream {
            emit("kept")
            events.emit(TextStreamEvent(SAVEPOINT, "attempt", 4))
            emit("discarded")
            events.emit(TextStreamEvent(ROLLBACK, "attempt", 4, 9))
        }.withEventChannel(events)

        assertEquals("kept", source.expandCardReferences { null }.collectRevisionAppliedText())
    }

    @Test fun failureFinalizerStillPublishesItsLastRevision() = runTest {
        val events = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        val failure = IOException("request failed")
        val source = stream {
            emit("kept")
            events.emit(TextStreamEvent(SAVEPOINT, "attempt", 4))
            try {
                emit("discarded")
                throw failure
            } finally {
                events.emit(TextStreamEvent(ROLLBACK, "attempt", 4, 9))
            }
        }.withEventChannel(events).expandCardReferences { null }
        val raw = StringBuilder()
        try {
            source.collect { raw.append(it) }
            throw AssertionError("请求异常应继续传播")
        } catch (error: IOException) {
            // 协程堆栈恢复可能复制异常，按类型、消息和原始因果链核对传播。
            assertPropagatedException(failure, error)
        }
        val history = (source as TextStreamEventCarrier).eventChannel.replayCache
        assertEquals("kept", applyRevisionEvents(raw.toString(), history))
        assertEquals(0, events.subscriptionCount)
    }

    @Test fun successiveRetriesKeepRawOffsetsAfterEarlierDiscards() = runTest {
        val events = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        val source = stream {
            emit("keep:")
            events.emit(TextStreamEvent(SAVEPOINT, "first", 5))
            emit("bad")
            events.emit(TextStreamEvent(ROLLBACK, "first", 5, 3))
            events.emit(TextStreamEvent(SAVEPOINT, "second", 8))
            emit("wrong")
            events.emit(TextStreamEvent(ROLLBACK, "second", 8, 5))
            emit("good")
        }.withEventChannel(events)
        assertEquals("keep:good", source.expandCardReferences { null }.collectRevisionAppliedText())
    }

    @Test fun emptyRunKeepsOriginalStreamUntilAToolRegistersItsFirstCard() = runTest {
        val run = UUID.randomUUID().toString()
        val reference = "```a2ui-ref\ncard-1\n```"
        CardDelivery.begin(run)
        try {
            val events = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
            val initial = stream { emit(reference) }.withEventChannel(events)
            assertSame(initial, initial.expandCardReferences(run))
            assertEquals(reference, initial.collectRevisionAppliedText())
            assertEquals("", CardDelivery.unplaced(run, reference))
            val plain = stream { emit("普通续答") }
            assertSame(plain, plain.expandCardReferences(run))

            CardDelivery.register(run, "document")
            val reply = stream {
                emit(reference.take(8))
                emit(reference.drop(8))
            }.expandCardReferences(run)
            val displayed = reply.collectRevisionAppliedText()
            assertEquals("```a2ui\ndocument\n```", displayed)
            assertEquals("", CardDelivery.unplaced(run, displayed))
        } finally {
            CardDelivery.end(run)
        }
        val next = stream { emit(reference) }
        assertSame(next, next.expandCardReferences(run))
    }

    @Test fun protocolChunksAreForwardedByIdentityAndStillReplayable() = runTest {
        val payload = "YWJj".repeat(65_536)
        val reasoning = ChatMarkupRegex.openAiResponsesReasoningMetaTag(payload)
        val outputItem = ChatMarkupRegex.openAiResponsesOutputItemMetaTag("aXRlbQ==")
        val signature = ChatMarkupRegex.geminiThoughtSignatureMetaTag("c2ln")
        val chunks = listOf("普通文本💎".repeat(1_024), "\n", reasoning, "\n", outputItem, "\n", signature, "\n")
        val events = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        val round = ConversationRoundManager().apply { startNewRound() }
        var index = 0
        stream { chunks.forEach { emit(it) } }.withEventChannel(events)
            .expandCardReferences { error("协议数据不能触发引用解析") }
            .collectWithRevisionRelay(
                eventChannel = MutableSharedStream(replay = Int.MAX_VALUE),
                roundStartLength = 0,
                roundContent = round.currentRoundBuffer(),
            ) { assertSame(chunks[index++], it) }
        assertEquals(chunks.size, index)
        val content = round.getCurrentRoundContent()
        assertEquals(chunks.joinToString(""), content)
        assertEquals(listOf(payload), ChatMarkupRegex.extractOpenAiResponsesReasoningPayloads(content))
        assertEquals(listOf("aXRlbQ=="), ChatMarkupRegex.extractOpenAiResponsesOutputItemPayloads(content))
        assertEquals("c2ln", ChatMarkupRegex.extractGeminiThoughtSignature(content))
    }

    @Test fun retriesAfterToolOutputUseExpandedLengthsAcrossRounds() = runTest {
        val reference = "~~~a2ui-ref\ncard-1\n~~~\n"
        val document = "卡片".repeat(256)
        val prefix = ChatMarkupRegex.openAiResponsesReasoningMetaTag("YWJj") + "\n"
        val round = ConversationRoundManager().apply { startNewRound() }
        val raw = StringBuilder()
        val relayed = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        val first = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        stream {
            first.emit(TextStreamEvent(SAVEPOINT, "early", 2))
            first.emit(TextStreamEvent(ROLLBACK, "early", 2, 3))
            yield()
            emit("开场bad正文")
        }.withEventChannel(first).collectWithRevisionRelay(relayed, 0, roundContent = round.currentRoundBuffer()) {
            raw.append(it)
        }
        assertEquals("开场正文", round.getCurrentRoundContent())
        round.appendChunk("工具结果")
        raw.append("工具结果").append(round.startNewRound())
        val second = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        stream {
            emit(prefix)
            second.emit(TextStreamEvent(SAVEPOINT, "one", prefix.length))
            emit(reference)
            second.emit(TextStreamEvent(ROLLBACK, "one", prefix.length, reference.length))
            val offset = prefix.length + reference.length
            second.emit(TextStreamEvent(SAVEPOINT, "two", offset))
            emit("wrong")
            second.emit(TextStreamEvent(ROLLBACK, "two", offset, 5))
            emit(reference.take(10))
            emit(reference.drop(10))
            second.emit(TextStreamEvent(SAVEPOINT, "last", offset + 5 + reference.length))
            emit("尾部")
            second.emit(TextStreamEvent(ROLLBACK, "last", offset + 5 + reference.length, 2))
        }.withEventChannel(second).expandCardReferences { document }
            .collectWithRevisionRelay(relayed, raw.length, roundContent = round.currentRoundBuffer()) {
                raw.append(it)
            }
        val expected = "开场正文工具结果\n$prefix```a2ui\n$document\n```\n"
        assertEquals(expected, round.getDisplayContent())
        assertEquals(expected, applyRevisionEvents(raw.toString(), relayed.replayCache))
        assertEquals(0, second.subscriptionCount)
    }

    @Test fun cancellationDrainsCardRollbackIntoTheSharedRound() = runTest {
        val events = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        val relayed = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        val raw = StringBuilder()
        val round = ConversationRoundManager().apply { startNewRound() }
        val ready = CompletableDeferred<Unit>()
        val reference = "```a2ui-ref\ncard-1\n```\n"
        val source = stream {
            emit("keep\n")
            events.emit(TextStreamEvent(SAVEPOINT, "attempt", 5))
            try {
                emit(reference)
                ready.complete(Unit)
                awaitCancellation()
            } finally {
                check(events.tryEmit(TextStreamEvent(ROLLBACK, "attempt", 5, reference.length)))
            }
        }.withEventChannel(events).expandCardReferences { "document" }
        val job = launch {
            source.collectWithRevisionRelay(relayed, 0, roundContent = round.currentRoundBuffer()) {
                raw.append(it)
            }
        }
        ready.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals("keep\n", round.getCurrentRoundContent())
        assertEquals("keep\n", applyRevisionEvents(raw.toString(), relayed.replayCache))
        assertEquals(0, events.subscriptionCount)
        assertEquals(0, (source as TextStreamEventCarrier).eventChannel.subscriptionCount)
    }
}
