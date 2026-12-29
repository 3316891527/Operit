package com.ai.assistance.operit.core.extensions.toolpkg

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class ToolPkgChatHookProtocolTest {
    @Test fun lifecycleRequiresExactlyOneExtensionValue() {
        assertNull(lifecycleExtension("""{"extension":null}""", true))
        assertEquals("x", lifecycleExtension("""{"extension":{"id":"x"}}""", false)?.getString("id"))
        for (bad in listOf("{}", """{"extension":1}""", """{"extension":null,"owner":"other"}""")) {
            assertThrows(IllegalArgumentException::class.java) { lifecycleExtension(bad, false) }
        }
        assertThrows(IllegalArgumentException::class.java) { lifecycleExtension("""{"extension":{}}""", true) }
    }

    @Test fun replacementDoesNotConflateEmptyWithAbsentText() {
        assertNull(transformReplacement(null))
        assertNull(transformReplacement("null"))
        assertEquals("", transformReplacement("\"\""))
        assertEquals(" 汉字🙂\n", transformReplacement("\" 汉字🙂\\n\""))
        assertEquals("123", transformReplacement("\"123\""))
        assertThrows(IllegalArgumentException::class.java) { transformReplacement("123") }
        assertThrows(IllegalArgumentException::class.java) { transformReplacement("{}") }
    }

    @Test fun observerReceivesLatestRevisionAndOneTerminalResult() = runBlocking {
        withTimeout(5000) {
            val box = ResponseMailbox()
            val first = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val revised = CompletableDeferred<Unit>()
            val events = mutableListOf<String>()
            val job = launch {
                box.run { event, text ->
                    events += "$event:$text"
                    if (text == "old") { first.complete(Unit); resume.await() }
                    if (text == "revision") revised.complete(Unit)
                    """{"observe":true}"""
                }
            }
            box.offer("old"); first.await()
            repeat(2000) { box.offer("stale-$it") }
            box.offer("revision"); resume.complete(Unit); revised.await()
            box.end("final"); box.offer("late"); box.end(null); job.join()
            assertEquals(listOf("started:", "snapshot:old", "snapshot:revision", "finished:final", "closed:"), events)
        }
    }

    @Test fun cancellationAndOptOutAreNotCompletions() = runBlocking {
        for (answer in listOf("false", "null", """{"observe":true}""")) {
            val events = mutableListOf<String>()
            val box = ResponseMailbox()
            box.end(null)
            box.run { event, _ -> events += event; answer }
            assertEquals(if (answer.startsWith('{')) listOf("started", "closed") else listOf("started"), events)
        }
        assertThrows(UnsupportedOperationException::class.java) { responseChoice("true") }
        Unit
    }
}
