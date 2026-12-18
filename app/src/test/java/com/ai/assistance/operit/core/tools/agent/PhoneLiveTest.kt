package com.ai.assistance.operit.core.tools.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PhoneLiveTest {
    private fun page(vararg labels: String) = PhoneUiSnapshot(1, "app", labels.mapIndexed { i, text ->
        PhoneUiNode("app", text = text, clickable = true, bounds = PhoneBounds(0, i * 50, 50, i * 50 + 50))
    })
    private class Driver(var page: PhoneUiSnapshot) : PhoneUiDriver {
        val taps = mutableListOf<String>()
        var after: () -> Unit = {}
        override suspend fun read() = page
        override suspend fun tap(node: PhoneUiNode): Boolean { taps += node.text; after(); return true }
        override suspend fun type(node: PhoneUiNode, text: String): Boolean = error("不应输入")
    }

    @Test fun executesBeforeStreamEndsAndWaitsForTheNextMenu() = runTest {
        val driver = Driver(page("设置"))
        val marker = CompletableDeferred<Unit>()
        driver.after = { marker.complete(Unit); driver.page = if (driver.taps.size == 1) page("显示") else page("亮度") }
        val nodes = testNodes(driver, driver.page, "进入设置的显示")
        val turn = PhoneLiveTurn(2)
        turn.collect({ emit ->
            emit("op"); emit("en \"设置\"")
            delay(5); assertTrue(driver.taps.isEmpty())
            emit("\n"); marker.await(); emit("open \"显示\""); ""
        }, { false }, dispatch = nodes::dispatch)
        assertNull(turn.stopped)
        assertEquals(listOf("设置", "显示"), driver.taps)
    }

    @Test fun rollbackRevokesQueueAndCancelsProducer() = runTest {
        val turn = PhoneLiveTurn(4)
        var invalid = false
        var attempts = 0
        var ended = false
        turn.collect({ emit ->
            try { emit("open \"设置\"\nopen \"显示\"\n"); awaitCancellation() }
            finally { ended = true }
        }, { invalid }) { _, guard -> guard(); attempts++; invalid = true }
        assertTrue(ended); assertEquals(1, attempts); assertNotNull(turn.stopped)
    }

    @Test fun malformedLineAndInterruptedTailNeverDispatch() = runTest {
        for (line in listOf("swipe 0 1 1000 0", "open \"X\"; click", "keys 1 \"12+4=\"")) {
            val turn = PhoneLiveTurn(2)
            turn.collect({ emit -> emit(line); line }, { false }) { _, _ -> fail() }
            assertNotNull(turn.stopped)
        }
        val legacy = PhoneLiveTurn(2)
        legacy.collect({ emit -> emit("<think>\nopen \"设置\"\n</think>"); "old" }, { false }) { _, _ -> fail() }
        assertTrue(legacy.formatError)
    }

    @Test fun stableAdvertisementDoesNotMeanReady() = runTest {
        val now = { testScheduler.currentTime }
        val gate = PhoneStartupGate()
        val launch = PhoneAppLaunchState(now).apply { accepted("app") }
        val ready = page("搜索")
        assertEquals(ready, gate.read("app", launch.deadlineMs!!, {}, now) {
            when {
                now() < 1200L -> page("加载中")
                now() < 4100L -> page("跳过广告", "立即下载")
                else -> ready
            }
        })
        assertTrue(now() in 4100L..6000L); assertTrue(launch.suppressesLaunch("app"))
        val start = now()
        gate.read("app", now() + 15_000, {}, now) { ready }
        assertTrue(now() - start < 500L)
    }

    @Test fun visualSamplingIgnoresNoiseAndPreservesStartupGrace() = runTest {
        val base = PhoneFrame(800, 600, IntArray(768))
        assertFalse(base.changed(base.copy(luma = IntArray(768) { if (it < 15) 24 else 23 })))
        val next = base.copy(luma = IntArray(768) { if (it < 16) 24 else 0 })
        assertTrue(base.changed(next))
        val now = { testScheduler.currentTime }
        settlePhoneFrame(base, false, now) { next }
        assertTrue(now() in 150L..400L)
        val start = now()
        settlePhoneFrame(null, true, now) { next }
        assertTrue(now() - start >= 3000)
    }

    @Test fun startupDeadlineDoesNotPermitRelaunchOrTouchTheAd() = runTest {
        val now = { testScheduler.currentTime }
        val launch = PhoneAppLaunchState(now).apply { accepted("app") }
        try {
            PhoneStartupGate().read("app", launch.deadlineMs!!, {}, now) { page("跳过 3 秒", "立即查看") }
            fail("开屏广告不能通过就绪检查")
        } catch (_: PhoneUiUnavailableException) {
            launch.observationUnavailable()
        }
        assertEquals(15_000L, now())
        assertTrue(launch.suppressesLaunch("app"))
    }

    @Test fun permissionSwitchCannotBeToggledAsANavigationTarget() = runTest {
        val origin = page("通知").let { it.copy(nodes = it.nodes.map { node -> node.copy(className = "android.widget.Switch") }) }
        val driver = Driver(origin)
        val nodes = testNodes(driver, origin, "通知")
        val turn = PhoneLiveTurn(1)
        turn.collect({ emit -> emit("open \"通知\"\n"); "" }, { false }, dispatch = nodes::dispatch)
        assertTrue(driver.taps.isEmpty())
    }

    @Test fun imageOnlyLaunchWaitsOnlyTheRemainingGraceOnce() = runTest {
        val now = { testScheduler.currentTime }
        val launch = PhoneAppLaunchState(now)
        launch.reuseForeground("app")
        launch.awaitScreenshotGrace(now)
        assertEquals(0L, now())
        launch.accepted("app")
        delay(900)
        launch.awaitScreenshotGrace(now)
        launch.awaitScreenshotGrace(now)
        assertEquals(3000L, now())
        assertTrue(launch.suppressesLaunch("app"))
    }

    @Test fun missingFramesKeepMinimumGraceAndNoiseAloneDoesNotSettleEarly() = runTest {
        val now = { testScheduler.currentTime }
        val frame = PhoneFrame(200, 100, IntArray(768))
        settlePhoneFrame(frame, false, now) { null }
        assertEquals(500L, now())
        val start = now()
        settlePhoneFrame(frame, false, now) { frame }
        assertTrue(now() - start >= 500L)
    }
}
