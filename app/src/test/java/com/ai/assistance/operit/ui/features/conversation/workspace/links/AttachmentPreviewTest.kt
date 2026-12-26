package com.ai.assistance.operit.ui.features.conversation.workspace.links

import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentPreviewTest {
    @Test
    fun documentsAndSourceHaveDifferentReadOnlyViews() {
        assertEquals(AttachmentPreview.HTML, attachmentPreview("报告.HTM", "text/html"))
        assertEquals(AttachmentPreview.TABLE, attachmentPreview("table.csv", "text/csv"))
        assertEquals(AttachmentPreview.TABLE, attachmentPreview("table.tsv", "text/tab-separated-values"))
        assertEquals(AttachmentPreview.TEXT, attachmentPreview("note.md", "text/plain"))
        assertEquals(AttachmentPreview.TEXT, attachmentPreview("data.json", "application/json"))
        assertEquals(AttachmentPreview.TEXT, attachmentPreview("script.js", "application/javascript"))
        assertEquals(AttachmentPreview.DOCUMENT, attachmentPreview("a.doc", "application/msword"))
        assertEquals(AttachmentPreview.DOCUMENT, attachmentPreview("a.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
    }

    @Test
    fun binaryFilesAndArchivesNeverUseTheSystemRoute() {
        assertEquals(AttachmentPreview.BINARY, attachmentPreview("a.pdf", "application/pdf"))
        assertEquals(AttachmentPreview.BINARY, attachmentPreview("a.db", "application/vnd.sqlite3"))
        assertEquals(AttachmentPreview.BINARY, attachmentPreview("a.ttf", "font/ttf"))
        assertEquals(AttachmentPreview.IMAGE, attachmentPreview("a.png", "image/png"))
        assertEquals(AttachmentPreview.AUDIO, attachmentPreview("a.wav", "audio/wav"))
        assertEquals(AttachmentPreview.VIDEO, attachmentPreview("a.mp4", "video/mp4"))
        assertEquals(AttachmentPreview.ARCHIVE, attachmentPreview("results.zip", "application/zip"))
        assertEquals(AttachmentPreview.ARCHIVE, attachmentPreview("results.tar.gz", "application/gzip"))
        assertEquals(AttachmentPreview.UNSUPPORTED, attachmentPreview("data.zzzzunknown", "application/octet-stream"))
    }
}
