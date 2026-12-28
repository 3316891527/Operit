package com.ai.assistance.operit.core.extensions.toolpkg

import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgEventSpec
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ToolPkgEventClockTest {
    @Test fun registryRefreshPreservesOneShotAndDisableCancelsIntervals() = runTest {
        val clock = ToolPkgEventClock<String>(this) { currentTime }
        val timer = ToolPkgEventSpec("""{"source":"timer","trigger":{"kind":"timer","delayMs":25}}""")
        val interval = ToolPkgEventSpec("""{"source":"interval","trigger":{"kind":"interval","intervalMs":10}}""")
        val disabled = ToolPkgEventSpec("""{"enabled":false,"source":"timer","trigger":{"kind":"timer","delayMs":1}}""")
        val jobs = mapOf("a" to timer, "b" to interval, "c" to disabled)
        val events = mutableListOf<String>()
        fun sync() = clock.sync(jobs) { key, due, actual ->
            assertEquals(due, actual)
            events.add("$key:$actual")
            delay(5)
        }
        sync(); advanceTimeBy(15); sync(); advanceTimeBy(20); sync(); advanceTimeBy(11)
        clock.sync(emptyMap()) { _, _, _ -> fail("unexpected timer") }
        advanceUntilIdle()
        assertEquals(listOf("b:10", "a:25", "b:25", "b:40"), events)
    }

    @Test fun broadcastsRequireBothTopicAndPlatform() {
        fun spec(platform: String) = ToolPkgEventSpec("""{"source":"broadcast","trigger":{"kind":"broadcast",
            "topics":["app.lifecycle.resumed","system.battery.low"],"platforms":["$platform"]}}""")
        assertTrue(spec("android").accepts("app.lifecycle.resumed"))
        assertFalse(spec("linux").accepts("app.lifecycle.resumed"))
        assertFalse(spec("android").accepts("system.battery.okay"))
        assertThrows(IllegalArgumentException::class.java) {
            ToolPkgEventSpec("""{"source":"interval","trigger":{"kind":"interval","intervalMs":0}}""")
        }
    }
}
