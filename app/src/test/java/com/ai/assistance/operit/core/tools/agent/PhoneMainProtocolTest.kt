package com.ai.assistance.operit.core.tools.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class PhoneMainProtocolTest {
    @Test fun mainOnlyAdvertisesCurrentCapabilities() {
        for (en in listOf(true, false)) {
            val node = PhoneMainProtocol.prompt(en, visual = false, canLaunch = false, canType = false, keypad = true)
            val menu = PhoneMainProtocol.prompt(en, false, false, false)
            assertFalse("visibleKeys" in menu || "keys " in menu)
            assertTrue("visibleKeys" in node && "click " in node && "press BACK" in node)
            assertFalse("只输出一条" in node || "Output one plain command" in node)
            val image = PhoneMainProtocol.prompt(en, visual = true, canLaunch = true, canType = false)
            for (prompt in listOf(node, image)) {
                for (old in listOf("Inspect", "Observe", "Sequence", "Replay", "do(", "finish(", "<answer>", "\"action\"")) {
                    assertFalse(old, old in prompt)
                }
            }
            assertTrue("keys" in node && "tap " in node && "point " !in node && "swipe " !in node)
            assertTrue("keys" !in image && "point " in image && "swipe " in image)
            assertTrue("type " !in node && "launch " !in node && "launch " in image)
            assertTrue("type " in PhoneMainProtocol.prompt(en, false, true, true))
        }
    }

    @Test fun hostChoosesObservationByCapabilities() {
        for (images in listOf(false, true)) {
            assertNull(phoneMainSource(false, false, images))
            for (shell in listOf(false, true)) assertEquals(PhoneMainSource.ACCESSIBILITY, phoneMainSource(true, shell, images))
        }
        assertEquals(PhoneMainSource.IMAGE, phoneMainSource(false, true, true))
        assertEquals(PhoneMainSource.SHELL, phoneMainSource(false, true, false))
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
            for (piece in (metadata + "\nkeys 4 \"128×36=\"\n").chunked(3)) emit(piece)
            first.await()
            ""
        }, { false }) { cmd, _ -> commands += cmd; first.complete(Unit) }
        assertNull(turn.stopped)
        assertEquals(listOf(PhoneLiveCommand.Keys(4, "128×36=")), commands)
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

    @Test fun currentLineAndQuotedArgumentsAreAccepted() = runTest {
        val commands = mutableListOf<PhoneLiveCommand>()
        for (line in listOf("tap 2 8", "type 3 9 \"a\\\"b\"", "point 0 999", "<think>checking</think>\ndone \"显示 7\"")) {
            val turn = PhoneLiveTurn(1)
            turn.collect({ emit -> emit(line); line }, { false }) { cmd, _ -> commands += cmd }
            assertNull(turn.stopped)
        }
        assertEquals(listOf(PhoneLiveCommand.Node(2, 8, null), PhoneLiveCommand.Node(3, 9, "a\"b"),
            PhoneLiveCommand.Point("0,999"), PhoneLiveCommand.Control("done", "显示 7")), commands)
    }

    @Test fun compactChineseKeypadKeepsReadoutAndValidatesEveryPress() = runTest {
        val labels = (0..9).map(Int::toString) + listOf("加", "等于", "乘以") + List(19) { "辅助按钮$it" }
        val taps = mutableListOf<String>()
        fun page() = PhoneUiSnapshot(4, "sample", labels.mapIndexed { i, label ->
            PhoneUiNode("sample", resourceId = "sample:id/test_button_$i", description = label,
                bounds = PhoneBounds(0, 50 * i, 40, 50 * i + 45), clickable = true)
        } + PhoneUiNode("sample", text = if (taps.size == 7) "4608" else taps.joinToString("").ifEmpty { "0" }, bounds = PhoneBounds(0, 1700, 200, 1750)))
        val driver = object : PhoneUiDriver {
            override suspend fun read() = page()
            override suspend fun tap(node: PhoneUiNode): Boolean { taps += requireNotNull(node.keySymbol()); return true }
            override suspend fun type(node: PhoneUiNode, text: String) = false
        }
        assertEquals(33, page().summary().shown.size)
        val nodes = PhoneLiveNodes(driver, page(), "输入 128×36 并按等号") {}
        nodes.dispatch(PhoneLiveCommand.Keys(4, "128×36=")) {}
        assertEquals("128×36=", taps.joinToString(""))
        assertEquals(listOf("4608"), nodes.after?.calculatorReadout())
    }

    @Test fun numericReadbackIsNotASubstringOrAnExpression() {
        assertTrue(needsCalculatorInput("在计算器输入128×36并按等号"))
        assertFalse(needsCalculatorInput("读取计算器当前显示的结果"))
        assertTrue(confirmsReadout(listOf("4,608"), listOf("4608"), "显示 4608"))
        assertFalse(confirmsReadout(listOf("0"), listOf("0"), "4608"))
        assertFalse(confirmsReadout(listOf("36"), listOf("36"), "128×36=999"))
        assertFalse(confirmsReadout(listOf("128×36"), listOf("128×36"), "128×36"))
        assertFalse(confirmsReadout(listOf("4608"), listOf("0"), "4608"))
    }

    @Test fun keypadChildrenAreNotCalculatorReadouts() {
        val rect = PhoneBounds(0, 0, 150, 150)
        val parent = PhoneUiNode("app", clickable = true, bounds = rect)
        val label = PhoneUiNode("app", parentRef = 1, text = "9", bounds = rect)
        val readout = PhoneUiNode("app", text = "0", bounds = rect)
        val page = PhoneUiSnapshot(3, "app", listOf(parent, label, readout))
        assertEquals(listOf("0"), page.calculatorReadout())
    }
}
