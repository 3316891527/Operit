package com.ai.assistance.operit.data.backup

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupArchiveTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun distinguishesRestoreFormatsFromReadingFormats() {
        assertEquals(ArchiveKind.DATABASE, archiveKind("room_db_backup_20260101.zip"))
        assertEquals(ArchiveKind.DATABASE, archiveKind("room_db_manual_backup_20260101.zip"))
        assertEquals(ArchiveKind.SNAPSHOT, archiveKind("operit_raw_snapshot_20260101.zip"))
        for (extension in listOf("json", "zip", "txt", "html", "csv", "md")) {
            assertEquals(ArchiveKind.CHAT, archiveKind("chat_export_day.$extension"))
        }
        assertNull(archiveKind("operit_raw_snapshot_20260101.zip.part"))
        assertNull(archiveKind("room_db_backup_20260101.json"))
        assertNull(archiveKind("other.zip"))
    }

    @Test fun sameNameInLegacyAndCurrentDirectoriesIsNotTheSameVersion() {
        val name = "operit_raw_snapshot_day.zip"
        val old = temp.newFile(name).apply { writeText("a") }
        val current = temp.newFolder("raw_snapshot")
        val recent = current.resolve(name).apply { writeText("b") }
        old.setLastModified(recent.lastModified() - 10000)
        temp.newFolder("chat_backup_dir.zip")
        val index = scanArchiveDirectories(listOf(temp.root, current, current))
        assertFalse(index.incomplete)
        assertEquals(listOf(recent, old), index.files.map { it.file })
        val key = index.files.last().key
        assertEquals(recent, selectedSnapshot(index.files, null)?.file)
        assertEquals(old, selectedSnapshot(index.files.reversed(), key)?.file)
        old.appendText("changed")
        assertFalse(index.files.last().isCurrent())
        assertNull(selectedSnapshot(scanArchiveDirectories(listOf(temp.root, current)).files, key))
    }

    @Test fun missingDirectoryDoesNotHideReadableFiles() {
        temp.newFile("memory_backup_today.json")
        val index = scanArchiveDirectories(listOf(temp.root, temp.root.resolve("absent")))
        assertTrue(index.incomplete)
        assertEquals(ArchiveKind.MEMORY, index.files.single().kind)
        assertFalse(index.files.single().isCurrent())
    }
}
