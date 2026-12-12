package com.ai.assistance.operit.ui.features.conversation.workspace.text

import android.system.ErrnoException
import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenException
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenReason
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceTextAccessAndroidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var directory: File

    @Before
    fun setUp() {
        directory = File(context.cacheDir, "workspace-text-${UUID.randomUUID()}")
        assertTrue(directory.mkdir())
    }

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    @Test
    fun publicAndroidReadPreservesEmptyAndUnicodeFiles() = runBlocking {
        val file = File(directory, "正文.txt")
        for (text in listOf("", "\n中文😀\r\n尾部 \t\n\n")) {
            file.writeText(text)
            assertEquals(text, readWorkspaceTextFile(context, file.path, "android"))
        }
    }

    @Test
    fun fileRemovedAfterListingReturnsMissing() {
        val file = File(directory, "deleted.txt")
        file.writeText("source")
        assertTrue(file.delete())
        assertReason(WorkspaceFileOpenReason.MISSING) { readLocalWorkspaceTextFile(file.path) }
    }

    @Test
    fun directoryFailsButLargeTextOpens() {
        assertReason(WorkspaceFileOpenReason.DIRECTORY) { readLocalWorkspaceTextFile(directory.path) }
        val file = File(directory, "large.txt")
        file.bufferedWriter().use { writer ->
            val block = "a".repeat(65536)
            repeat(161) { writer.write(block) }
            writer.write("中文结尾")
        }
        assertTrue(readLocalWorkspaceTextFile(file.path).endsWith("中文结尾"))
    }

    @Test
    fun repeatedReadsReleaseTheOriginalNativeDescriptor() {
        val file = File(directory, "closed.txt")
        file.writeText("source")
        repeat(64) { assertEquals("source", readLocalWorkspaceTextFile(file.path)) }
        val leaked = File("/proc/self/fd").listFiles().orEmpty().filter { descriptor ->
            try {
                Os.readlink(descriptor.path) == file.canonicalPath
            } catch (_: ErrnoException) {
                false
            }
        }
        assertTrue("文件描述符未释放: $leaked", leaked.isEmpty())
    }

    private fun assertReason(expected: WorkspaceFileOpenReason, operation: () -> Unit) {
        try {
            operation()
            fail("应该返回 $expected")
        } catch (failure: WorkspaceFileOpenException) {
            assertEquals(expected, failure.reason)
        }
    }
}
