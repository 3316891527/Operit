package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceSqlitePreviewAndroidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun snapshotReadsCommittedWalPreservesSourceAndBrowsesSchemaAndLongCells() = runBlocking(Dispatchers.IO) {
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "sqlite-preview-test-").toFile()
        try {
            val source = File(directory, "chat.db")
            val wal = File(directory, "chat.db-wal")
            val table = "chat ' \"log"
            val sqlTable = "\"chat ' \"\"log\""
            SQLiteDatabase.openOrCreateDatabase(source, null).use { writer ->
                assertTrue(writer.enableWriteAheadLogging())
                writer.rawQuery("PRAGMA wal_autocheckpoint=0", null).use { it.moveToFirst() }
                writer.execSQL("CREATE TABLE $sqlTable (id INTEGER PRIMARY KEY, message TEXT NOT NULL, payload BLOB, optional TEXT)")
                writer.execSQL("CREATE INDEX by_message ON $sqlTable(message)")
                writer.execSQL("CREATE VIEW recent AS SELECT id, message FROM $sqlTable WHERE id > 100")
                writer.execSQL("CREATE TRIGGER after_message AFTER INSERT ON $sqlTable BEGIN SELECT 1; END")
                writer.beginTransaction()
                try {
                    repeat(102) { index ->
                        writer.execSQL("INSERT INTO $sqlTable (id, message) VALUES (?, ?)", arrayOf(index + 1, "记录 ${index + 1}"))
                    }
                    val full = "🚀".repeat(WORKSPACE_CELL_DETAIL_LIMIT) + "末尾"
                    writer.execSQL("UPDATE $sqlTable SET message = ?, payload = zeroblob(3000000) WHERE id = 102", arrayOf(full))
                    writer.setTransactionSuccessful()
                } finally {
                    writer.endTransaction()
                }
                assertTrue(wal.length() > 32L)
                val original = source.readBytes()
                val originalWal = wal.readBytes()
                val snapshotsBefore = snapshots()

                withWorkspaceSqliteSnapshot(context, OpenFileInfo(source.path, "", 0L)) { reader ->
                    val entries = reader.objects()
                    val item = entries.single { it.name == table }
                    assertEquals(WorkspaceSqliteKind.TABLE, item.kind)
                    assertEquals(1, reader.definition(item).fields.first().primaryKeyPosition)
                    val shape = reader.shape(item)
                    assertTrue(reader.page(shape, 0, 0).hasNext)
                    val last = reader.page(shape, WORKSPACE_SQLITE_PAGE_SIZE.toLong(), 0)
                    assertFalse(last.hasNext)
                    assertEquals(listOf("101", "102"), last.rows.map { it.first().text })
                    assertNull(last.rows.last()[3].text)
                    assertEquals(3_000_000L, last.rows.last()[2].blobBytes)
                    assertEquals("🚀".repeat(WORKSPACE_GRID_TEXT_LIMIT), last.rows.last()[1].text)
                    val firstChunk = reader.cell(shape, 101, 1, 0)
                    assertTrue(firstChunk.hasMore)
                    assertEquals("🚀".repeat(WORKSPACE_CELL_DETAIL_LIMIT), firstChunk.text)
                    assertEquals("末尾", reader.cell(shape, 101, 1, WORKSPACE_CELL_DETAIL_LIMIT.toLong()).text)
                    val view = entries.single { it.name == "recent" }
                    assertEquals(WorkspaceSqliteKind.VIEW, view.kind)
                    assertEquals(2, reader.page(reader.shape(view), 0, 0).rows.size)
                    assertEquals(WorkspaceSqliteKind.INDEX, entries.single { it.name == "by_message" }.kind)
                    val trigger = entries.single { it.name == "after_message" }
                    assertEquals(WorkspaceSqliteKind.TRIGGER, trigger.kind)
                    assertTrue(reader.definition(trigger).sql.orEmpty().contains("AFTER INSERT"))
                }
                assertArrayEquals(original, source.readBytes())
                assertArrayEquals(originalWal, wal.readBytes())
                assertEquals(snapshotsBefore, snapshots())
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun snapshots() = context.cacheDir.list().orEmpty().filter { it.startsWith("workspace-sqlite-") }.toSet()
}
