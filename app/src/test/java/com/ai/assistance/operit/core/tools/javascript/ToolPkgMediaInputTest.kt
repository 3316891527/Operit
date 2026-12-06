package com.ai.assistance.operit.core.tools.javascript

import java.io.RandomAccessFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ToolPkgMediaInputTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun base64AcceptsRawAndDataUrlWithExplicitMimePriority() {
        val image = ToolPkgMediaInput.fromBase64(ToolPkgMediaKind.IMAGE, "YX\nNk", "")
        assertArrayEquals("asd".toByteArray(), image.bytes)
        assertNull(image.mimeType)

        val url = "data:audio/ogg;charset=utf-8;base64,YQ=="
        val inferred = ToolPkgMediaInput.fromBase64(ToolPkgMediaKind.AUDIO, url, " ")
        val explicit = ToolPkgMediaInput.fromBase64(ToolPkgMediaKind.AUDIO, url, " audio/mpeg ")
        assertArrayEquals(byteArrayOf(97), inferred.bytes)
        assertEquals("audio/ogg", inferred.mimeType)
        assertEquals("audio/mpeg", explicit.mimeType)
    }

    @Test
    fun audioAndVideoRequireMatchingMime() {
        assertThrows(IllegalArgumentException::class.java) {
            ToolPkgMediaInput.fromBase64(ToolPkgMediaKind.AUDIO, "YQ==", "")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ToolPkgMediaInput.fromBase64(ToolPkgMediaKind.VIDEO, "data:video/mp4;base64,YQ==", "audio/mpeg")
        }
        assertEquals("video/mp4", ToolPkgMediaInput.fromBase64(ToolPkgMediaKind.VIDEO, "YQ==", "video/mp4").mimeType)
    }

    @Test
    fun invalidAndOversizedBase64IsRejected() {
        for (input in listOf(" ", "data:image/png;base64", "data:image/png;base64,", "Y?Q=")) {
            assertThrows(input, IllegalArgumentException::class.java) {
                ToolPkgMediaInput.fromBase64(ToolPkgMediaKind.IMAGE, input, "")
            }
        }
        val oversized = "A".repeat((ToolPkgMediaInput.MAX_BYTES / 3 + 2) * 4)
        val error = assertThrows(IllegalArgumentException::class.java) {
            ToolPkgMediaInput.fromBase64(ToolPkgMediaKind.IMAGE, oversized, "")
        }
        assertTrue(error.message.orEmpty().contains("20 MiB"))
    }

    @Test
    fun pathMimeUsesUpstreamExtensions() {
        assertEquals("audio/mp4", ToolPkgMediaInput.mimeForPath(ToolPkgMediaKind.AUDIO, "clip.M4A"))
        assertEquals("video/x-matroska", ToolPkgMediaInput.mimeForPath(ToolPkgMediaKind.VIDEO, "clip.mkv"))
        assertNull(ToolPkgMediaInput.mimeForPath(ToolPkgMediaKind.IMAGE, "capture"))
        assertThrows(IllegalArgumentException::class.java) {
            ToolPkgMediaInput.mimeForPath(ToolPkgMediaKind.VIDEO, "clip.wav")
        }
    }

    @Test
    fun pathRejectsInputsOutsideAndroidFileRoots() {
        for (path in listOf("../capture.png", "/storage/emulated/01/capture.png", "/sdcard/../capture.png",
            "node://phone/sdcard/capture.png", "content://media/123")) {
            assertThrows(path, IllegalArgumentException::class.java) {
                ToolPkgMediaInput.fromPath(ToolPkgMediaKind.IMAGE, path)
            }
        }
    }

    @Test
    fun boundedReadChecksFileTypeAndByteLimit() {
        val file = temporaryFolder.newFile("capture.png")
        assertThrows(IllegalArgumentException::class.java) { ToolPkgMediaInput.readBoundedFile(file) }
        assertThrows(IllegalArgumentException::class.java) { ToolPkgMediaInput.readBoundedFile(temporaryFolder.root) }
        file.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), ToolPkgMediaInput.readBoundedFile(file))
        RandomAccessFile(file, "rw").use { it.setLength(ToolPkgMediaInput.MAX_BYTES.toLong()) }
        assertEquals(ToolPkgMediaInput.MAX_BYTES, ToolPkgMediaInput.readBoundedFile(file).size)
        RandomAccessFile(file, "rw").use { it.setLength(ToolPkgMediaInput.MAX_BYTES + 1L) }
        assertThrows(IllegalArgumentException::class.java) { ToolPkgMediaInput.readBoundedFile(file) }
    }
}
