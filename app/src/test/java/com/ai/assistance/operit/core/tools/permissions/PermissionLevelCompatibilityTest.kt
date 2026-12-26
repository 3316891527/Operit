package com.ai.assistance.operit.core.tools.permissions

import org.junit.Assert.assertEquals
import org.junit.Test

class PermissionLevelCompatibilityTest {
    @Test fun `persisted modes have the same meaning after package move`() {
        PermissionLevel.entries.forEach { assertEquals(it, PermissionLevel.fromString(it.name)) }
        for (value in listOf(null, "CAUTION", "unknown")) {
            assertEquals(PermissionLevel.ASK, PermissionLevel.fromString(value))
        }
    }
}
