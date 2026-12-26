package com.ai.assistance.operit.core.files.sandbox

import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SandboxOutputTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun recognizesTheLocalSchemeBeforeValidation() {
        for (url in listOf("sandbox:", " SANDBOX://remote/name", "<sandbox:/mnt/data/report.html>", "sandbox:%zz")) {
            assertTrue(url, isSandboxLink(url))
        }
        for (url in listOf("https://host/sandbox:/mnt/data/a", "file:///mnt/data/a", "linux:/mnt/data/a", "#test", "sandboxed:a")) {
            assertFalse(url, isSandboxLink(url))
        }
    }

    @Test
    fun decodesExactlyOnceAndPreservesLiteralPlus() {
        assertEquals("报告 +1.csv", SandboxOutput.parse("<SANDBOX:/mnt/data/报告%20+1.csv>").name)
        assertEquals("a b.html", SandboxOutput.parse("sandbox:/mnt/data/a b.html").name)
        assertEquals("%2F.txt", SandboxOutput.parse("sandbox:/mnt/data/%252F.txt").name)
        assertEquals("a?#.md", SandboxOutput.parse("sandbox:/mnt/data/a%3F%23.md").name)
    }

    @Test
    fun rejectsUnsafeOrAmbiguousAddresses() {
        for (suffix in listOf("", "%20", ".", "%2Ehidden", "x/y", "../outside", "%2e%2e%2fout", "x%5cy", "a%00", "a%7F",
            "foo?", "foo#", "foo?x=1", "bad%", "%FF", "x\n", "a".repeat(256))) {
            assertThrows(suffix, InvalidSandboxAddress::class.java) { SandboxOutput.parse("sandbox:/mnt/data/$suffix") }
        }
        for (url in listOf("sandbox://host/mnt/data/a", "sandbox:///mnt/data/a", "sandbox:/mnt/DATA/a", "file:/mnt/data/a")) {
            assertThrows(url, InvalidSandboxAddress::class.java) { SandboxOutput.parse(url) }
        }
    }

    @Test
    fun missingDirectoriesAndLinksDoNotExposeHostPaths() {
        val out = temp.newFolder("mnt", "data")
        val output = SandboxOutput.parse("sandbox:/mnt/data/report.html")
        fun reject() {
            val error = assertThrows(UnreadableSandboxOutput::class.java) { output.open(temp.root).close() }
            assertFalse(error.message.orEmpty().contains(temp.root.path))
            assertNull(error.cause)
        }
        reject()
        val target = out.resolve(output.name)
        assertTrue(target.mkdir())
        reject()
        assertTrue(target.delete())
        Files.createSymbolicLink(target.toPath(), temp.newFile("outside").toPath())
        reject()
        val mount = temp.root.resolve("mnt")
        val moved = temp.root.resolve("moved")
        assertTrue(mount.renameTo(moved))
        Files.createSymbolicLink(mount.toPath(), moved.toPath())
        val actual = moved.resolve("data/report.html")
        assertTrue(actual.delete())
        actual.writeText("no")
        reject()
    }

    @Test
    fun snapshotIsSeparateAndDeletedAfterUse() = runBlocking {
        val original = temp.newFolder("mnt", "data").resolve("报告 +1.csv")
        val cache = temp.newFolder("cache")
        val output = SandboxOutput.parse("sandbox:/mnt/data/报告%20+1.csv")
        original.writeText("a,b\n1,2")
        output.withSnapshot(temp.root, cache) { file ->
            assertEquals(original.name, file.name)
            val folder = checkNotNull(file.parentFile)
            assertEquals(cache, folder.parentFile)
            original.writeText("changed")
            assertEquals("a,b\n1,2", file.readText())
            folder.resolve("converted.html").writeText("copy")
        }
        assertEquals("changed", original.readText())
        assertEquals(0, cache.list()!!.size)
    }

    @Test
    fun cancellationClosesTheSnapshotAndKeepsTheOriginal() {
        val source = temp.newFolder("mnt", "data").resolve("a.pdf").apply { writeText("pdf") }
        val cache = temp.newFolder("cache")
        assertThrows(CancellationException::class.java) {
            runBlocking {
                SandboxOutput.parse("sandbox:/mnt/data/a.pdf").withSnapshot(temp.root, cache) {
                    throw CancellationException()
                }
            }
        }
        assertTrue(source.isFile)
        assertEquals(0, cache.list()!!.size)
    }
}
