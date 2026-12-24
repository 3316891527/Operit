package com.ai.assistance.operit.ui.common.a2ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardPillLayoutTest {
    @Test fun shortLabelsFillTheRowIncludingRoundingRemainder() {
        val slots = cardPillSlots(listOf(48, 55, 48), viewport = 320, gap = 3)
        assertEquals(listOf(105, 105, 104), slots.map { it.width })
        assertEquals(listOf(0, 108, 216), slots.map { it.start })
        assertEquals(320, slots.last().end)
    }

    @Test fun oneLongLabelSharesSpaceWithoutForcingAnUnnecessaryScroll() {
        val slots = cardPillSlots(listOf(48, 180, 48), viewport = 300, gap = 3)
        assertEquals(listOf(54, 186, 54), slots.map { it.width })
        assertEquals(300, slots.last().end)
    }

    @Test fun overflowRevealsTheSelectionWithTheSmallestScroll() {
        val slots = cardPillSlots(listOf(75, 105, 640), viewport = 160, gap = 4)
        assertEquals(listOf(75, 105, 160), slots.map { it.width })
        assertEquals(24, slots[1].revealOffset(scroll = 0, viewport = 160))
        assertEquals(32, slots[1].revealOffset(scroll = 32, viewport = 160))
        assertEquals(188, slots[2].revealOffset(scroll = 32, viewport = 160))
        assertEquals(0, slots[0].revealOffset(scroll = 188, viewport = 160))
    }

    @Test fun emptyAndZeroWidthRowsHaveNoIndicator() {
        assertTrue(cardPillSlots(emptyList(), 300, 3).isEmpty())
        assertTrue(cardPillSlots(listOf(60, 70), 0, 3).isEmpty())
        assertEquals(listOf(CardPillSlot(0, 160)), cardPillSlots(listOf(80), 160, 3))
    }

    @Test fun everyOptionRemainsReachableAtNarrowAndWideWidths() {
        for (count in 1..32) for (viewport in listOf(40, 120, 240, 360, 720, 1080)) {
            val natural = List(count) { 48 + (it * 23) % 160 }
            val slots = cardPillSlots(natural, viewport, gap = 3)
            val limit = slots.last().end - viewport
            assertTrue(limit >= 0)
            assertEquals(0, slots.first().start)
            slots.forEachIndexed { index, slot ->
                if (index > 0) assertEquals(slots[index - 1].end + 3, slot.start)
                assertTrue(slot.width in minOf(natural[index], viewport)..viewport)
                for (start in listOf(0, limit / 2, limit)) {
                    val scroll = slot.revealOffset(start, viewport)
                    assertTrue(scroll in 0..limit)
                    assertTrue(slot.start >= scroll && slot.end <= scroll + viewport)
                }
            }
        }
    }
}
