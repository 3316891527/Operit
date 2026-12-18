package com.ai.assistance.operit.core.tools.agent

import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.stream.MutableSharedStream
import com.ai.assistance.operit.util.stream.TextStreamEvent
import com.ai.assistance.operit.util.stream.TextStreamEventType
import com.ai.assistance.operit.util.stream.stream
import com.ai.assistance.operit.util.stream.withEventChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class PhoneLiveStreamTest {
    private var logging = false

    @Before fun prepare() {
        logging = AppLogger.enableSystemLog
        AppLogger.enableSystemLog = false
    }

    @After fun restore() { AppLogger.enableSystemLog = logging }

    @Test fun takeoverBeforeTheFirstLineCancelsEvenRequestSetup() = runTest {
        var epoch = 0
        for (beforeStream in listOf(true, false)) {
            val initial = epoch
            var completed = false
            val turn = PhoneLiveTurn(3)
            launch { delay(10); epoch++ }
            turn.collectModel(request = {
                if (beforeStream) awaitCancellation()
                stream { emit("op"); awaitCancellation() }
            }, revoked = { epoch != initial }, onModelEnd = { completed = true }) { _, _ -> fail() }
            assertTrue(completed)
            assertNotNull(turn.stopped)
        }
    }

    @Test fun resumeBetweenCheckpointsDoesNotAuthorizePendingBinderInput() = runTest {
        var epoch = 0
        val turn = PhoneLiveTurn(2)
        val entered = CompletableDeferred<Unit>()
        launch { entered.await(); epoch++ }
        turn.collectModel({ stream { emit("open \"菜单\"\nopen \"显示\"\n") } }, { epoch != 0 }) { _, _ ->
            entered.complete(Unit)
            delay(5)
            checkPhoneInput()
            fail("接管后不能派发旧操作")
        }
        assertNotNull(turn.stopped)
    }

    @Test fun rollbackWithoutANextChunkRevokesAndStopsReading() = runTest {
        val events = MutableSharedStream<TextStreamEvent>(replay = 16)
        val dispatched = CompletableDeferred<Unit>()
        val line = "drag 1 3 4 5\n"
        var released = false
        val source = stream {
            try {
                events.emit(TextStreamEvent(TextStreamEventType.SAVEPOINT, "a", 0))
                emit(line)
                dispatched.await()
                events.emit(TextStreamEvent(TextStreamEventType.ROLLBACK, "a", 0, line.length))
                awaitCancellation()
            } finally { released = true }
        }.withEventChannel(events)
        val turn = PhoneLiveTurn(2)
        turn.collectModel({ source }, { false }) { cmd, _ ->
            assertEquals(PhoneLiveCommand.Drag(PhoneLiveCommand.Point(1, 3), PhoneLiveCommand.Point(4, 5)), cmd)
            dispatched.complete(Unit)
        }
        assertTrue(released)
        assertNotNull(turn.stopped)
    }

    @Test fun rollbackDuringDispatchDoesNotReplayReplacement() = runTest {
        val events = MutableSharedStream<TextStreamEvent>(replay = 16)
        val entered = CompletableDeferred<Unit>()
        val line = "open \"设置\"\n"
        val turn = PhoneLiveTurn(3)
        val source = stream {
            events.emit(TextStreamEvent(TextStreamEventType.SAVEPOINT, "b", 0))
            emit(line)
            entered.await()
            events.emit(TextStreamEvent(TextStreamEventType.ROLLBACK, "b", 0, line.length))
            emit(line)
        }.withEventChannel(events)
        var started = 0
        turn.collectModel({ source }, { false }) { _, _ ->
            started++
            entered.complete(Unit)
            delay(20)
            checkPhoneInput()
            fail("回滚后不能触发输入")
        }
        assertEquals(1, started)
        assertNotNull(turn.stopped)
    }

    @Test fun virtualRevisionKeepsOnlyTheRevisedAnswer() = runTest {
        val events = MutableSharedStream<TextStreamEvent>(replay = 16)
        val turn = PhoneLiveTurn(2, virtual = true)
        val source = stream {
            events.emit(TextStreamEvent(TextStreamEventType.SAVEPOINT, "c", 0))
            emit("old\n")
            events.emit(TextStreamEvent(TextStreamEventType.ROLLBACK, "c", 0, 4))
            emit("{\"action\":\"Observe\"}")
        }.withEventChannel(events)
        assertEquals("{\"action\":\"Observe\"}", turn.collectModel({ source }, { false }) { _, _ -> fail() })
        assertFalse(turn.claimed)
    }

    @Test fun failedStreamNeverFlushesATrailingPartialLine() = runTest {
        val turn = PhoneLiveTurn(2)
        val dispatched = CompletableDeferred<Unit>()
        var count = 0
        turn.collectModel({ stream {
            emit("open \"设置\"\nopen \"显示\"")
            dispatched.await()
            throw java.io.IOException()
        } }, { false }) { _, _ -> count++; dispatched.complete(Unit) }
        assertEquals(1, count)
        assertNotNull(turn.stopped)
    }

    @Test fun virtualDisplayCannotUseMainOrRecreatedScreen() {
        assertTrue(samePhoneVirtualDisplay(4, 4))
        for ((old, current) in listOf(null to null, null to 4, 4 to null, 0 to 0, -1 to -1, 4 to 0, 4 to 5)) {
            assertFalse(samePhoneVirtualDisplay(old, current))
        }
    }
}
