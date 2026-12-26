package com.ai.assistance.operit.core.workspace.changes

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TerminalBindingMonitorTest {
    @Test fun `recording only follows an active bound monitor`() = runBlocking {
        val location = ChangeLocation("/demo", "android", "android")
        val owner = TerminalChangeOrigin("chat", "terminal", "id")
        var available = false
        var checked: WorkspaceRecordingScope? = null
        val monitor = object : TerminalBindingMonitor {
            override fun bindingIdentity(recording: WorkspaceRecordingScope): Any? =
                if (recording.matches("chat", location)) this else null

            override suspend fun reconcile(recording: WorkspaceRecordingScope, identity: Any?) {
                if (identity === this) checked = recording
            }
        }
        val journal = TerminalFileJournal { monitor.takeIf { available } }
        try {
            assertNull(journal.begin(owner, location.path, location.environment))
            available = true
            assertNull(journal.begin(owner, "/other", "android"))
            val task = checkNotNull(journal.begin(owner, location.path, location.environment))
            assertEquals(owner, journal.origin("chat", location))
            journal.finish(task).join()
            assertEquals(task.workspace, checked)
            assertNull(journal.origin("chat", location))
        } finally {
            journal.close()
        }
    }
}
