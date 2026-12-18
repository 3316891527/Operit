package com.ai.assistance.operit.core.tools.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class PhoneMainProtocolTest {
    @Test fun mainOnlyAdvertisesCurrentCapabilities() {
        val fast = PhoneMainProtocol.prompt(true, listOf("A", "B"))
        val serial = PhoneMainProtocol.prompt(false, listOf("A", "B"))
        assertTrue("keys" in fast && "click X Y" in fast && "drag" in fast && "open" in fast)
        assertFalse("visibleKeys" in PhoneMainProtocol.prompt(true, listOf("A")))
        assertTrue("ONE command" in serial && "click bounds" in serial)
        assertFalse("keys" in serial || "drag" in serial || "click X Y" in serial)
        assertNull(phoneMainSource(false, false))
        assertEquals(PhoneMainSource.SHELL, phoneMainSource(false, true))
        assertEquals(PhoneMainSource.ACCESSIBILITY, phoneMainSource(true, true))
    }

    @Test fun extractsOnlyExplicitOpeningApp() {
        assertEquals("com.android.bbkcalculator", PhoneLaunchRequest.initialQuery("启动系统计算器应用（包名 com.android.bbkcalculator），输入128×36"))
        assertEquals("系统计算器", PhoneLaunchRequest.initialQuery("打开系统计算器，实际计算 128×36"))
        assertNull(PhoneLaunchRequest.initialQuery("当前计算器已打开，不要再次启动"))
        assertNull(PhoneLaunchRequest.initialQuery("不要打开设置"))
    }

    @Test fun fragmentedResponsesMetadataIsInvisibleBeforeFirstDispatch() = runTest {
        val first = CompletableDeferred<Unit>()
        val metadata = "<meta provider=\"openai:responses_reasoning\">" + "Q".repeat(4300) + "\nback\n</meta>"
        val turn = PhoneLiveTurn(9)
        val commands = mutableListOf<PhoneLiveCommand>()
        turn.collect({ emit ->
            for (piece in (metadata + "\nkeys \"128×36=\"\n").chunked(3)) emit(piece)
            first.await()
            ""
        }, { false }) { cmd, _ -> commands += cmd; first.complete(Unit) }
        assertNull(turn.stopped)
        assertEquals(listOf(PhoneLiveCommand.Keys("128×36=")), commands)
    }

    @Test fun incompleteMetadataOldFormatsAndFreeTextCannotTriggerInput() = runTest {
        for (raw in listOf("<meta provider='openai:responses_reasoning'>\nback", "<answer>back</answer>",
            "{\"action\":\"Inspect\"}", "do(action=\"Home\")", "OK\nback", "```\nhome\n```", "<think>\nback\n</think>",
            "point 1000 50", "type 1 3 \"x\" \"y\"", "tap 1 3 \"oops\"", "type 1 4", "back;home")) {
            val turn = PhoneLiveTurn(4)
            turn.collect({ emit -> emit(raw); raw }, { false }) { _, _ -> fail(raw) }
            assertNotNull(raw, turn.stopped)
        }
    }

    private suspend fun parse(raw: String, serial: Boolean = false, budget: Int = 16): List<PhoneLiveCommand> {
        val commands = mutableListOf<PhoneLiveCommand>()
        PhoneLiveTurn(budget, serial = serial).collect({ emit ->
            for (fragment in raw.chunked(2)) emit(fragment)
            ""
        }, { false }) { action, _ -> commands.add(action) }
        return commands
    }

    @Test fun absolutePointsAndQuotedTypesUseTheReferenceGrammar() = runTest {
        assertEquals(listOf(PhoneLiveCommand.Point(2, 46)), parse("tap 2 46"))
        assertEquals(listOf(PhoneLiveCommand.Point(2, 46)), parse("click 2 46"))
        assertEquals(listOf(PhoneLiveCommand.Control("type", "a\"b")), parse("type \"a\\\"b\"", true))
        assertEquals(listOf(PhoneLiveCommand.Control("done", "结果")), parse("<think>ignored</think>\ndone \"结果\""))
        assertEquals(listOf(PhoneLiveCommand.Click("id", "a")), parse("click id \"a\"", true))
        assertEquals(listOf(PhoneLiveCommand.Click("desc", "乐谱")), parse("click desc \"乐谱\""))
    }
    @Test fun serialRejectsWholeMultilineReplyBeforeDispatch() = runTest {
        for (raw in listOf("click \"a\"\nclick \"b\"", "tap 2 46", "keys \"abc\"", "open \"目录\"", "drag 2 3 4 5")) {
            assertTrue(raw, parse(raw, true).isEmpty())
        }
    }
    @Test fun acceptsOnlyBoundedWaitAndGroups() = runTest {
        assertEquals(2, parse("click \"A\"\nwait 2000").size)
        assertEquals(1, parse("wait 0").size)
        assertTrue(parse("wait 2001").isEmpty())
        assertTrue(parse("keys \"ABC\"", budget = 2).isEmpty())
        assertTrue(parse("keys \"12345678901234567\"", budget = 20).isEmpty())
        assertEquals(listOf(PhoneLiveCommand.Keys("AAB")), parse("keys \"A AB\"\nclick \"B\""))
    }
    @Test fun backAndTerminalSealTheStream() = runTest {
        assertEquals(listOf(PhoneLiveCommand.Control("press", "BACK")), parse("press BACK\npress TAB"))
        assertEquals(listOf(PhoneLiveCommand.Control("ask", "需要确认")), parse("ask \"需要确认\"\nclick \"A\""))
        assertEquals(listOf(PhoneLiveCommand.Open("首页")), parse("open \"首页\"\nclick \"A\""))
    }
    @Test fun noImageOrMarkupFromPreviousObservation() {
        val frame = PhoneSurface(50, 90, PhoneFrame(100, 180, intArrayOf(0)), "<current>")
        val page = PhoneUiSnapshot(9, "app", emptyList())
        val turns = PhoneMainProtocol.turns("<link>", listOf("assistant" to "press BACK"), page,
            "{\"label\":\"<link>\"}", frame, listOf("A", "B"), "", 8, "app")
        assertEquals(listOf("system", "user", "assistant", "user"), turns.map { it.first })
        assertTrue(turns.last().second.endsWith("<current>"))
        assertFalse(turns.any { "<link>" in it.second })
        assertTrue("visibleKeys" in turns.last().second)
        assertTrue("one level" in turns.last().second)
    }
    @Test fun instantOnlyAcceptsSingleOperation() {
        assertNull(PhoneMainProtocol.instant("点击搜索，然后输入文字", null))
        assertNull(PhoneMainProtocol.instant("打开浏览器搜索", null))
        assertEquals("press BACK", PhoneMainProtocol.instant("返回", null))
        assertEquals("click \"乐谱\"", PhoneMainProtocol.instant("点击乐谱", null))
    }
}
