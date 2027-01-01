package com.ai.assistance.operit.services.floating

import com.ai.assistance.operit.core.navigation.FloatingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingToastHostTest {
    private val events = mutableListOf<String>()
    private val host = FloatingToastHost {
        events.add("登记")
        val release: () -> Unit = { events.add("注销") }
        release
    }

    @Test
    fun compactModesNeverTakeOverEvenWithPreviousWindowBounds() {
        for (mode in listOf(FloatingMode.BALL, FloatingMode.VOICE_BALL, FloatingMode.RESULT_DISPLAY)) {
            host.update(mode, true, 720, 960, 180)
            host.update(mode, true, 180, 180, 180)
        }
        host.clear()
        assertTrue(events.isEmpty())
    }

    @Test
    fun expansionWaitsForLayoutAndCollapseReleasesBeforeResize() {
        host.update(FloatingMode.WINDOW, true, 0, 0, 144)
        host.update(FloatingMode.WINDOW, true, 144, 144, 144)
        host.update(FloatingMode.WINDOW, true, 540, 144, 144)
        host.update(FloatingMode.WINDOW, true, 144, 820, 144)
        assertTrue(events.isEmpty())
        host.update(FloatingMode.WINDOW, true, 540, 820, 144)
        host.update(FloatingMode.WINDOW, true, 560, 860, 144)
        assertEquals(listOf("登记"), events)
        host.update(FloatingMode.BALL, true, 560, 860, 144)
        assertEquals(listOf("登记", "注销"), events)
        host.update(FloatingMode.BALL, true, 144, 144, 144)
        host.update(FloatingMode.FULLSCREEN, true, 144, 144, 144)
        assertEquals(2, events.size)
        host.update(FloatingMode.FULLSCREEN, true, 1080, 2400, 144)
        assertEquals(listOf("登记", "注销", "登记"), events)
    }

    @Test
    fun hideRestoreAndDestroyKeepOneRegistration() {
        host.update(FloatingMode.SCREEN_OCR, false, 1080, 2400, 180)
        assertTrue(events.isEmpty())
        host.update(FloatingMode.SCREEN_OCR, true, 1080, 2400, 180)
        host.update(FloatingMode.FULLSCREEN, true, 1080, 2400, 180)
        host.update(FloatingMode.WINDOW, true, 720, 960, 180)
        assertEquals(listOf("登记"), events)
        repeat(2) { host.update(FloatingMode.WINDOW, false, 720, 960, 180) }
        repeat(2) { host.update(FloatingMode.WINDOW, true, 720, 960, 180) }
        repeat(2) { host.clear() }
        assertEquals(listOf("登记", "注销", "登记", "注销"), events)
    }
}
