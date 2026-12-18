package com.ai.assistance.operit.core.tools.agent

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Android 的 ICU 与 JVM 正则实现不同，实测主屏指令和节点边界解析。 */
@RunWith(AndroidJUnit4::class)
class PhoneUiParsingAndroidTest {
    @Test fun streamedCommandsWorkWithAndroidIcu() = runBlocking {
        val commands = mutableListOf<PhoneLiveCommand>()
        for (line in listOf("keys \"128×36=\"", "type \"燕云十六声\"")) {
            val turn = PhoneLiveTurn(10)
            turn.collect({ emit ->
                for (part in line.chunked(3)) emit(part)
                line
            }, { false }) { command, _ -> commands += command }
            assertNull(turn.stopped)
        }
        assertEquals(
            listOf(PhoneLiveCommand.Keys("128×36="), PhoneLiveCommand.Control("type", "燕云十六声")),
            commands,
        )
    }

    @Test fun obsoleteScreenAndNodeNumbersNeverDispatch() = runBlocking {
        for (line in listOf("keys 4 \"128×36=\"", "type 1 7 \"燕云十六声\"")) {
            val turn = PhoneLiveTurn(10)
            turn.collect({ emit -> emit(line); line }, { false }) { _, _ -> fail("旧版带编号指令不应派发") }
            assertTrue(turn.formatError)
            assertNotNull(turn.stopped)
        }
    }

    @Test fun accessibilityBoundsUseExplicitLiteralBrackets() {
        assertEquals(PhoneBounds(12, 34, 56, 78), PhoneBounds.parse("[12,34][56,78]"))
        assertNull(PhoneBounds.parse("12,34,56,78"))
    }
}
