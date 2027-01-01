package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.ThemeScriptViewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeViewportReadsTest {
    private val base = ThemeScriptViewport(360f, 640f, 2f, 1f)

    @Test fun everyCombinationOnlyObservesItsDeclaredFields() {
        val changes = listOf(
            ThemeViewportReads.WIDTH to base.copy(widthDp = 390f),
            ThemeViewportReads.HEIGHT to base.copy(heightDp = 320f),
            ThemeViewportReads.DENSITY to base.copy(density = 3f),
            ThemeViewportReads.FONT_SCALE to base.copy(fontScale = 1.5f),
            (ThemeViewportReads.WIDTH or ThemeViewportReads.WIDTH_CLASS) to ThemeScriptViewport(600f, 640f, 2f, 1f),
        )
        for (bits in 0..ThemeViewportReads.ALL_BITS) {
            val reads = ThemeViewportReads(bits)
            assertTrue(reads.unchanged(base, base))
            assertEquals(bits == 0, reads.empty)
            assertEquals(bits and ThemeViewportReads.HEIGHT != 0, reads.needsHeight)
            assertEquals(bits and (ThemeViewportReads.WIDTH or ThemeViewportReads.WIDTH_CLASS) != 0, reads.needsWidth)
            for ((changed, next) in changes) {
                assertEquals("读取 $bits，变化 $changed", bits and changed == 0, reads.unchanged(base, next))
            }
        }
    }

    @Test fun widthClassOnlyChangesAtBreakpoints() {
        val reads = ThemeViewportReads(ThemeViewportReads.WIDTH_CLASS)
        val small = ThemeScriptViewport(599.9f, 200f, 1f, 1f)
        val medium = ThemeScriptViewport(600f, 200f, 1f, 1f)
        assertTrue(reads.unchanged(base, small))
        assertFalse(reads.unchanged(small, medium))
        assertFalse(reads.unchanged(medium, ThemeScriptViewport(840f, 200f, 1f, 1f)))
    }
}
