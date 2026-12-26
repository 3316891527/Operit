package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import com.ai.assistance.operit.core.workspace.files.WorkspaceSqliteHeader
import com.ai.assistance.operit.core.workspace.files.readWorkspaceSqliteHeader

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceSqliteFormatTest {
    @Test fun parsesHeaderEvenWhenBytesArriveOneAtATime() {
        val bytes = sqliteHeader(pageHigh = 16, pageLow = 0, version = 2) + byteArrayOf(7)
        val input = object : ByteArrayInputStream(bytes) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = super.read(buffer, offset, 1)
        }
        assertEquals(WorkspaceSqliteHeader(usesWal = true), readWorkspaceSqliteHeader(input))
        assertEquals(7, input.read())
    }

    @Test fun distinguishesLargePagesFromInvalidOrIncompleteHeaders() {
        assertEquals(WorkspaceSqliteHeader(usesWal = false), sqliteHeader(0, 1).inputStream().use(::readWorkspaceSqliteHeader))
        assertNull(sqliteHeader(0, 3).inputStream().use(::readWorkspaceSqliteHeader))
        assertNull(sqliteHeader(4, 0, 3).inputStream().use(::readWorkspaceSqliteHeader))
        assertNull(sqliteHeader(4, 0).copyOf(19).inputStream().use(::readWorkspaceSqliteHeader))
        assertNull("ordinary text without an extension".byteInputStream().use(::readWorkspaceSqliteHeader))
    }

    @Test fun withoutRowIdDetectionRecognizesSqlTokensAndSkipsQuotedText() {
        assertFalse(workspaceSqliteHasRowId("CREATE TABLE demo(a PRIMARY KEY) WITHOUT /* keep */ ROWID, STRICT"))
        assertTrue(workspaceSqliteHasRowId("CREATE TABLE demo(a TEXT DEFAULT 'WITHOUT ROWID') /* WITHOUT ROWID */"))
        val statement = "CREATE INDEX [order] ON t(\"from\") WHERE a = 'SELECT' -- WHERE"
        assertEquals(
            listOf(WorkspaceSqliteTokenKind.KEYWORD, WorkspaceSqliteTokenKind.KEYWORD, WorkspaceSqliteTokenKind.IDENTIFIER,
                WorkspaceSqliteTokenKind.KEYWORD, WorkspaceSqliteTokenKind.IDENTIFIER, WorkspaceSqliteTokenKind.KEYWORD,
                WorkspaceSqliteTokenKind.LITERAL, WorkspaceSqliteTokenKind.COMMENT),
            workspaceSqliteSyntax(statement).map { it.kind },
        )
    }

    @Test fun highlightsLongQuotedSqlWithoutRecursingPerCharacter() {
        val literal = "'${"x".repeat(16_000)}''WITHOUT ROWID'"
        val statement = "CREATE TABLE demo(a TEXT DEFAULT $literal) WITHOUT ROWID"
        val match = workspaceSqliteSyntax(statement).single { it.kind == WorkspaceSqliteTokenKind.LITERAL }
        assertEquals(literal, statement.substring(match.range))
        assertFalse(workspaceSqliteHasRowId(statement))
    }

    private fun sqliteHeader(pageHigh: Int, pageLow: Int, version: Int = 1): ByteArray =
        "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII) + byteArrayOf(pageHigh.toByte(), pageLow.toByte(), version.toByte(), version.toByte())
}