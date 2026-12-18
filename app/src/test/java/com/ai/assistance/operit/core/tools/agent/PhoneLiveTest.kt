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
        val nodes = PhoneLiveNodes(driver, driver.page, "进入设置的显示") {}
        val turn = PhoneLiveTurn(2)
        turn.collect({ emit ->
            emit("op"); emit("en 1 \"设置\"")
            delay(5); assertTrue(driver.taps.isEmpty())
            emit("\n"); marker.await(); emit("open 1 \"显示\""); ""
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
            try { emit("open 1 \"设置\"\nopen 1 \"显示\"\n"); awaitCancellation() }
            finally { ended = true }
        }, { invalid }) { _, guard -> guard(); attempts++; invalid = true }
        assertTrue(ended); assertEquals(1, attempts); assertNotNull(turn.stopped)
    }

    @Test fun malformedLineAndInterruptedTailNeverDispatch() = runTest {
        for (line in listOf("swipe 0 1 1000 0", "open 1 \"X\"; click", "keys 1 \"12+4=\"")) {
            val turn = PhoneLiveTurn(2)
            turn.collect({ emit -> emit(line); line }, { false }) { _, _ -> fail() }
            assertNotNull(turn.stopped)
        }
        val legacy = PhoneLiveTurn(2)
        legacy.collect({ emit -> emit("<think>\nopen 1 \"设置\"\n</think>"); "old" }, { false }) { _, _ -> fail() }
        assertTrue(legacy.formatError)
    }

    @Test fun keyboardPreflightAndInterruptionPreventBlindPresses() = runTest {
        val keyboard = page(*"0123456789+=".map { it.toString() }.toTypedArray())
        val driver = Driver(keyboard)
        val nodes = PhoneLiveNodes(driver, keyboard, "计算1+2和1×2") {}
        driver.after = { driver.page = page("允许", "1", "+", "2", "=") }
        for (expression in listOf("1×2=", "1+2=")) {
            val turn = PhoneLiveTurn(4)
            turn.collect({ emit -> emit("keys 1 \"$expression\"\n"); "" }, { false }, dispatch = nodes::dispatch)
            assertNotNull(turn.stopped)
        }
        assertEquals(listOf("1"), driver.taps)
    }

    @Test fun refusesAmbiguityPasswordAndUnrequestedOrSensitivePaths() = runTest {
        for ((current, target) in listOf(page("菜单", "菜单") to "菜单", page("其他") to "其他",
            page("删除") to "删除", page("菜单").let { it.copy(nodes = listOf(it.nodes.single().copy(password = true))) } to "菜单")) {
            val driver = Driver(current)
            val nodes = PhoneLiveNodes(driver, current, "菜单 删除") {}
            val turn = PhoneLiveTurn(2)
            turn.collect({ emit -> emit("open 1 \"$target\"\n"); "" }, { false }, dispatch = nodes::dispatch)
            assertNotNull(turn.stopped); assertTrue(driver.taps.isEmpty())
        }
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

    @Test fun scrollUsesOnlyTheShownListAndMovesInsideItsVisibleBounds() = runTest {
        val rect = PhoneBounds(20, 40, 220, 440)
        val list = PhoneUiNode("app", scrollable = true, bounds = rect)
        val screen = PhoneUiSnapshot(7, "app", listOf(list))
        val sent = org.json.JSONObject(screen.summary().payload).getJSONArray("nodes").getJSONObject(0)
        assertTrue(sent.getBoolean("scrollable"))
        assertEquals(1, sent.getInt("ref"))
        val gestures = mutableListOf<PhoneListGesture>()
        val driver = Driver(screen)
        val nodes = PhoneLiveNodes(driver, screen, "滚动列表", scroll = { bounds, down, guard ->
            guard()
            gestures += bounds.listGesture(down)
            driver.page = page("下一项")
            true
        }) {}
        for (direction in listOf("down", "up")) {
            driver.page = screen
            val turn = PhoneLiveTurn(1)
            turn.collect({ emit -> emit("scroll 7 1 $direction\n"); "" }, { false }, dispatch = nodes::dispatch)
            assertNull(turn.stopped)
        }
        assertEquals(listOf(PhoneListGesture(120, 340, 140), PhoneListGesture(120, 140, 340)), gestures)
    }

    @Test fun refusesStaleSmallOverlappingOrChangedLists() = runTest {
        val list = PhoneUiNode("app", scrollable = true, bounds = PhoneBounds(0, 0, 200, 400))
        val screen = PhoneUiSnapshot(7, "app", listOf(list))
        for ((origin, current) in listOf(
            screen.copy(revision = 8) to screen,
            screen to page("其他窗口"),
            screen.copy(nodes = listOf(list, list.copy(ref = 2))).let { it to it },
            screen.copy(nodes = listOf(list.copy(bounds = PhoneBounds(0, 0, 20, 20)))).let { it to it },
        )) {
            val nodes = PhoneLiveNodes(Driver(current), origin, "列表", scroll = { _, _, _ -> fail(); false }) { fail() }
            val turn = PhoneLiveTurn(1)
            turn.collect({ emit -> emit("scroll 7 1 up\n"); "" }, { false }, dispatch = nodes::dispatch)
            assertNotNull(turn.stopped)
        }
    }

    @Test fun calculatorRequiresAnExplicitExpressionAndConfirmedFinalReadout() = runTest {
        val keys = page(*"0123456789+=".map { it.toString() }.toTypedArray())
        fun keypad(value: String) = keys.copy(nodes = keys.nodes + PhoneUiNode(
            "app", text = value, bounds = PhoneBounds(0, 650, 150, 710),
        ))
        for ((task, update, expected) in listOf(
            Triple("计算11+2", true, ""), Triple("计算1+2", false, "1+2="), Triple("计算1+2", true, "1+2="),
        )) {
            val driver = Driver(keypad("0"))
            if (update) driver.after = { driver.page = keypad(if (driver.taps.size == 4) "3" else driver.taps.joinToString("")) }
            val nodes = PhoneLiveNodes(driver, driver.page, task) {}
            val turn = PhoneLiveTurn(4)
            turn.collect({ emit -> emit("keys 1 \"1+2=\"\n"); "" }, { false }, dispatch = nodes::dispatch)
            assertEquals(expected, driver.taps.joinToString(""))
            assertEquals(!update || expected.isEmpty(), turn.stopped != null)
        }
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
        val nodes = PhoneLiveNodes(driver, origin, "通知") {}
        val turn = PhoneLiveTurn(1)
        turn.collect({ emit -> emit("open 1 \"通知\"\n"); "" }, { false }, dispatch = nodes::dispatch)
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
