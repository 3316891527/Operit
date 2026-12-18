package com.ai.assistance.operit.core.tools.agent

import com.ai.assistance.operit.util.stream.stream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PhoneLiveControlsTest {
    private val task = "在计算器输入 128×36 并按等号"
    private val sequence = "128×36="
    private val keypad = "128×36=0"
    private fun page(value: String = "0", labels: String = keypad) = PhoneUiSnapshot(
        9, "calc", labels.mapIndexed { i, key ->
            PhoneUiNode("calc", resourceId = "k$i", text = key.toString(), clickable = true,
                bounds = PhoneBounds(i * 60, 120, i * 60 + 55, 180))
        } + PhoneUiNode("calc", text = value, bounds = PhoneBounds(0, 0, 520, 80)),
        screenBounds = PhoneBounds(0, 0, 720, 500), activity = "Calc", windowId = "12",
    )

    private class Driver(var current: PhoneUiSnapshot) : PhoneUiDriver {
        var taps = ""
        var reads = 0
        var accept = true
        var onTap: (String) -> Unit = {}
        override suspend fun read(): PhoneUiSnapshot { reads++; return current }
        override suspend fun type(node: PhoneUiNode, text: String) = error("不能输入文本")
        override suspend fun tap(node: PhoneUiNode): Boolean {
            taps += node.text
            onTap(taps)
            return accept
        }
    }

    private suspend fun drive(driver: Driver, raw: String, budget: Int = 16, revoked: () -> Boolean = { false }): PhoneLiveTurn {
        val controls = PhoneControls(driver.current)
        val turn = PhoneLiveTurn(budget, observation = 9, controls = controls)
        val nodes = PhoneLiveNodes(driver, driver.current, task, controls = controls) {}
        turn.collectModel({ stream { emit(raw) } }, revoked, onDrained = nodes::finishTaps, dispatch = nodes::dispatch)
        return turn
    }

    @Test fun sevenOrdinaryTapsStartBeforeStreamEndWithNoSecondRequest() = runTest {
        val driver = Driver(page())
        val first = CompletableDeferred<Unit>()
        val times = mutableListOf<Long>()
        driver.onTap = {
            first.complete(Unit)
            times += testScheduler.currentTime
            driver.current = page(if (it == sequence) "4608" else it)
        }
        var requests = 0
        val nodes = PhoneLiveNodes(driver, driver.current, task) {}
        val turn = PhoneLiveTurn(7)
        turn.collectModel({
            requests++
            stream {
                emit("tap 9 "); emit("1\n")
                first.await()
                emit("tap 9 2\ntap 9 3\ntap 9 4\ntap 9 5\ntap 9 6\ntap 9 7")
            }
        }, { false }, onDrained = nodes::finishTaps, dispatch = nodes::dispatch)
        assertNull(turn.stopped)
        assertEquals(1, requests)
        assertEquals(sequence, driver.taps)
        assertEquals(listOf("4608"), nodes.after?.calculatorReadout())
        assertEquals(8, driver.reads)
        assertTrue(times.zipWithNext().all { (a, b) -> b - a >= 50 })
        assertTrue(times.last() - times.first() < 1000)
    }

    @Test fun keysAndLabelClicksAllowCoalescedReadoutAndCheckTheActualResult() = runTest {
        for (raw in listOf("keys \"128 * 36=\"\nback\n", sequence.map { "click \"$it\"" }.joinToString("\n"))) {
            val driver = Driver(page())
            driver.onTap = { if (it == sequence) driver.current = page("4608") }
            val turn = drive(driver, raw)
            assertNull(turn.stopped)
            assertEquals(sequence, driver.taps)
            assertEquals(8, driver.reads)
        }
    }

    @Test fun visibleKeysAreExactAndTheTaskIsNotEvaluated() {
        val visible = PhoneControls(page()).visibleKeys
        assertEquals(keypad.map { it.toString() }.toSet(), visible)
        assertEquals(sequence, explicitKeyGroup(task, visible, 7, page()))
        assertNull(explicitKeyGroup(task, visible, 6, page()))
        assertNull(explicitKeyGroup("$task 再计算 1+2", visible, 16, page()))
        assertNull(explicitKeyGroup(task, visible - "×", 16, page()))
        assertNull(explicitKeyGroup("打开计算器看结果", visible, 16, page()))
    }

    @Test fun onlyAnExplicitSelfContainedKeypadTaskCanSupplyTheRestOfTheGroup() {
        val initial = page()
        val visible = PhoneControls(initial).visibleKeys
        assertEquals(sequence, explicitKeyGroup(task, visible, 16, initial))
        assertEquals(sequence, explicitKeyGroup("启动计算器，实际输入 128*36 并按等号", visible, 16, initial))
        assertEquals(sequence, explicitKeyGroup("输入128×36=，读取屏幕结果", visible, 16, initial))
        assertNull(explicitKeyGroup("先开启设置，然后输入128×36=", visible, 16, initial))
        assertNull(explicitKeyGroup("别输入128×36=", visible, 16, initial))
        assertNull(explicitKeyGroup("只输入128×36，不按等号", visible, 16, initial))
        assertNull(explicitKeyGroup("输入128×36=", visible, 16, page("12")))
        assertNull(explicitKeyGroup("输入128×36=", emptySet(), 16, initial))
    }

    @Test fun anExplicitGroupCanFinishAfterOneCorrectTapButNeverDuplicatesAStream() = runTest {
        for (count in listOf(1, 2, 7)) {
            val driver = Driver(page())
            driver.onTap = { driver.current = page(if (it == sequence) "4608" else it) }
            val nodes = PhoneLiveNodes(driver, driver.current, task, explicitGroup = sequence) {}
            val turn = PhoneLiveTurn(7)
            turn.collectModel({ stream { repeat(count) { emit("tap 9 ${it + 1}\n") } } }, { false },
                onDrained = nodes::finishTaps, dispatch = nodes::dispatch)
            assertNull(turn.stopped)
            assertEquals(if (count == 2) "12" else sequence, driver.taps)
            assertEquals(count == 1, nodes.completedExplicitGroup)
        }
    }

    @Test fun unconfirmedFirstDigitAbnormalStreamOrDifferentFirstKeyNeverExtend() = runTest {
        for (case in listOf("stale", "wrong", "failed", "takeover")) {
            val driver = Driver(page())
            driver.onTap = { if (case != "stale") driver.current = page(it) }
            val nodes = PhoneLiveNodes(driver, driver.current, task, explicitGroup = sequence) {}
            val first = CompletableDeferred<Unit>()
            val turn = PhoneLiveTurn(7)
            turn.collectModel({ stream {
                emit(if (case == "wrong") "tap 9 2\n" else "tap 9 1\n")
                if (case == "failed") { first.await(); throw java.io.IOException() }
            } }, { case == "takeover" && driver.taps.isNotEmpty() }, onDrained = nodes::finishTaps) { cmd, guard ->
                nodes.dispatch(cmd, guard)
                first.complete(Unit)
            }
            assertEquals(if (case == "wrong") "" else "1", driver.taps)
            assertNotNull(turn.stopped)
        }
    }

    @Test fun repeatedKeyRemainsUniqueWhenTheReadoutShowsTheSameDigit() = runTest {
        val driver = Driver(page())
        driver.onTap = { driver.current = page(it) }
        val turn = drive(driver, "click \"1\"\nclick \"1\"\nclick id \"k0\"")
        assertNull(turn.stopped)
        assertEquals("111", driver.taps)
    }

    @Test fun singleTapNeverAuthorizesInventedRemainingSteps() = runTest {
        val driver = Driver(page())
        val turn = drive(driver, "tap 9 1")
        assertNull(turn.stopped)
        assertEquals("1", driver.taps)
    }

    @Test fun stableNonKeypadControlsCanAlsoStream() = runTest {
        val driver = Driver(page("", "甲乙"))
        driver.onTap = { driver.current = page(it.length.toString(), "甲乙") }
        val turn = drive(driver, "tap 9 1\nclick \"乙\"\ntap 9 1")
        assertNull(turn.stopped)
        assertEquals("甲乙甲", driver.taps)
    }

    @Test fun rejectsMissingLastKeyHiddenDuplicateClippingAndBudgetBeforeFirstInput() = runTest {
        val original = page()
        for ((initial, limit) in listOf(
            page(labels = keypad.replace("6", "")) to 16,
            original.copy(nodes = original.nodes + original.nodes[5].copy(visibleToUser = false)) to 16,
            original.copy(screenBounds = PhoneBounds(0, 0, 335, 200)) to 16,
            original to 6,
        )) {
            val driver = Driver(initial)
            assertNotNull(drive(driver, "keys \"128×36=\"", limit).stopped)
            assertEquals("", driver.taps)
        }
    }

    @Test fun stopsBeforeSecondTapOnAnyControlWindowOrOverlayChange() = runTest {
        val p = page("1")
        for (stale in listOf(
            p.copy(nodes = p.nodes + PhoneUiNode("calc", text = "危险提示", bounds = PhoneBounds(0, 400, 110, 475))),
            p.copy(activity = "Settings"), p.copy(windowId = "13"), p.copy(packageName = "other"),
            p.copy(nodes = p.nodes.map { if (it.text == "8") it.copy(enabled = false) else it }),
            p.copy(nodes = p.nodes.map { if (it.text == "3") it.copy(text = "付款") else it }),
            p.copy(nodes = p.nodes.map { if (it.text == "2") it.copy(bounds = PhoneBounds(64, 120, 115, 180)) else it }),
            p.copy(nodes = p.nodes.dropLast(1) + p.nodes.last().copy(bounds = PhoneBounds(0, 0, 140, 139))),
            p.copy(nodes = p.nodes + p.nodes[1].copy(visibleToUser = false)),
        )) {
            for (raw in listOf("tap 9 1\ntap 9 2", "keys \"128×36=\"")) {
                val driver = Driver(page())
                driver.onTap = { driver.current = stale }
                assertNotNull(drive(driver, raw).stopped)
                assertEquals("1", driver.taps)
            }
        }
    }

    @Test fun onlyConfirmedInAppNavigationCanResumeWithANewObservation() = runTest {
        for (mode in listOf("navigation", "key", "external", "dialog")) {
            val initial = if (mode == "key") page() else page("", "甲乙")
            val driver = Driver(initial)
            driver.onTap = {
                val next = page("", "丙丁")
                driver.current = when (mode) {
                    "external" -> next.copy(packageName = "another")
                    "dialog" -> next.copy(nodes = next.nodes.map { it.copy(className = "Dialog") })
                    else -> next
                }
            }
            val nodes = PhoneLiveNodes(driver, initial, task) {}
            val turn = PhoneLiveTurn(3)
            turn.collect({ emit -> emit("tap 9 1\ntap 9 2\ntap 9 1\n"); "" }, { false }, dispatch = nodes::dispatch)
            assertNotNull(turn.stopped)
            assertEquals(1, driver.taps.length)
            assertEquals(mode == "navigation", nodes.navigationChanged)
        }
    }

    @Test fun noOldQueueAfterTakeoverOrUnconfirmedTap() = runTest {
        for (accept in listOf(true, false)) {
            val driver = Driver(page())
            driver.accept = accept
            val turn = drive(driver, "tap 9 1\ntap 9 2\ntap 9 3") { accept && driver.taps.isNotEmpty() }
            assertNotNull(turn.stopped)
            assertEquals("1", driver.taps)
        }
    }

    @Test fun unchangedFinalOperandIsNotANewResult() = runTest {
        val driver = Driver(page())
        driver.onTap = { driver.current = page(if (it.length >= 6) "36" else it) }
        assertNotNull(drive(driver, "keys \"128×36=\"").stopped)
        assertEquals(sequence, driver.taps)
    }

    @Test fun rollbackAfterTheFirstTapCancelsTheRestOfTheExplicitTask() = runTest {
        val driver = Driver(page())
        var rolledBack = false
        driver.onTap = { driver.current = page(it); if (it.length == 2) rolledBack = true }
        val nodes = PhoneLiveNodes(driver, driver.current, task, explicitGroup = sequence) {}
        val turn = PhoneLiveTurn(7)
        turn.collect({ emit -> emit("tap 9 1\n"); "" }, { rolledBack }, onDrained = nodes::finishTaps, dispatch = nodes::dispatch)
        assertNotNull(turn.stopped)
        assertEquals("12", driver.taps)
    }

    @Test fun backSealsSameChunkAndReleasesProducer() = runTest {
        var closed = false
        val actions = mutableListOf<PhoneLiveCommand>()
        val turn = PhoneLiveTurn(3)
        turn.collectModel({ stream {
            try { emit("press BACK\ntap 9 2\n"); awaitCancellation() }
            finally { closed = true }
        } }, { false }) { command, _ -> actions += command }
        assertTrue(closed)
        assertNull(turn.stopped)
        assertEquals(listOf(PhoneLiveCommand.Control("back")), actions)
    }

    private fun symbolic(value: String, shifted: Boolean): PhoneUiSnapshot {
        val p = page(value)
        val keys = p.nodes.dropLast(1).map { it.copy(className = "android.widget.Button", resourceId = "calc:id/digit${it.text}") }
        val display = p.nodes.last().copy(resourceId = "calc:id/result", className = "android.widget.TextView", clickable = true)
        val mode = PhoneUiNode("calc", text = "SYMBOLIC", bounds = PhoneBounds(0, 220, 200, 280))
        // 显示结果时插入五个节点、移动所有引用，并让公式框与数字键同名。
        val extra = if (shifted) List(4) { PhoneUiNode("calc") } + PhoneUiNode("calc", resourceId = "calc:id/preview",
            text = "1", clickable = true, bounds = PhoneBounds(540, 0, 680, 100)) else emptyList()
        return p.copy(nodes = listOf(mode, display) + extra + if (shifted) keys.reversed() else keys)
    }

    @Test fun symbolicReadoutInsertionAndRenumberingDoNotChangeTheKeypad() = runTest {
        for (raw in listOf("keys \"128×36=\"", sequence.map { "click \"$it\"" }.joinToString("\n"))) {
            val driver = Driver(symbolic("0", false))
            driver.onTap = { driver.current = symbolic(if (it == sequence) "4608" else it, true) }
            val turn = drive(driver, raw)
            assertNull(turn.stopped)
            assertEquals(sequence, driver.taps)
            assertTrue("4608" in driver.current.calculatorReadout())
            assertEquals(8, driver.reads)
        }
    }

    @Test fun keyLabelsAreExactAndNeverDerivedFromReadoutOrArbitrarySuffix() {
        fun key(label: String, id: String = "", desc: String = "") = PhoneUiNode("calc", text = label,
            resourceId = "calc:id/$id", description = desc, clickable = true).keySymbol()
        assertEquals("×", key("乘以按钮"))
        assertEquals("1", key("数字１键"))
        assertEquals("1", key("", "digit1"))
        assertEquals("=", key("", "btn_equals"))
        assertEquals("÷", key("", desc = "除以"))
        assertNull(key("", "ad_1"))
        assertNull(key("1", "result"))
        assertNull(key("1", desc = "2"))
        assertNull(key("读取第1个", "digit1"))
        assertNull(key("128×36="))
    }

    @Test fun realKeyAndWindowChangesStillStopWhenReadoutMoves() = runTest {
        val p = symbolic("1", true)
        val two = p.nodes.single { it.text == "2" }
        for (next in listOf(
            p.copy(nodes = p.nodes - two), p.copy(nodes = p.nodes + two),
            p.copy(nodes = p.nodes + two.copy(visibleToUser = false)),
            p.copy(nodes = p.nodes + two.copy(text = "警告", resourceId = "modal", className = "android.app.Dialog")),
            p.copy(nodes = p.nodes + two.copy(text = "危险提示", bounds = PhoneBounds(300, 350, 420, 490))),
            p.copy(nodes = p.nodes + two.copy(text = "覆盖", resourceId = "popup")),
            p.copy(nodes = p.nodes + two.copy(text = "权限警告", resourceId = "calc:id/result", className = "TextView",
                bounds = PhoneBounds(0, 350, 140, 430))),
            p.copy(nodes = p.nodes.map { if (it == two) it.copy(resourceId = "calc:id/other") else it }),
            p.copy(nodes = p.nodes.map { if (it == two) it.copy(bounds = PhoneBounds(62, 120, 115, 180)) else it }),
            p.copy(windowId = "new"), p.copy(activity = "other"), p.copy(packageName = "another"),
        )) {
            val driver = Driver(symbolic("0", false))
            driver.onTap = { driver.current = next }
            assertNotNull(drive(driver, "keys \"128×36=\"").stopped)
            assertEquals("1", driver.taps)
        }
    }

    @Test fun waitAfterTapClosesTheQueueWithoutExtendingAnExplicitFirstKey() = runTest {
        for (raw in listOf("tap 9 1\nwait\ntap 9 2\n", "click \"1\"\nwait")) {
            val driver = Driver(page())
            driver.onTap = { driver.current = page(it) }
            val nodes = PhoneLiveNodes(driver, driver.current, task, explicitGroup = sequence) {}
            val turn = PhoneLiveTurn(1, observation = 9, controls = PhoneControls(driver.current))
            turn.collectModel({ stream { emit(raw) } }, { false }, onDrained = { guard ->
                assertTrue(turn.waitAfterTap)
                nodes.stopAtWait()
                nodes.finishTaps(guard)
            }, dispatch = nodes::dispatch)
            assertNull(turn.stopped)
            assertFalse(turn.formatError)
            assertEquals("1", driver.taps)
            assertFalse(nodes.completedExplicitGroup)
            assertEquals(listOf("1"), nodes.after?.calculatorReadout())
        }
    }

    @Test fun waitDoesNotEnableOtherMixedCommands() = runTest {
        for (raw in listOf("tap 9 1\nhome", "tap 9 1\ndone \"完成\"", "tap 9 1\ntype 9 2 \"a\"",
            "wait\ntap 9 2", "open 9 \"菜单\"\nwait", "type 9 1 \"x\"\nwait")) {
            val turn = PhoneLiveTurn(3)
            val sent = mutableListOf<PhoneLiveCommand>()
            turn.collectModel({ stream { emit(raw) } }, { false }) { cmd, _ -> sent += cmd }
            assertTrue(raw, turn.formatError)
            assertFalse(turn.waitAfterTap)
            assertTrue(sent.size <= 1)
        }
    }

    @Test fun copyableReadoutChildrenAreNotLostOrConfusedWithHistoryOrKeys() {
        val box = PhoneBounds(0, 0, 300, 90)
        val owner = PhoneUiNode("calc", resourceId = "calc:id/txtResult", clickable = true, bounds = box)
        val value = PhoneUiNode("calc", text = "4608", parentRef = 1, bounds = box)
        val history = owner.copy(resourceId = "calc:id/history_list", clickable = false, scrollable = true)
        val button = owner.copy(resourceId = "calc:id/btn_one", className = "Button")
        val snapshot = page().copy(nodes = listOf(owner, value, history, value.copy(text = "999", parentRef = 3),
            button, value.copy(text = "1", parentRef = 5)))
        assertEquals(listOf("4608"), snapshot.calculatorReadout())
        assertFalse(confirmsReadout(snapshot.calculatorReadout(), snapshot.calculatorReadout(), "999"))
    }

    @Test fun resultAndKeysRemainInTheLimitedScientificPanelSummary() {
        val base = symbolic("4608", false)
        val extra = List(120) { index -> PhoneUiNode("calc", text = "科学函数 $index", clickable = true,
            bounds = PhoneBounds(480, 110 + index, 580, 120 + index)) }
        val state = base.copy(nodes = extra + base.nodes)
        val summary = state.summary(task)
        assertTrue(summary.payload.length <= 3000)
        assertTrue(summary.shown.size < summary.candidates.size)
        assertTrue(summary.shown.any { it.modelLabel == "4608" })
        val controls = PhoneControls(state, summary.candidates, summary.shown)
        assertTrue(sequence.all { it.toString() in controls.visibleKeys })
    }
}
