package com.ai.assistance.operit.core.tools.agent

import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.stream.stream
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** 画面与节点独立变化。模型图 100 × 200，屏幕 400 × 800，局部图 128 × 256。 */
class PhoneMotionTest {
    private val logging = AppLogger.enableSystemLog
    @Before fun disableLog() { AppLogger.enableSystemLog = false }
    @After fun restoreLog() { AppLogger.enableSystemLog = logging }

    private val icon = PhoneUiNode("app", text = "目录", clickable = true, ref = 1, bounds = PhoneBounds(270, 370, 330, 430))
    private val clock = PhoneUiNode("app", text = "00:01", resourceId = "counter", className = "android.widget.TextView",
        ref = 2, bounds = PhoneBounds(20, 660, 160, 700))
    private val origin = PhoneUiSnapshot(1, "app", listOf(icon, clock), PhoneBounds(0, 0, 400, 800), windowId = "main")
    private val canvas = origin.copy(nodes = listOf(PhoneUiNode("app", className = "android.view.SurfaceView",
        bounds = origin.screenBounds, ref = 1)))

    // 两个相隔的固定导航区；中间的图标可以是实底、镂空、被遮住或完全消失。
    private fun frame(value: Int, target: String = "solid", bars: Boolean = true, coarse: Int = value): PhoneFrame {
        val map = IntArray(128 * 256) { i ->
            val x = i % 128
            val y = i / 128
            val r = maxOf(kotlin.math.abs(x - 96), kotlin.math.abs(y - 128))
            when {
                target == "line" && x in 30..46 && (y in 35..44 || y in 200..209) && x % 3 == 0 -> 248
                bars && x in 20..104 && (y in 24..30 || y in 220..232) -> if (x % 3 == 0) 240 else 8
                target == "shifted" && maxOf(kotlin.math.abs(x - 99), kotlin.math.abs(y - 128)) == 2 -> 248
                r <= 4 && target == "masked" -> -1
                r <= 4 && target == "solid" -> if (r == 2) 248 else 8
                r == 2 && (target == "outline" || target == "line") -> 248
                r <= 4 && target == "covered" -> 150
                r <= 4 && target == "blank" -> 8
                else -> value
            }
        }
        val luma = IntArray(768) { if (it in 64..700) coarse else 10 }
        return PhoneFrame(400, 800, luma, PhoneTargetMap(128, 256, map))
    }
    private fun image(base: PhoneFrame) = PhoneSurface(100, 200, base, "frame")

    @Test fun backgroundCanMoveBeforeTheFirstLabelOrCoordinateClick() = runTest {
        for (cmd in listOf("click \"目录\"", "click 75 100", "press BACK", "open \"目录\"")) {
            val driver = RecordingDriver(origin)
            val records = mutableListOf<String>()
            var shots = 0
            val nodes = testNodes(driver, origin, "打开目录", image(frame(26)), records) { frame(if (++shots == 1) 104 else 184) }
            repeat(6) { nodes.watch() }
            assertEquals(1, shots)
            driver.page = origin.copy(nodes = listOf(icon, clock.copy(text = "00:03")))
            assertNull(cmd, drive(nodes, cmd))
            assertEquals(listOf(cmd), records)
            assertEquals(2, shots)
            assertEquals(1, nodes.motionChecks)
        }
    }

    @Test fun fixedHollowIconOnMovingCanvasWithoutClickableNodesIsAddressable() = runTest {
        val records = mutableListOf<String>()
        var shots = 0
        val nodes = testNodes(RecordingDriver(canvas), canvas, "查看面板", image(frame(20, "outline")), records) {
            frame(if (++shots == 1) 100 else 160, "outline")
        }
        assertNull(drive(nodes, "click 75 100"))
        assertEquals(listOf("click 75 100"), records)
    }

    @Test fun stableTreeCannotAuthorizeBlankDisappearedMaskedOrTransientlyCoveredIcon() = runTest {
        for ((a, b, c) in listOf(Triple("blank", "blank", "blank"), Triple("solid", "solid", "covered"),
            Triple("solid", "masked", "solid"), Triple("outline", "outline", "shifted"), Triple("outline", "outline", "none"),
            Triple("solid", "covered", "solid"), Triple("none", "none", "none"))) {
            val records = mutableListOf<String>()
            var shots = 0
            val nodes = testNodes(RecordingDriver(origin), origin, "查看", image(frame(20, a)), records) {
                if (++shots == 1) frame(100, b) else frame(160, c)
            }
            nodes.watch()
            assertEquals("$a $b $c", "stale", drive(nodes, "click 75 100"))
            assertTrue(records.isEmpty())
        }
    }

