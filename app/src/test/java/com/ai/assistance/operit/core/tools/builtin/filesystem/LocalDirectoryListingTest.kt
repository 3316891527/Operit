package com.ai.assistance.operit.core.tools.builtin.filesystem

import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalDirectoryListingTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun retainsNamesAndMetadataIncludingDanglingAndDirectoryLinks() {
        val dir = tmp.newFolder()
        File(dir, ".隐藏").writeText("甲乙")
        val folder = File(dir, "inner").also { assertTrue(it.mkdir()) }
        Files.createSymbolicLink(File(dir, "link").toPath(), folder.toPath())
        Files.createSymbolicLink(File(dir, "dangling").toPath(), File(dir, "missing").toPath())
        val rows = readLocalDirectory(dir) {}.associateBy { it.name }
        assertEquals(setOf(".隐藏", "inner", "link", "dangling"), rows.keys)
        val fmt = SimpleDateFormat("MMM dd HH:mm", Locale.US)
        for ((name, entry) in rows) {
            val file = File(dir, name)
            assertEquals(file.length(), entry.size)
            assertEquals(file.isDirectory, entry.isDirectory)
            assertEquals(fmt.format(Date(file.lastModified())), entry.lastModified)
        }
    }

    @Test fun permissionLabelsAreSharedForEachOfTheEightCombinations() {
        for (bits in 0..7) {
            val file = object : File("entry") {
                override fun canRead() = bits and 4 != 0
                override fun canWrite() = bits and 2 != 0
                override fun canExecute() = bits and 1 != 0
            }
            val r = if (file.canRead()) 'r' else '-'
            val w = if (file.canWrite()) 'w' else '-'
            val x = if (file.canExecute()) 'x' else '-'
            val permissions = localFilePermissions(file)
            assertEquals("$r$w$x$r-$x$r-$x", permissions)
            assertSame(permissions, localFilePermissions(file))
        }
    }

    @Test fun cancellationStopsEnumerationAndTheDirectoryCanBeReadAgain() {
        val dir = tmp.newFolder()
        assertTrue(readLocalDirectory(dir) {}.isEmpty())
        repeat(16) { File(dir, "entry$it").createNewFile() }
        var visited = 0
        assertThrows(CancellationException::class.java) {
            readLocalDirectory(dir) { if (++visited == 4) throw CancellationException() }
        }
        assertEquals(4, visited)
        assertEquals(16, readLocalDirectory(dir) {}.size)
    }
}
