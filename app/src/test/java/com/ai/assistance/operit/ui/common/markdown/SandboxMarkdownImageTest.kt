package com.ai.assistance.operit.ui.common.markdown

import com.ai.assistance.operit.util.markdown.resolveMarkdownResource
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SandboxMarkdownImageTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun encodedNameReadsOnlyTheTerminalOutputAndKeepsPngBytes() {
        val output = temp.newFolder("mnt", "data")
        val bytes = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
        output.resolve("设计 图+1.PNG").writeBytes(bytes)
        val address = "sandbox:/mnt/data/设计%20图+1.PNG"
        val image = requireNotNull(sandboxImageOrNull(resolveMarkdownResource(address, "/sdcard/doc.md")))
        assertEquals("image/png", image.mime)
        assertEquals("png", image.extension)
        assertArrayEquals(bytes, image.open(temp.root).use { it.readBytes() })
    }

    @Test
    fun remoteAndWorkspaceImagesStayWithTheirExistingLoader() {
        assertNull(sandboxImageOrNull("https://example.org/preview.png?q=1"))
        val resource = resolveMarkdownResource("./assets/p.png", "/sdcard/notes/readme.md")
        assertEquals("file:///sdcard/notes/assets/p.png", resource)
        assertNull(sandboxImageOrNull(resource))
        assertNull(sandboxImageOrNull("content://media/1"))
    }

    @Test
    fun rejectsMissingOutputsOtherHostsAndNonImagesWithoutDisclosingHostPaths() {
        val output = temp.newFolder("mnt", "data")
        output.resolve("note.txt").writeText("note")
        output.resolve("local.png").writeText("image")
        temp.root.resolve("other.png").writeText("outside")
        for (address in listOf(
            "sandbox:/mnt/data/missing.png", "sandbox:/mnt/data/note.txt", "sandbox://remote/mnt/data/local.png",
            "sandbox:/mnt/data/../../other.png", "sandbox:/mnt/data/%2e%2e%2f%2e%2e%2fother.png",
            "sandbox:/mnt/data/local.png?x=1", "sandbox:/mnt/data/local.png#fragment", "sandbox:/mnt/data/local%00.png",
            "sandbox:/mnt/data/%5cother.png", "sandbox:/other.png", "sandbox:/mnt/data/%zz.png",
        )) {
            val error = assertThrows(IOException::class.java) {
                SandboxMarkdownImage(address).open(temp.root).close()
            }
            assertFalse(error.message.orEmpty().contains(temp.root.path))
        }
    }

    @Test
    fun rejectsLinkedFilesAndLinkedOutputDirectories() {
        val output = temp.newFolder("mnt", "data")
        val outside = temp.newFile("other.png")
        val link = output.resolve("preview.png").toPath()
        Files.createSymbolicLink(link, outside.toPath())
        assertThrows(IOException::class.java) {
            SandboxMarkdownImage("sandbox:/mnt/data/preview.png").open(temp.root).close()
        }
        Files.delete(link)
        Files.delete(output.toPath())
        val external = temp.newFolder("external")
        external.resolve("other.png").writeText("outside")
        Files.createSymbolicLink(output.toPath(), external.toPath())
        assertThrows(IOException::class.java) {
            SandboxMarkdownImage("sandbox:/mnt/data/other.png").open(temp.root).close()
        }
    }
}
