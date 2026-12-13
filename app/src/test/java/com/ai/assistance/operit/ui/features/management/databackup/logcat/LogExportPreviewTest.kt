package com.ai.assistance.operit.ui.features.management.databackup.logcat

import org.junit.Assert.assertEquals
import org.junit.Test

class LogExportPreviewTest {
    @Test fun limitsDisplayWithoutModifyingExportLines() {
        val lines = List(81) { "line $it" }
        assertEquals(lines.take(80).joinToString("\n"), LogcatExportHelper.previewBody(lines))
        assertEquals(81, lines.size)
    }

    @Test fun includesSeparatorsInCharacterBudget() {
        val first = "a".repeat(11998)
        assertEquals("$first\nb", LogcatExportHelper.previewBody(listOf(first, "bcdef")))
        assertEquals("", LogcatExportHelper.previewBody(emptyList()))
    }
}
