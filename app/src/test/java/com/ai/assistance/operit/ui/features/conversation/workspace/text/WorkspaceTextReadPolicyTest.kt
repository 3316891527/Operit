package com.ai.assistance.operit.ui.features.conversation.workspace.text
import org.junit.Assert.*
import org.junit.Test

class WorkspaceTextReadPolicyTest {
    @Test fun budgetFollowsHeapRatherThanTenMiB() {
        val heap = 256L * 1024 * 1024
        assertTrue(workspaceTextBudget(heap) > 10 * 1024 * 1024)
        assertTrue(workspaceTextBudget(heap, true) > 10 * 1024 * 1024)
        assertTrue(workspaceTextBudget(heap) > workspaceTextBudget(heap / 2))
    }
    @Test fun budgetNeverOverflowsProbeByte() {
        assertEquals(0, workspaceTextBudget(-1))
        assertEquals(Int.MAX_VALUE - 1, workspaceTextBudget(Long.MAX_VALUE))
    }
}
