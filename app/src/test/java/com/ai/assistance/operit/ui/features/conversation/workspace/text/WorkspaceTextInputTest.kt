package com.ai.assistance.operit.ui.features.conversation.workspace.text

import com.ai.assistance.operit.core.tools.system.shell.AndroidShellExecutor.CommandResult
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenException
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenReason
import com.ai.assistance.operit.ui.features.conversation.workspace.links.workspaceFileOpenReason
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class WorkspaceTextInputTest {
    @Test
    fun localReadRunsOnceWithoutSubmittingShellCommands() = runBlocking {
        var localCalls = 0
        var shellCalls = 0
        val source = "\n中文😀\r\n  tail\t \n\n"
        val output = readAndroidWorkspaceText("/sdcard/example.txt", false,
            readLocal = { localCalls++; readWorkspaceTextInput(source.byteInputStream()) },
            executeShell = { shellCalls++; error("可直接读取的文件不能调用 Shell") },
        )
        assertEquals(WorkspaceText(source), output)
        assertEquals(1, localCalls)
        assertEquals(0, shellCalls)
    }

    @Test
    fun failedLocalReadIsNotReplayedThroughAnotherBackend() = runBlocking {
        val failure = IOException("Permission denied")
        try {
            readAndroidWorkspaceText("/sdcard/example.txt", false,
                readLocal = { throw failure }, executeShell = { error("失败不能切换身份重放") })
            fail("读取失败应保留原异常")
        } catch (actual: IOException) {
            assertSame(failure, actual)
        }
    }

    @Test
    fun samplingAndBodyWorkWithShortReadsAndPreserveWhitespace() {
        val source = "\n中文😀\r\n  tab\t \n\n"
        val input = object : ByteArrayInputStream(source.toByteArray()) {
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
                super.read(bytes, offset, minOf(length, 1))
        }
        assertEquals(WorkspaceText(source), input.use { readWorkspaceTextInput(it) })
    }

    @Test
    fun emptyAndExactByteLimitAreAcceptedAndTheNextByteIsRejected() {
        for (length in listOf(0, 1, 4096)) {
            val text = "a".repeat(length)
            assertEquals(WorkspaceText(text), readWorkspaceTextInput(text.byteInputStream(), 4096))
        }
        expectReason(WorkspaceFileOpenReason.TOO_LARGE) {
            readWorkspaceTextInput("a".repeat(4097).byteInputStream(), 4096)
        }
        // 多字节文本按字节限制，不能用字符数代替文件大小。
        assertEquals(WorkspaceText("中文"), readWorkspaceTextInput("中文".byteInputStream(), 6))
        expectReason(WorkspaceFileOpenReason.TOO_LARGE) {
            readWorkspaceTextInput("中文".byteInputStream(), 5)
        }
    }

    @Test
    fun largeUtf8TextKeepsItsTail() {
        val text = "a".repeat(12 * 1024 * 1024) + "中文结尾"
        // 这里只验证完整读取和多字节结尾，避免用例运行顺序改变可用堆和读取上限。
        val bytes = text.toByteArray(Charsets.UTF_8)
        assertEquals(WorkspaceText(text), readWorkspaceTextInput(bytes.inputStream(), maxBytes = bytes.size))
    }
    @Test
    fun binarySamplesAreRejected() {
        expectReason(WorkspaceFileOpenReason.NOT_TEXT) {
            readWorkspaceTextInput(ByteArray(512).inputStream())
        }
    }

    @Test
    fun cancellationInterruptsTheRead() {
        val failure = CancellationException("已取消")
        try {
            readWorkspaceTextInput("source".byteInputStream(), checkCancelled = { throw failure })
            fail("取消不能变成成功结果")
        } catch (actual: CancellationException) {
            assertSame(failure, actual)
        }
    }

    @Test
    fun privilegedReadUsesOneCommandAndQuotesTheWholeFileName() = runBlocking {
        requireBash()
        val directory = Files.createTempDirectory("workspace-text-shell").toFile()
        try {
            val file = File(directory, "quote's \$(touch unexpected) ; 中文.txt")
            val text = "\n首行\r\n'\"\\\t \n\n"
            file.writeText(text)
            var calls = 0
            val result = readAndroidWorkspaceText(file.path, true,
                readLocal = { error("后端已确定，不能重复读取") },
                executeShell = { command -> calls++; execute(command, directory) },
            )
            assertEquals(WorkspaceText(text), result)
            assertEquals(1, calls)
            assertFalse(File(directory, "unexpected").exists())
            file.writeText("")
            assertEquals(WorkspaceText(""), readAndroidWorkspaceText(file.path, true,
                readLocal = { error("不能本地重读") }, executeShell = { execute(it) }))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun privilegedDeletionReturnsMissingInsteadOfAnEmptySuccessfulDocument() = runBlocking {
        requireBash()
        val file = Files.createTempFile("workspace-deleted", ".txt").toFile()
        assertTrue(file.delete())
        try {
            readAndroidWorkspaceText(file.path, true,
                readLocal = { error("不能重读缺失文件") }, executeShell = { execute(it) })
            fail("不存在的文件不能读成空文档")
        } catch (failure: IOException) {
            assertEquals(WorkspaceFileOpenReason.MISSING, workspaceFileOpenReason(failure))
        }
    }

    @Test
    fun privilegedDirectoryFailsButLargeTextKeepsItsTail() = runBlocking {
        requireBash()
        val directory = Files.createTempDirectory("workspace-large-text").toFile()
        try {
            val dirResult = execute(workspaceTextShellCommand(directory.path))
            assertEquals(21, dirResult.exitCode)
            val file = File(directory, "large.txt")
            val source = "a".repeat(10 * 1024 * 1024 + 1) + "中文结尾"
            file.writeText(source)
            // 按落盘的字节数卡住上限，字符数不能代表中文结尾的实际大小。
            assertEquals(WorkspaceText(source), readAndroidWorkspaceText(file.path, true,
                readLocal = { error("不能重复读取") }, executeShell = { execute(it) },
                shellBudget = file.length().toInt(),
            ))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun shellBudgetDoesNotReturnAPartialDocument() = runBlocking {
        requireBash()
        val file = Files.createTempFile("workspace-budget", ".txt").toFile()
        try {
            // 两份文本都是六字节；预算少一个字节时，不能返回部分文档或残缺的汉字。
            for (text in listOf("abcdef", "中文")) {
                file.writeText(text)
                try {
                    readAndroidWorkspaceText(file.path, true, readLocal = { error("不能重读") },
                        executeShell = { execute(it) }, shellBudget = 5)
                    fail("不能返回截断文本")
                } catch (failure: WorkspaceFileOpenException) {
                    assertEquals(WorkspaceFileOpenReason.TOO_LARGE, failure.reason)
                }
            }
        } finally { file.delete() }
    }
    @Test
    fun truncatedShellOutputIsNeverAccepted() = runBlocking {
        try {
            readAndroidWorkspaceText("/sdcard/example.txt", true,
                readLocal = { error("不能切换后端") },
                executeShell = { CommandResult(true, "c291cmNl", exitCode = 0) })
            fail("缺失完成标记的输出不能当成全文")
        } catch (failure: IOException) {
            assertTrue(failure.message.orEmpty().contains("Incomplete"))
        }
    }

    @Test
    fun chineseLegacyTextAfterLongAsciiPrefixRoundTripsWithoutChangingWhitespace() {
        for (encoding in listOf(WorkspaceEncoding.GBK, WorkspaceEncoding.GB18030)) {
            val body = "a".repeat(8191) + "第一行\r\n中文" +
                (if (encoding == WorkspaceEncoding.GB18030) "😀" else "汉字") + "\t \r\n\n"
            val bytes = body.toByteArray(encoding.charset)
            val text = readWorkspaceTextInput(bytes.inputStream(), bytes.size, expectedBytes = 12)
            assertEquals(WorkspaceText(body, encoding), text)
            val output = java.io.ByteArrayOutputStream()
            writeEncodedText(output, text.content, text.encoding)
            assertArrayEquals(bytes, output.toByteArray())
        }
    }

    @Test
    fun markedStreamsPreserveExactlyOneHeaderAndTheFullBody() {
        val encodings = listOf(WorkspaceEncoding.UTF8_BOM, WorkspaceEncoding.UTF16_LE, WorkspaceEncoding.UTF16_BE)
        for (encoding in encodings) {
            for (body in listOf("", "标题\r\n中文😀\t\n", "x".repeat(16383) + "😀尾")) {
                val bytes = ("\uFEFF" + body).toByteArray(encoding.charset)
                val short = object : ByteArrayInputStream(bytes) {
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                        super.read(buffer, offset, minOf(1, length))
                }
                val text = readWorkspaceTextInput(short, bytes.size)
                assertEquals(WorkspaceText(body, encoding), text)
                assertEquals(text, decodeWorkspaceBytes(bytes, bytes.size) {})
                val output = java.io.ByteArrayOutputStream()
                writeEncodedText(output, text.content, text.encoding)
                assertArrayEquals(bytes, output.toByteArray())
                expectReason(WorkspaceFileOpenReason.TOO_LARGE) {
                    readWorkspaceTextInput(bytes.inputStream(), bytes.size - 1)
                }
            }
        }
    }

    @Test
    fun damagedMarkedTextAndBinaryBeyondTheOldSampleAreRejected() {
        for (bytes in listOf(
            "a".repeat(9000).toByteArray() + byteArrayOf(0),
            byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41),
            "\uFEFF".toByteArray() + "中文".toByteArray(WorkspaceEncoding.GBK.charset),
            byteArrayOf(0x81.toByte()), byteArrayOf(0x50, 0x4B, 3, 4),
        )) expectReason(WorkspaceFileOpenReason.NOT_TEXT) { readWorkspaceTextInput(bytes.inputStream()) }
    }

    @Test
    fun markedStreamChecksCancellationDuringDecode() {
        val source = "\uFEFF" + "中文".repeat(100000)
        var checked = 0
        try {
            readWorkspaceTextInput(source.byteInputStream(), checkCancelled = {
                if (++checked == 4) throw CancellationException("停止解码")
            })
            fail("不能返回部分正文")
        } catch (_: CancellationException) { assertEquals(4, checked) }
    }

    @Test(expected = java.nio.charset.CharacterCodingException::class)
    fun unrepresentableLegacyEditDoesNotBecomeAQuestionMark() {
        writeEncodedText(java.io.ByteArrayOutputStream(), "中文😀", WorkspaceEncoding.GBK)
    }

    private fun expectReason(reason: WorkspaceFileOpenReason, read: () -> Unit) {
        try {
            read()
            fail("应该返回 $reason")
        } catch (failure: WorkspaceFileOpenException) {
            assertEquals(reason, failure.reason)
        }
    }

    private fun requireBash() {
        assumeTrue(File("/bin/bash").canExecute())
    }

    private fun execute(command: String, directory: File? = null): CommandResult {
        // 合并管道模拟 Root 的输出收集，失败诊断必须保留在返回结果中。
        val process = ProcessBuilder("/bin/bash", "-c", command).directory(directory).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val exit = process.waitFor()
        return CommandResult(exit == 0, output, exitCode = exit)
    }
}
