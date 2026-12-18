package com.ai.assistance.operit.core.tools.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class PhoneLiveControlsTest {
    @Test fun singleModelClickCanNeverExpandFromTaskText() = runTest {
        for (task in listOf("输入ABC", "计算器输入128×36=", "打开第一个项目并阅读")) {
            val d = RecordingDriver(panel("1", "2", "8", "×", "3", "6", "="))
            assertNull(drive(testNodes(d, d.page, task), "click \"1\""))
            assertEquals(listOf("1"), d.taps)
        }
    }
    @Test fun exactSingleCharactersAreNotLimitedToArithmetic() = runTest {
        val d = RecordingDriver(panel("A", "B", "甲", "−"))
        val nodes = testNodes(d, d.page, "录入序列")
        assertEquals(listOf("A", "B", "甲", "−"), nodes.visibleKeys)
        assertNull(drive(nodes, "keys \"AAB 甲-\""))
        assertEquals(listOf("A", "A", "B", "甲", "−"), d.taps)
    }
    @Test fun aMissingLastTargetRejectsTheWholeGroup() = runTest {
        val d = RecordingDriver(panel("A", "B"))
        assertNotNull(drive(testNodes(d, d.page, "录入"), "keys \"ABZ\""))
        assertTrue(d.taps.isEmpty())
    }
    @Test fun genericLabelsCanStreamBeforeInferenceEnds() = runTest {
        val d = RecordingDriver(panel("前进", "后退"))
        val first = CompletableDeferred<Unit>()
        d.after = { first.complete(Unit) }
        val nodes = testNodes(d, d.page, "演示")
        PhoneLiveTurn(4).collect({ emit ->
            emit("click \"前进\"\n")
            first.await()
            emit("click \"前进\"\nclick \"后退\"")
            ""
        }, { false }, dispatch = nodes::dispatch)
        assertEquals(listOf("前进", "前进", "后退"), d.taps)
    }
    @Test fun delegateChildTextCanOwnTouchEvenIfNotClickable() = runTest {
        val parent = PhoneUiNode("example", bounds = PhoneBounds(0, 60, 350, 200), clickable = true, ref = 1)
        val child = panel("相册").nodes.first().copy(ref = 2, parentRef = 1)
        val d = RecordingDriver(panel().copy(nodes = listOf(parent, child)))
        assertNull(drive(testNodes(d, d.page, "查看相册"), "click \"相册\""))
        assertEquals(listOf("相册"), d.taps)
    }
    @Test fun exactBoundsAndDescriptionHaveIndependentMeanings() = runTest {
        val p = panel("调音")
        val d = RecordingDriver(p.copy(nodes = p.nodes.map { it.copy(description = "切换曲目", resourceId = "widget:id/track") }))
        for (line in listOf("click bounds \"[0,100][36,140]\"", "click desc \"切换曲目\"", "click id \"widget:id/track\"")) {
            assertNull(drive(testNodes(d, d.page, "更换", null), line, true))
        }
        assertEquals(3, d.taps.size)
    }
    @Test fun hiddenDuplicatesDisabledClippedAndTinyTargetsNeverAuthorizeAnInput() = runTest {
        val page = panel("A", "B")
        val node = page.nodes.last()
        for (replacement in listOf(node.copy(visibleToUser = false), node.copy(enabled = false),
            node.copy(bounds = PhoneBounds(-10, 100, 50, 140)), node.copy(bounds = PhoneBounds(1, 10, 2, 20)),
            node.copy(password = true), node.copy(editable = true), node.copy(checkable = true))) {
            val current = page.copy(nodes = page.nodes.dropLast(1) + replacement)
            val d = RecordingDriver(current)
            assertNotNull(drive(testNodes(d, current, "分组"), "keys \"AB\""))
            assertTrue(d.taps.isEmpty())
        }
        val duplicate = page.copy(nodes = page.nodes + node.copy(visibleToUser = false))
        assertFalse("B" in PhoneControls(duplicate).visibleKeys)
    }
    @Test fun hiddenAncestorOrOverlappingLabelRejectsTarget() = runTest {
        val p = panel("入口")
        val node = p.nodes.single()
        val container = node.copy(visibleToUser = false, text = "")
        for (list in listOf(listOf(container, node.copy(parentRef = 1)), listOf(node, node.copy(text = "覆盖层")))) {
            val d = RecordingDriver(p.copy(nodes = list))
            assertNotNull(drive(testNodes(d, d.page, "点击"), "click \"入口\""))
            assertTrue(d.taps.isEmpty())
        }
    }
    @Test fun staticOutputMayChangeBetweenActions() = runTest {
        val p = panel("A", "B")
        fun state(text: String) = p.copy(nodes = p.nodes + PhoneUiNode("example", text = text, resourceId = "now",
            className = "android.widget.TextView", bounds = PhoneBounds(0, 0, 160, 60)))
        val d = RecordingDriver(state("未播放"))
        d.after = { d.page = state("正在播放") }
        assertNull(drive(testNodes(d, d.page, "切换"), "keys \"AB\""))
        assertEquals(listOf("A", "B"), d.taps)
    }
    @Test fun singleCharacterReadoutIsNotMistakenForAButton() = runTest {
        val p = panel("A", "B", "C")
        fun state(value: String) = p.copy(nodes = p.nodes + PhoneUiNode("example", text = value,
            resourceId = "output", className = "android.widget.TextView", bounds = PhoneBounds(10, 0, 200, 40)))
        val d = RecordingDriver(state(""))
        d.after = { d.page = state("曲".repeat(d.taps.size)) }
        assertNull(drive(testNodes(d, d.page, "选择"), "keys \"ABC\""))
        assertEquals(listOf("A", "B", "C"), d.taps)
    }

    @Test fun changingWindowsOrReplacingTargetsDropsTheTail() = runTest {
        val p = panel("A", "B")
        for (changed in listOf(p.copy(windowId = "two"), p.copy(activity = "another"), panel("B", "A"),
            panel("A", "B", "授权"), p.copy(packageName = "other"), panel("X", "B"))) {
            val d = RecordingDriver(p)
            d.after = { d.page = changed }
            assertNotNull(drive(testNodes(d, p, "切换"), "keys \"AB\""))
            assertEquals(listOf("A"), d.taps)
        }
    }
    @Test fun staleObservationBeforeFirstClickNeverDispatches() = runTest {
        val d = RecordingDriver(panel("A"))
        val nodes = testNodes(d, d.page, "操作")
        d.page = panel("A", "B")
        assertEquals("stale", drive(nodes, "click \"A\""))
        assertTrue(d.taps.isEmpty())
    }
    @Test fun observerCanStopAPlanBeforeAnyModelChunk() = runTest {
        val d = RecordingDriver(panel("A"))
        val nodes = testNodes(d, d.page, "查看") { testSurface.sample.copy(luma = IntArray(100) { 50 }) }
        var ended = false
        val error = runCatching {
            PhoneLiveTurn(4).collect({ try { awaitCancellation() } finally { ended = true } }, { false },
                watch = nodes::watch, dispatch = nodes::dispatch)
        }.exceptionOrNull()
        assertTrue(error is PhonePlanChanged)
        assertTrue(ended && d.taps.isEmpty())
    }
    @Test fun pointCannotUseChangedImageEvenWhenTreeMatches() = runTest {
        val d = RecordingDriver(panel("A"))
        val nodes = testNodes(d, d.page, "查看") { testSurface.sample.copy(luma = IntArray(100) { 80 }) }
        assertEquals("stale", drive(nodes, "click 10 20"))
    }
    @Test fun wrongOrStaleMenuPathDoesNotAuthorizeAnotherClick() = runTest {
        val p = panel("相册", "收藏")
        val d = RecordingDriver(p)
        d.after = { d.page = panel("收藏") }
        assertEquals("stale", drive(testNodes(d, p, "相册 收藏"), "open \"相册\"\nopen \"收藏\""))
        assertEquals(listOf("相册"), d.taps)
        assertNotNull(drive(testNodes(d, d.page, "未指定"), "open \"收藏\""))
        assertEquals(1, d.taps.size)
    }
    @Test fun rollbackAndLateAcknowledgementCannotSendNextAction() = runTest {
        val d = RecordingDriver(panel("A", "B"))
        var invalid = false
        d.after = { invalid = true }
        val turn = PhoneLiveTurn(2)
        turn.collect({ emit -> emit("keys \"AB\"\n"); awaitCancellation() }, { invalid },
            dispatch = testNodes(d, d.page, "切换")::dispatch)
        assertNotNull(turn.stopped)
        assertEquals(listOf("A"), d.taps)
    }
    @Test fun interruptedResponseCannotTurnTailIntoASecondClick() = runTest {
        val d = RecordingDriver(panel("A", "B"))
        val turn = PhoneLiveTurn(2)
        turn.collect({ emit -> emit("click \"A\"\nclick \"B\""); delay(100); error("网络中断") }, { false },
            dispatch = testNodes(d, d.page, "切换")::dispatch)
        assertNotNull(turn.stopped)
        assertEquals(listOf("A"), d.taps)
    }
}