    @Test fun smallTargetChangeBelowGlobalThresholdIsStillRejected() = runTest {
        val nodes = testNodes(RecordingDriver(origin), origin, "查看", image(frame(20))) { frame(20, "covered") }
        val err = runCatching { nodes.dispatch(PhoneLiveCommand.Point(75, 100)) {} }.exceptionOrNull()
        assertEquals(PhoneStaleReason.LOCAL_PIXELS, (err as PhonePlanChanged).reason)
        assertEquals("dispatch", err.stage)
    }

    @Test fun oneTransitionWithStaticToolbarIsNotContinuousMotion() = runTest {
        for (cmd in listOf("click 75 100", "click \"目录\"", "press BACK")) {
            val records = mutableListOf<String>()
            val nodes = testNodes(RecordingDriver(origin), origin, "查看", image(frame(20)), records) { frame(150) }
            nodes.watch()
            assertEquals("stale", drive(nodes, cmd))
            assertTrue(records.isEmpty())
        }
    }

    @Test fun windowChangeDuringPlanningHasADistinctReasonEvenIfPixelsMatch() = runTest {
        val d = RecordingDriver(origin)
        val nodes = testNodes(d, origin, "查看", image(frame(20))) { frame(20) }
        nodes.watch()
        d.page = origin.copy(windowId = "dialog")
        val e = runCatching { nodes.watch() }.exceptionOrNull() as PhonePlanChanged
        assertEquals("watch", e.stage)
        assertEquals(PhoneStaleReason.WINDOW, e.reason)
    }

    @Test fun changedTargetOrWarningNeverCountsAsPassiveText() = runTest {
        val replacement = listOf(icon.copy(enabled = false), icon.copy(selected = true), icon.copy(text = "新的目录"),
            icon.copy(bounds = PhoneBounds(100, 100, 160, 170)), icon.copy(password = true), icon.copy(packageName = "other"))
        val scenes = replacement.map { origin.copy(nodes = listOf(it, clock)) } + listOf(
            origin.copy(nodes = listOf(icon, clock.copy(text = "新页面"))),
            origin.copy(nodes = listOf(icon, clock.copy(text = "警告"))),
            origin.copy(nodes = listOf(icon, clock.copy(text = "确认付款"))),
            origin.copy(nodes = listOf(icon, clock.copy(text = "加载中"))),
            origin.copy(nodes = listOf(icon, clock, icon.copy(text = "弹层"))),
            origin.copy(packageName = "other"), origin.copy(activity = "other"), origin.copy(screenBounds = PhoneBounds(0, 0, 800, 400)))
        for (page in scenes) {
            val driver = RecordingDriver(page)
            val nodes = testNodes(driver, origin, "查看", image(frame(20))) { frame(20) }
            assertEquals("stale", drive(nodes, "click \"目录\""))
            assertTrue(driver.taps.isEmpty())
        }
    }

    @Test fun changedPageWithoutLandmarksAbortsDuringPlanning() = runTest {
        val nodes = testNodes(RecordingDriver(origin), origin, "查看", image(frame(20))) { frame(110, bars = false) }
        val reason = runCatching { nodes.watch() }.exceptionOrNull() as PhonePlanChanged
        assertEquals(PhoneStaleReason.LAYOUT, reason.reason)
        assertEquals("watch", reason.stage)
    }

    @Test fun focusedFieldCanContinueOnlyWhenTheVerySameInputWasTapped() = runTest {
        val input = icon.copy(text = "", resourceId = "entry", editable = true)
        val page = origin.copy(nodes = listOf(input))
        for (after in listOf(input.copy(focused = true), input.copy(focused = true, text = "新内容"),
            input.copy(focused = true, resourceId = "other"))) {
            val d = RecordingDriver(page)
            d.after = { d.page = page.copy(nodes = listOf(after)) }
            val nodes = testNodes(d, page, "录入")
            val reason = drive(nodes, "click id \"entry\"\ntype \"草稿\"")
            if (after == input.copy(focused = true)) {
                assertNull(reason)
                assertEquals(listOf("草稿"), d.typed)
            } else {
                assertNotNull(reason)
                assertTrue(d.typed.isEmpty())
            }
        }
    }

