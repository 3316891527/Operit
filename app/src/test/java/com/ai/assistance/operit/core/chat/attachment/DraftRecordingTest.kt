package com.ai.assistance.operit.core.chat.attachment

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DraftRecordingTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun recordingIsOrdinaryAudioAndOnlyTheOwnerCanDiscardIt() {
        val file = folder.newFile("recording-1.wav")
        val recording = DraftRecording(file, 1200, listOf(0f, .8f))
        val item = recording.asAttachment()
        val imported = AttachmentInfo(file.absolutePath, file.name, "audio/wav", file.length())
        assertEquals(imported, item)
        assertNull(imported.recording)
        assertTrue(item.content.isEmpty())
        assertSame(recording, item.renamed("recording-2.wav").recording)
        recording.discard()
        assertFalse(file.exists())
        file.createNewFile()
        recording.discard()
        assertTrue(file.isFile)
    }

    @Test fun aSendSnapshotSurvivesLateDraftRemoval() {
        val file = folder.newFile()
        val item = DraftRecording(file, 1000, listOf(0f)).asAttachment()
        item.recording!!.retainForMessage()
        item.recording!!.discard()
        assertTrue(file.isFile)
    }
}
