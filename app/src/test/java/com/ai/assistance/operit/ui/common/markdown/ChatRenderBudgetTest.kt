package com.ai.assistance.operit.ui.common.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRenderBudgetTest {
    @Test
    fun layoutRetainsAtMostOneHundredSmallEntries() {
        assertEquals(100, ChatRenderBudget.layoutBytes / ChatRenderBudget.layoutWeight(1, 1))
    }

    @Test
    fun longAndManyLineMessagesExceedBudgetWithoutOverflow() {
        assertTrue(ChatRenderBudget.layoutWeight(3_000_000, 1) > ChatRenderBudget.layoutBytes)
        assertTrue(ChatRenderBudget.layoutWeight(80_000, 80_000) > ChatRenderBudget.layoutBytes)
        assertEquals(Int.MAX_VALUE, ChatRenderBudget.layoutWeight(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test
    fun formulaCacheScalesWithHeapAndHasAHardLimit() {
        assertEquals(2048, ChatRenderBudget.formulaKiB(128L shl 20))
        assertEquals(8192, ChatRenderBudget.formulaKiB(512L shl 20))
        assertEquals(8192, ChatRenderBudget.formulaKiB(1024L shl 20))
    }

    @Test
    fun bitmapRoundingNeverLeavesUnchargedEntries() {
        assertEquals(1, ChatRenderBudget.bitmapKiB(1))
        assertEquals(1, ChatRenderBudget.bitmapKiB(1024))
        assertEquals(2, ChatRenderBudget.bitmapKiB(1025))
        assertEquals(2097152, ChatRenderBudget.bitmapKiB(Int.MAX_VALUE))
    }
}