    private inner class Device(private val page: PhoneUiSnapshot, private val animated: Boolean, now: () -> Long) : PhoneMainDevice, PhoneUiDriver {
        override val source = PhoneMainSource.ACCESSIBILITY
        override val driver get() = this
        override val launch = PhoneAppLaunchState(now)
        override suspend fun checkBackend() = Unit
        override suspend fun read(): PhoneUiSnapshot {
            reads++
            delay(55)
            return page
        }
        override suspend fun open(target: PhoneLaunchTarget) = launch.accepted(target.packageName)
        val active = mutableSetOf<String>()
        val taps = mutableListOf<Pair<Int, Int>>()
        var shots = 0
        var reads = 0
        var render: ((Int) -> PhoneFrame)? = null
        override suspend fun frame(forModel: Boolean, register: (String) -> Unit): PhoneSurface {
            shots++
            delay(850)
            if (forModel) {
                assertTrue(active.isEmpty())
                active.add("frame$shots")
                register("frame$shots")
            }
            return image(render?.invoke(shots) ?: frame(if (animated) 20 + 45 * (shots % 5) else 20))
        }
        override fun release(id: String) { assertTrue(active.remove(id)) }
        override suspend fun tap(node: PhoneUiNode) = requireNotNull(node.bounds).run { tap(centerX, centerY) }
        override suspend fun tap(x: Int, y: Int) = taps.add(x to y)
        override suspend fun type(node: PhoneUiNode, text: String) = error("意外输入")
        override suspend fun press(key: String) = error("意外按键")
        override suspend fun drag(x: Int, y: Int, xx: Int, yy: Int) = error("意外拖动")
        override suspend fun confirmEnter() = error("意外确认")
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun startupAndLongModelWaitKeepOneImageAndBoundTheNumberOfCaptures() = runTest {
        for (animated in listOf(false, true)) {
            val d = Device(if (animated) canvas else origin, animated) { testScheduler.currentTime }
            val perf = PhoneAgentPerformance()
            val session = PhoneMainSession(d, perf, 10, true, {}) {
                assertEquals(1, d.active.size)
                stream { delay(4800); emit("click 75 100") }
            }
            session.start(PhoneLaunchTarget("app", "演示"))
            val result = session.step("点击菜单图标", null) { false }
            assertTrue(result.success && !result.finished)
            assertEquals(listOf(300 to 400), d.taps)
            assertEquals(1, perf.modelCalls)
            assertEquals(4, d.shots)
            if (!animated) assertEquals(6, d.reads)
            assertTrue(d.active.isEmpty())
        }
    }

    @Test fun minorPanelRefreshDoesNotCancelStableGroupOrAddFramesPerKey() = runTest {
        val buttons = panel("A", "B").nodes.map { it.copy(clickable = true) }
        val page = panel().copy(nodes = buttons)
        val driver = RecordingDriver(page)
        val base = frame(20)
        var samples = 0
        val live = base.copy(luma = base.luma.copyOf().apply { fill(210, 480, 515) })
        val nodes = testNodes(driver, page, "录入", image(base)) { samples++; live }
        repeat(5) { nodes.watch() }
        assertNull(drive(nodes, "keys \"ABABABABABA\""))
        assertEquals(11, driver.taps.size)
        assertEquals(2, samples)
    }

    @Test fun movingContentDoesNotAuthorizeDragOrConfirmedEnter() = runTest {
        for (command in listOf("drag 40 150 40 60", "press ENTER", "type \"文字\"")) {
            val records = mutableListOf<String>()
            val d = RecordingDriver(origin)
            val nodes = testNodes(d, origin, "操作", image(frame(20)), records, { true }) { frame(160) }
            assertEquals("stale", drive(nodes, command))
            assertTrue(records.isEmpty())
        }
    }

    @Test fun aConfirmedTapCannotBeReplayedAfterTheNextObservationChanges() = runTest {
        val driver = RecordingDriver(origin)
        driver.after = { driver.page = origin.copy(windowId = "dialog") }
        val nodes = testNodes(driver, origin, "查看", image(frame(20))) { frame(20) }
        assertEquals("stale", drive(nodes, "click \"目录\"\nclick \"目录\""))
        assertEquals(listOf("目录"), driver.taps)
    }

    @Test fun onlyUnobstructedLongScrollWithinSameOwnerCanCrossMovingContent() = runTest {
        val panel = canvas.nodes.single().copy(scrollable = true)
        val obstacle = icon.copy(ref = 2, bounds = PhoneBounds(170, 375, 215, 430))
        for ((extra, allowed) in listOf(null to true, obstacle to false, obstacle.copy(text = "确认") to false,
            obstacle.copy(scrollable = true, bounds = origin.screenBounds) to false)) {
            val page = origin.copy(nodes = listOfNotNull(panel, extra))
            val records = mutableListOf<String>()
            var shots = 0
            val nodes = testNodes(RecordingDriver(page), page, "滚动", image(frame(20)), records) {
                frame(if (++shots == 1) 100 else 180)
            }
            val command = "drag 50 150 50 50"
            val status = drive(nodes, command)
            if (allowed) {
                assertNull(status)
                assertEquals(listOf(command), records)
            } else {
                assertEquals("stale", status)
                assertTrue(records.isEmpty())
            }
        }
    }

    @Test fun motionCannotAuthorizeCoordinateOnOverlappingButtonsOrInBlankSpace() = runTest {
        val page = origin.copy(nodes = listOf(icon, icon.copy(ref = 2, text = "浮动按钮")))
        for (command in listOf("click 75 100", "click 40 100")) {
            val records = mutableListOf<String>()
            val nodes = testNodes(RecordingDriver(page), page, "操作", image(frame(20)), records) { frame(100) }
            assertEquals("stale", drive(nodes, command))
            assertTrue(records.isEmpty())
        }
    }

    @Test fun unrelatedTextureIsNotLayoutEvidence() {
        fun noise(seed: Int): PhoneTargetMap {
            val source = kotlin.random.Random(seed)
            return PhoneTargetMap(256, 560, IntArray(256 * 560) { source.nextInt(256) })
        }
        val first = noise(1)
        assertTrue(first.sharesLayout(first))
        for (seed in 2..21) assertFalse(first.sharesLayout(noise(seed)))
    }

    @Test fun aChangingReadoutUnderThePointCannotBeIgnored() = runTest {
        val d = RecordingDriver(origin.copy(nodes = listOf(icon, clock.copy(text = "00:02"))))
        val nodes = testNodes(d, origin, "查看", image(frame(20))) { frame(20) }
        val err = runCatching { nodes.dispatch(PhoneLiveCommand.Point(20, 170)) {} }.exceptionOrNull()
        assertEquals(PhoneStaleReason.NODE_LABEL, (err as PhonePlanChanged).reason)
    }

    @Test fun transparentControlsNeedNoStationaryOpaqueBackground() = runTest {
        val records = mutableListOf<String>()
        var shots = 0
        val nodes = testNodes(RecordingDriver(canvas), canvas, "查看", image(frame(20, "line", false)), records) {
            frame(if (++shots == 1) 100 else 160, "line", false)
        }
        nodes.watch()
        assertNull(drive(nodes, "click 75 100"))
        assertEquals(listOf("click 75 100"), records)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun transitionCandidateNeverLeaksIntoTheModelOrSurvivesRelease() = runTest {
        val d = Device(origin, false) { testScheduler.currentTime }
        d.render = { i -> if (i == 2) frame(190, "none", false) else frame(if (i == 1) 20 else 190) }
        val perf = PhoneAgentPerformance()
        val session = PhoneMainSession(d, perf, 10, true, {}) {
            assertEquals(setOf("frame3"), d.active)
            stream { emit("click 75 100") }
        }
        session.start(PhoneLaunchTarget("app", "演示"))
        session.step("打开目录面板", null) { false }
        assertEquals(1, perf.modelCalls)
        assertEquals(listOf(300 to 400), d.taps)
        assertTrue(d.active.isEmpty())
    }

    @Test fun motionClickForcesNewObservationEvenWhenTheSameControlsRemain() = runTest {
        val driver = RecordingDriver(origin)
        var shots = 0
        val nodes = testNodes(driver, origin, "查看", image(frame(20))) { frame(if (++shots == 1) 100 else 180) }
        nodes.watch()
        assertEquals("stale", drive(nodes, "click \"目录\"\nclick \"目录\""))
        assertEquals(listOf("目录"), driver.taps)
        assertEquals(2, shots)
    }

    @Test fun minorOneTimeChangeCannotAuthorizeACoordinateOnASparseTree() = runTest {
        val base = frame(20)
        val changed = base.copy(luma = base.luma.copyOf().apply { fill(190, 64, 115) })
        val records = mutableListOf<String>()
        val nodes = testNodes(RecordingDriver(canvas), canvas, "查看", image(base), records) { changed }
        nodes.watch()
        assertEquals("stale", drive(nodes, "click 75 100"))
        assertTrue(records.isEmpty())
    }
}
