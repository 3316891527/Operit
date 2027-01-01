package com.ai.assistance.operit.ui.common.displays

import org.junit.Assert.assertSame
import org.junit.Test

class FrameWindowStackTest {
    @Test fun nestedAndRepeatedRegistrationsRestoreTheCorrectWindow() {
        val root = Any()
        val studio = Any()
        val sheet = Any()
        val windows = FrameWindowStack(root)
        assertSame(root, windows.current)
        val closeStudio = windows.register(studio)
        val closeSheet = windows.register(sheet)
        val closeSecondStudio = windows.register(studio)
        assertSame(studio, windows.current)
        closeSecondStudio()
        assertSame(sheet, windows.current)
        closeSheet()
        assertSame(studio, windows.current)
        closeStudio()
        assertSame(root, windows.current)
    }

    @Test fun disposingEarlierRegistrationDoesNotPopALaterWindow() {
        val root = Any()
        val windows = FrameWindowStack(root)
        val child = Any()
        val closeFirst = windows.register(Any())
        val closeChild = windows.register(child)
        closeFirst()
        closeFirst()
        assertSame(child, windows.current)
        closeChild()
        assertSame(root, windows.current)
    }
}
