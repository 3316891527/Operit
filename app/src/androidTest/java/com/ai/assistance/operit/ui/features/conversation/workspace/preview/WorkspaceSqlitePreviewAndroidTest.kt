package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import com.ai.assistance.operit.core.workspace.files.WORKSPACE_SQLITE_MIME
import com.ai.assistance.operit.core.workspace.files.workspaceMimeTypeForFile

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.core.workspace.files.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.WorkspaceArchiveStore
import com.ai.assistance.operit.core.workspace.files.WorkspaceFileRoute
import com.ai.assistance.operit.core.workspace.files.workspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceLocation
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceSqlitePreviewAndroidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun readsCommittedWalPreservesSourceAndBrowsesSchemaAndLongCells() = runBlocking(Dispatchers.IO) {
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
                writer.execSQL("CREATE INDEX by_message ON $sqlTable(message COLLATE NOCASE DESC)")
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

                withWorkspaceSqliteReader(context, OpenFileInfo(source.path, "", 0L)) { reader ->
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
                    val index = entries.single { it.name == "by_message" }
                    assertEquals(WorkspaceSqliteKind.INDEX, index.kind)
                    assertEquals(WorkspaceSqliteIndexColumn("message", 1, true, "NOCASE"), reader.index(index).columns.single())
                    assertEquals(102L, reader.rowCount(item))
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

    @Test fun opensExtensionlessSparseLocalDatabaseWithoutCopyAndSortsAllColumnWindows() = runBlocking(Dispatchers.IO) {
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "sqlite-large-test-").toFile()
        try {
            val source = File(directory, "app_database")
            SQLiteDatabase.openOrCreateDatabase(source, null).use { writer ->
                writer.rawQuery("PRAGMA journal_mode=DELETE", null).use { assertTrue(it.moveToFirst()) }
                val fields = (1..20).joinToString { "c$it INTEGER" }
                writer.execSQL("CREATE TABLE wide(id INTEGER PRIMARY KEY, $fields)")
                writer.beginTransaction()
                try {
                    for (i in 1..103) writer.execSQL("INSERT INTO wide(id, c20) VALUES (?, ?)", arrayOf(i, i * 10))
                    writer.setTransactionSuccessful()
                } finally { writer.endTransaction() }
            }
            RandomAccessFile(source, "rw").use { it.setLength(2L * 1024 * 1024 * 1024 + 4096) }
            val mime = workspaceMimeTypeForFile(context, source.path, "android")
            assertEquals(WORKSPACE_SQLITE_MIME, mime)
            assertEquals(WorkspaceFileRoute.PREVIEW, workspaceFileRoute(source.path, mime))
            val originalLength = source.length()
            withWorkspaceSqliteReader(context, OpenFileInfo(source.path, "", 0L), onCopy = { fail("本地大库应原位打开") }) { reader ->
                val table = reader.objects().single { it.name == "wide" }
                val shape = reader.shape(table)
                assertEquals(21, reader.fieldCount(table))
                assertEquals(103L, reader.rowCount(table))
                val sort = WorkspaceSqliteSort(20, descending = true)
                val head = reader.page(shape, 0, 0, sort)
                val tail = reader.page(shape, 0, 16, sort, head.version)
                assertEquals("103", head.rows.first()[0].text)
                assertEquals("1030", tail.rows.first().last().text)
                assertEquals("1030", reader.cell(shape, 0, 20, 0, sort, head.version).text)
                assertTrue(head.hasNext)
                assertEquals(listOf("3", "2", "1"), reader.page(shape, 100, 0, sort).rows.map { it[0].text })
                assertEquals("1", reader.page(shape, 0, 0, WorkspaceSqliteSort(20, false)).rows.first()[0].text)
            }
            assertEquals(originalLength, source.length())
        } finally { directory.deleteRecursively() }
    }

    @Test fun archiveOpenStagesWalNextToItsExtensionlessMainFile() = runBlocking(Dispatchers.IO) {
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "sqlite-zip-test-").toFile()
        try {
            val source = File(directory, "app_database")
            val wal = File(directory, "app_database-wal")
            SQLiteDatabase.openOrCreateDatabase(source, null).use { writer ->
                assertTrue(writer.enableWriteAheadLogging())
                writer.rawQuery("PRAGMA wal_autocheckpoint=0", null).use { it.moveToFirst() }
                writer.execSQL("CREATE TABLE notes(id INTEGER PRIMARY KEY)")
                writer.execSQL("INSERT INTO notes VALUES (42)")
                val archive = File(directory, "backup.zip")
                ZipOutputStream(archive.outputStream()).use { zip ->
                    for (file in listOf(source, wal)) {
                        zip.putNextEntry(ZipEntry("payload/databases/${file.name}"))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
                val store = WorkspaceArchiveStore(context)
                val session = store.open(WorkspaceLocation(archive.path, "android"), "")
                var extracted: File? = null
                try {
                    val entry = session.entries.single { it.path == "payload/databases/app_database" }
                    val file = store.openEntry(session, entry, preparePreview = true)
                    extracted = file
                    assertTrue(File("${file.path}-wal").isFile)
                    assertEquals(WORKSPACE_SQLITE_MIME, workspaceMimeTypeForFile(context, file.path, "android"))
                    withWorkspaceSqliteReader(context, OpenFileInfo(file.path, "", 0L)) { reader ->
                        val notes = reader.objects().single { it.name == "notes" }
                        assertEquals("42", reader.page(reader.shape(notes), 0, 0).rows.single().single().text)
                    }
                } finally {
                    store.close(session)
                    extracted?.parentFile?.parentFile?.parentFile?.deleteRecursively()
                }
            }
        } finally { directory.deleteRecursively() }
    }

    private fun snapshots() = context.cacheDir.list().orEmpty().filter { it.startsWith("workspace-sqlite-") }.toSet()
}
