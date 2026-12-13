package com.ai.assistance.operit.ui.features.management.settings.model

import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelWorkspaceSelectionTest {
    @Test fun openingSelectsActiveConfigurationInsteadOfFirst() {
        assertEquals("active", resolveWorkspaceConfig(listOf("first", "active"), null, "active", "first"))
    }
    @Test fun refreshDoesNotReplaceAnExplicitEditingSelection() {
        assertEquals("editing", resolveWorkspaceConfig(listOf("active", "editing"), "editing", "active", null))
    }
    @Test fun switchingGroupsRestoresItsRememberedConfiguration() {
        assertEquals("remembered", resolveWorkspaceConfig(listOf("first", "remembered"), null, "other-group", "remembered"))
    }
    @Test fun deletedSelectionsDoNotEscapeTheCurrentGroup() {
        assertEquals("first", resolveWorkspaceConfig(listOf("first"), "deleted", "other-group", "deleted"))
    }
    @Test fun emptyGroupHasNoSelection() {
        assertEquals("", resolveWorkspaceConfig(emptyList(), "previous", "active", "remembered"))
    }

    @Test fun sortedCandidatesUseOriginalIndexAndDoNotExposeOtherGroups() {
        val first = ModelConfigSummary("a", "First", "one", "a, b", modelOrder = listOf("b", "a"))
        val second = ModelConfigSummary("b", "Second", "one", "b")
        val hidden = ModelConfigSummary("c", "Hidden", "two", "b")
        val selection = ModelConfigSelection(listOf(first, second, hidden), selectedGroupId = "one")
        val binding = FunctionConfigMapping(configId = "c", modelId = "b")
        assertEquals(listOf("b", "a", "b"), selection.workspaceCandidates("").map { it.model })
        assertEquals(listOf("a" to 1, "b" to 0), selection.workspaceCandidates("b").map { it.config.id to it.index })
        assertEquals(null, selection.visibleBinding(binding))
        assertEquals(hidden, selection.copy(selectedGroupId = "two").visibleBinding(binding))
        assertEquals(emptyList<WorkspaceCandidate>(), selection.workspaceCandidates("Hidden"))
    }
}
