package com.ai.assistance.operit.core.tools.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

internal val testSurface = PhoneSurface(200, 400, PhoneFrame(400, 800, IntArray(100)), "frame")
internal fun testNodes(
    driver: PhoneUiDriver, page: PhoneUiSnapshot, task: String,
    frame: PhoneSurface? = testSurface, records: MutableList<String> = mutableListOf(),
    confirmEnter: suspend () -> Boolean = { false },
    sample: suspend () -> PhoneFrame = { testSurface.sample },
): PhoneLiveNodes {
    val executor = PhoneNodeActionExecutor(driver, { _, _ -> true }, { _, _, _, _ -> true }, { true }, {},
        { line, _ -> records += line })
    return PhoneLiveNodes(driver, page, task, executor, frame, sample, confirmEnter)
}

internal fun panel(vararg labels: String): PhoneUiSnapshot = PhoneUiSnapshot(1, "example", labels.mapIndexed { i, label ->
    PhoneUiNode("example", text = label, bounds = PhoneBounds(i * 40, 100, i * 40 + 36, 140), ref = i + 1)
}, PhoneBounds(0, 0, 400, 800), windowId = "one")

internal class RecordingDriver(var page: PhoneUiSnapshot) : PhoneUiDriver {
    val taps = mutableListOf<String>()
    val typed = mutableListOf<String>()
    var accept = true
    var after: () -> Unit = {}
    var beforeRead: () -> Unit = {}
    override suspend fun read(): PhoneUiSnapshot { beforeRead(); return page }
    override suspend fun tap(node: PhoneUiNode): Boolean { taps += node.text; after(); return accept }
    override suspend fun type(node: PhoneUiNode, text: String): Boolean { typed += text; after(); return accept }
}

internal suspend fun drive(nodes: PhoneLiveNodes, output: String, serial: Boolean = false): String? {
    val turn = PhoneLiveTurn(16, serial = serial)
    return try {
        turn.collect({ emit -> emit(output); "" }, { false }, dispatch = nodes::dispatch)
        turn.stopped
    } catch (stale: PhonePlanChanged) { "stale" }
}

class PhoneNodeActionExecutorTest {
    private val input = PhoneUiNode("example", text = "", editable = true, focused = true, ref = 2,
        bounds = PhoneBounds(0, 0, 260, 90))
    private val page = panel("搜索").let { it.copy(nodes = it.nodes + input) }

    @Test fun onlyActualDeliveredTextIsRecordedWithoutInventingReadback() = runTest {
        val d = RecordingDriver(page)
        val records = mutableListOf<String>()
        d.after = { d.page = panel("搜索结果") }
        val reason = drive(testNodes(d, page, "输入", null, records), "type \"音乐\"", true)
        assertNull(reason)
        assertEquals(listOf("音乐"), d.typed)
        assertEquals(listOf("type \"音乐\""), records)
    }
    @Test fun ambiguousMissingAndSecretFocusCannotReceiveText() = runTest {
        for (fields in listOf(emptyList(), listOf(input, input), listOf(input.copy(password = true)),
            listOf(input.copy(focused = false)), listOf(input.copy(enabled = false)))) {
            val d = RecordingDriver(page.copy(nodes = fields))
            assertNotNull(drive(testNodes(d, d.page, "编辑"), "type \"draft\""))
            assertTrue(d.typed.isEmpty())
        }
    }
    @Test fun unconfirmedTextNeverBecomesAReceipt() = runTest {
        val d = RecordingDriver(page).apply { accept = false }
        val records = mutableListOf<String>()
        assertNotNull(drive(testNodes(d, page, "输入", records = records), "type \"draft\"\nclick \"搜索\""))
        assertEquals(1, d.typed.size)
        assertTrue(d.taps.isEmpty() && records.isEmpty())
    }
    @Test fun aFocusedFieldDoesNotDisableOtherTouchTargets() = runTest {
        val d = RecordingDriver(page)
        assertNull(drive(testNodes(d, page, "搜索"), "click \"搜索\""))
        assertEquals(listOf("搜索"), d.taps)
    }
    @Test fun typingAndPageTransitionDiscardStaleSuffix() = runTest {
        val d = RecordingDriver(page)
        d.after = { d.page = panel("新的搜索页") }
        assertEquals("stale", drive(testNodes(d, page, "搜索"), "type \"音乐\"\nclick \"搜索\""))
        assertTrue(d.taps.isEmpty())
        assertEquals(1, d.typed.size)
    }
    @Test fun viewportMapsImagePixelsAndRejectsEdges() {
        assertEquals(20 to 60, testSurface.point(PhoneLiveCommand.Point(10, 30)))
        assertEquals(398 to 798, testSurface.point(PhoneLiveCommand.Point(199, 399)))
        for (p in listOf(PhoneLiveCommand.Point(200, 10), PhoneLiveCommand.Point(-1, 0), PhoneLiveCommand.Point(1, 400))) {
            assertTrue(runCatching { testSurface.point(p) }.exceptionOrNull() is PhoneUiException)
        }
    }
    @Test fun menuAndPointCannotSendSensitiveActions() = runTest {
        val d = RecordingDriver(panel("删除"))
        for (line in listOf("click \"删除\"", "open \"删除\"", "click 6 60", "press ENTER")) {
            assertNotNull(drive(testNodes(d, d.page, "删除"), line))
        }
        assertTrue(d.taps.isEmpty())
    }
    @Test fun enterIsAuthorizedOnceAndOnlyForTheObservedField() = runTest {
        val d = RecordingDriver(page)
        val records = mutableListOf<String>()
        var requests = 0
        val nodes = testNodes(d, page, "搜索", records = records, confirmEnter = { ++requests == 1 })
        assertNotNull(drive(nodes, "press ENTER\npress ENTER"))
        assertEquals(2, requests)
        assertEquals(listOf("press ENTER"), records)
        val switched = testNodes(d, page, "搜索", frame = null, records = records, confirmEnter = {
            d.page = page.copy(windowId = "different")
            true
        })
        assertEquals("stale", drive(switched, "press ENTER", serial = true))
        assertEquals(1, records.size)
    }

    @Test fun userStopFinishesWithoutResamplingAndANewRequestMayProceed() = runTest {
        val shared = java.util.concurrent.atomic.AtomicBoolean(false)
        val caller = MainUiStop(shared)
        val script = MainUiStop(shared)
        val effects = mutableListOf<String>()
        suspend fun publish(batch: MainUiStop) {
            batch.afterBatch(finish = { effects += "finish" }, resume = { effects += "model" })
        }
        script.stop()
        publish(caller)
        assertEquals(listOf("finish"), effects)
        publish(MainUiStop(java.util.concurrent.atomic.AtomicBoolean(false)))
        assertEquals(listOf("finish", "model"), effects)
    }

    @Test fun cancellationBelongsOnlyToTheInvokingBatch() {
        val batch = java.util.concurrent.atomic.AtomicBoolean(false)
        val old = MainUiStop(batch)
        val next = MainUiStop(java.util.concurrent.atomic.AtomicBoolean(false))
        old.stop()
        assertTrue(runCatching { MainUiStop(batch).checkActive() }.exceptionOrNull() is CancellationException)
        next.checkActive()
    }
}
