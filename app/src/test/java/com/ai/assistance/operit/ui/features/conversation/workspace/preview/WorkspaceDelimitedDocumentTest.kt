package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceDelimitedDocumentTest {
    @Test fun csvRecognizesBomEscapesMultilineFieldsAndEmptyTrailingCells() {
        val source = "\uFEFFtitle,body,tail\r\n\"here, there\",\"a\r\n\"\"quote\"\"\",\r\nplain,value"
        val document = WorkspaceDelimitedDocument.parse(source, ',') {}
        val page = document.page(0, 0, header = true) {}
        assertEquals(listOf("title", "body", "tail"), page.headers.map { it?.display(source, 256) })
        assertEquals(listOf("here, there", "a\r\n\"quote\"", ""), page.rows[0].map { it?.display(source, 256) })
        assertNull(page.rows[1][2])
        assertFalse(page.hasNext)
    }

    @Test fun tsvProjectsWideColumnsAndKeepsRowsAcrossPageBoundaries() {
        val count = WORKSPACE_GRID_COLUMNS + 1
        val source = buildString {
            appendLine((1..count).joinToString("\t") { "column$it" })
            repeat(102) { row -> appendLine((1..count).joinToString("\t") { "row$row,$it" }) }
        }
        val document = WorkspaceDelimitedDocument.parse(source, '\t') {}
        val first = document.page(0, WORKSPACE_GRID_COLUMNS, header = true) {}
        val second = document.page(1, WORKSPACE_GRID_COLUMNS, header = true) {}
        assertTrue(first.hasNext)
        assertEquals("column$count", second.headers.single()?.display(source, 256))
        assertEquals("row99,$count", first.rows.last().single()?.display(source, 256))
        assertEquals("row100,$count", second.rows.first().single()?.display(source, 256))
        assertEquals(2, second.rows.size)
        assertFalse(second.hasNext)
        assertEquals("column1", document.page(0, 0, header = false) {}.rows[0][0]?.display(source, 256))
    }

    @Test fun emptyInputAndNewlineAtEndDoNotCreatePhantomRows() {
        val empty = WorkspaceDelimitedDocument.parse("\uFEFF", ',') {}
        assertEquals(0, empty.recordCount)
        assertTrue(empty.page(0, 0, header = true) {}.rows.isEmpty())
        assertEquals(1, WorkspaceDelimitedDocument.parse("a,b\r\n", ',') {}.recordCount)
    }

    @Test fun malformedQuotedFieldReportsTheRecordEvenAfterAnEmbeddedNewline() {
        val exception = assertThrows(WorkspaceDelimitedSyntaxException::class.java) {
            WorkspaceDelimitedDocument.parse("title,body\nabc,\"first\nsecond\"\nbroken,\"unfinished", ',') {}
        }
        assertEquals(3, exception.record)
    }

    @Test fun truncatedTextDoesNotSplitSurrogatePairs() {
        val source = "a🚀z"
        val document = WorkspaceDelimitedDocument.parse(source, ',') {}
        val field = checkNotNull(document.page(0, 0, header = false) {}.rows[0][0])
        assertEquals("a…", field.display(source, 2))
    }
}
