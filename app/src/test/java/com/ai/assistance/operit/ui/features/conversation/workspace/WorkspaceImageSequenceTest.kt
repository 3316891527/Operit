package com.ai.assistance.operit.ui.features.conversation.workspace

import com.ai.assistance.operit.core.workspace.files.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceImageSequenceTest {
    private val directory = WorkspaceLocation("/work/media", "linux")
    private fun entry(name: String, folder: Boolean = false) = DirectoryEntry(name, folder, 1, "", "")
    private val entries = listOf(entry("c.PNG"), entry("nested.png", true), entry("b.svg"), entry("notes.md"),
        entry("a.jpg"), entry("../hidden.jpg"))
    private val file = OpenFileInfo("/work/media/b.svg", "", 1, mimeType = "image/svg+xml", environment = "linux")

    @Test fun useVisibleOrderSkipNonImagesAndKeepSourceEnvironment() {
        val group = visibleImageSiblings(directory, entries, file)
        assertEquals(listOf("c.PNG", "b.svg", "a.jpg"), group.map { it.name })
        assertEquals(group.reversed(), visibleImageSiblings(directory, entries.reversed(), file))
        assertTrue(group.all { it.environment == "linux" && it.content.isEmpty() && it.imageSiblings.isEmpty() })
    }

    @Test fun neverBorrowImagesFromAnotherDirectoryOrEnvironment() {
        assertTrue(visibleImageSiblings(directory.copy(environment = "android"), entries, file).isEmpty())
        assertTrue(visibleImageSiblings(directory.copy(path = "/elsewhere"), entries, file).isEmpty())
        assertTrue(visibleImageSiblings(directory, entries.filter { it.name != file.name }, file).isEmpty())
        assertTrue(visibleImageSiblings(directory, entries, file.copy(mimeType = "text/plain")).isEmpty())
    }
}
