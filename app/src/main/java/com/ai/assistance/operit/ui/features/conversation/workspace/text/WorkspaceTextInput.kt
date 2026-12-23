package com.ai.assistance.operit.ui.features.conversation.workspace.text

import com.ai.assistance.operit.core.tools.system.shell.AndroidShellExecutor
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenException
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenReason
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Base64

/** 限制实际消耗字节；即使文件在打开后增长也只能完整读取或明确失败。 */
private class WorkspaceBoundedInput(input: InputStream, limit: Int) : FilterInputStream(input) {
    private var remaining = limit
    private fun consume(count: Int) {
        remaining -= count
        if (remaining < 0) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.TOO_LARGE)
    }
    override fun read(): Int = super.read().also { if (it >= 0) consume(1) }
    override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
        super.read(bytes, offset, minOf(length, remaining + 1)).also { if (it > 0) consume(it) }
}

/** 标记明确时从同一描述符流式解码；无标记时保留一次原始字节供严格判别，不重开路径。 */
internal fun readWorkspaceTextInput(
    input: InputStream,
    maxBytes: Int = workspaceTextBudget(workspaceAvailableHeap()),
    checkCancelled: () -> Unit = {},
    expectedBytes: Int = 0,
): WorkspaceText {
    require(maxBytes in 0 until Int.MAX_VALUE)
    val source = WorkspaceBoundedInput(input, maxBytes).buffered()
    val header = ByteArray(minOf(512, maxBytes + 1))
    source.mark(header.size)
    var size = 0
    while (size < header.size) {
        checkCancelled()
        val count = source.read(header, size, header.size - size)
        if (count < 0) break
        size += count
    }
    source.reset()
    val expected = expectedBytes.coerceIn(0, maxBytes)
    val encoding = workspaceBom(header, size)
    if (encoding != null) {
        repeat(encoding.bom.toByteArray(encoding.charset).size) { source.read() }
        return decodeMarkedText(source, encoding, expected, checkCancelled)
    }
    // 无标记文件中的零字节是明确拒绝信号，避免为明显的二进制文件分配完整缓冲。
    if ((0 until size).any { header[it] == 0.toByte() }) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.NOT_TEXT)
    var bytes = ByteArray(maxOf(expected, minOf(maxBytes, 8192)))
    var used = 0
    while (true) {
        checkCancelled()
        if (used == bytes.size) {
            val next = source.read()
            if (next < 0) break
            bytes = bytes.copyOf(used + minOf(maxBytes - used, maxOf(8192, used / 2)))
            bytes[used++] = next.toByte()
        } else {
            val count = source.read(bytes, used, minOf(64 * 1024, bytes.size - used))
            if (count < 0) break
            used += count
        }
    }
    return decodeWorkspaceBytes(bytes, used, checkCancelled)
}

private const val WORKSPACE_TEXT_SHELL_END = "OPERIT_WORKSPACE_TEXT_COMPLETE"

/** 限量读取与编码在同一次高权限进程中完成，管道读取失败必须保留失败状态。 */
internal fun workspaceTextShellCommand(path: String, maxBytes: Int = workspaceTextBudget(workspaceAvailableHeap(), shell = true)): String {
    require(path.startsWith('/') && '\u0000' !in path)
    require(maxBytes in 0 until Int.MAX_VALUE)
    val quoted = "'" + path.replace("'", "'\"'\"'") + "'"
    return """
        set -o pipefail
        if [ -d $quoted ]; then
            printf '%s\n' 'Path is a directory' >&2
            exit 21
        fi
        if [ -e $quoted ] && [ ! -f $quoted ]; then
            printf '%s\n' 'Path is not a regular file' >&2
            exit 22
        fi
        head -c ${maxBytes + 1} -- $quoted | base64
        operit_read_status=${'$'}?
        [ "${'$'}operit_read_status" -eq 0 ] || exit "${'$'}operit_read_status"
        printf '\n%s\n' '$WORKSPACE_TEXT_SHELL_END'
    """.trimIndent()
}

/** 提交读取前确定后端；真实打开失败不会重放为另一次文件读取。 */
internal suspend fun readAndroidWorkspaceText(
    path: String,
    privileged: Boolean,
    readLocal: () -> WorkspaceText,
    executeShell: suspend (String) -> AndroidShellExecutor.CommandResult,
    shellBudget: Int = workspaceTextBudget(workspaceAvailableHeap(), shell = true),
    checkCancelled: () -> Unit = {},
): WorkspaceText {
    checkCancelled()
    if (!privileged) return readLocal()
    val budget = shellBudget
    val result = executeShell(workspaceTextShellCommand(path, budget))
    checkCancelled()
    if (!result.success) {
        if (result.exitCode == 21) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.DIRECTORY, result.stderr)
        throw IOException(result.stderr.ifBlank { result.stdout.takeLast(4096).ifBlank { "File read failed: exit ${result.exitCode}" } })
    }
    // 编码消除 Shell 输出收集器对换行和尾部空白的影响。
    val output = result.stdout.trimEnd()
    val end = "\n$WORKSPACE_TEXT_SHELL_END"
    if (!output.endsWith(end)) throw IOException("Incomplete file read response")
    val bytes = Base64.getDecoder().decode(output.removeSuffix(end).filterNot { it.isWhitespace() })
    if (bytes.size > budget) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.TOO_LARGE)
    return decodeWorkspaceBytes(bytes, bytes.size, checkCancelled)
}
