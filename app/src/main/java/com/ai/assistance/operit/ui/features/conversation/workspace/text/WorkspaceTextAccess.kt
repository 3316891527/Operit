package com.ai.assistance.operit.ui.features.conversation.workspace.text

import android.content.Context
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.FileExistsData
import com.ai.assistance.operit.core.tools.builtin.ToolGetter
import com.ai.assistance.operit.core.tools.permissions.PermissionCapabilityResolver
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.core.tools.system.shell.AndroidShellExecutor
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.workspaceEnvironment
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenException
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenReason
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.charset.CharacterCodingException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Android 文本直接打开；远程和授权目录继续使用原文件工具。 */
internal suspend fun readWorkspaceTextFile(context: Context, path: String, environment: String?): WorkspaceText = withContext(Dispatchers.IO) {
    val env = workspaceEnvironment(environment)
    if (env == "android") {
        require(path.startsWith('/') && '\u0000' !in path)
        val execution = currentCoroutineContext()
        // 可读性只用于提交前选择访问身份，避免普通共享存储也经高权限 Shell 中转。
        val privileged = !File(path).canRead() && PermissionCapabilityResolver.shellSnapshot(context).hasPrivilegedShell
        val budget = workspaceTextBudget(workspaceAvailableHeap(), shell = true)
        val encodedBudget = (budget * 2L + 4096).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        readAndroidWorkspaceText(path, privileged,
            shellBudget = budget,
            readLocal = {
                readLocalWorkspaceTextFile(path) { execution.ensureActive() }
            },
            // Base64 与换行需要额外空间，不能使用终端普通输出的 256 KiB 截断上限。
            executeShell = { command -> AndroidShellExecutor.executeToolShellCommand(command, 30_000L, encodedBudget) },
            checkCancelled = { execution.ensureActive() },
        )
    } else {
        val handler = AIToolHandler.getInstance(context.applicationContext)
        val parameters = listOf(ToolParameter("path", path), ToolParameter("environment", env))
        val exists = handler.executeTool(AITool("file_exists", parameters))
        check(exists.success) { exists.error.orEmpty() }
        val info = exists.result
        check(info is FileExistsData)
        if (!info.exists) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.MISSING)
        if (info.isDirectory) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.DIRECTORY)
        val execution = currentCoroutineContext()
        ToolGetter.getFileSystemTools(context).openBinaryInput(path, env).use {
            readWorkspaceTextInput(it.stream, checkCancelled = { execution.ensureActive() })
        }
    }
}

/** 打开成功后仅检查同一描述符，路径被移动也不会读到另一个文件。 */
internal fun readLocalWorkspaceTextFile(path: String, checkCancelled: () -> Unit = {}): WorkspaceText {
    checkCancelled()
    return try {
        val descriptor = Os.open(path, OsConstants.O_RDONLY or OsConstants.O_CLOEXEC or OsConstants.O_NONBLOCK, 0)
        try {
            val info = Os.fstat(descriptor)
            if (OsConstants.S_ISDIR(info.st_mode)) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.DIRECTORY)
            if (!OsConstants.S_ISREG(info.st_mode)) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.READ_FAILED)
            val budget = workspaceTextBudget(workspaceAvailableHeap())
            if (info.st_size > budget) throw WorkspaceFileOpenException(WorkspaceFileOpenReason.TOO_LARGE)
            FileInputStream(descriptor).use { input ->
                readWorkspaceTextInput(input, budget, checkCancelled, expectedBytes = info.st_size.toInt())
            }
        } finally {
            // Android 的 FileInputStream(FileDescriptor) 不拥有原描述符，必须显式释放。
            Os.close(descriptor)
        }
    } catch (failure: ErrnoException) {
        val reason = when (failure.errno) {
            OsConstants.ENOENT, OsConstants.ENOTDIR -> WorkspaceFileOpenReason.MISSING
            OsConstants.EACCES, OsConstants.EPERM -> WorkspaceFileOpenReason.PERMISSION
            else -> WorkspaceFileOpenReason.READ_FAILED
        }
        throw WorkspaceFileOpenException(reason, failure.message).apply { initCause(failure) }
    }
}

/** UTF-8 继续使用原写入通道。其他编码先在私有缓存中完成严格转码，成功后才允许打开目标。 */
internal suspend fun writeWorkspaceTextFile(
    context: Context, path: String, environment: String, content: String, encodingName: String,
) = withContext(Dispatchers.IO) {
    val encoding = WorkspaceEncoding.valueOf(encodingName)
    val execution = currentCoroutineContext()
    try {
        if (encoding == WorkspaceEncoding.UTF8 || encoding == WorkspaceEncoding.UTF8_BOM) {
            // UTF-8 支持全部合法码点，但不能把孤立代理项写成问号。
            var index = 0
            while (index < content.length) {
                val ch = content[index++]
                if (ch.isHighSurrogate()) {
                    if (index == content.length || !content[index++].isLowSurrogate()) throw CharacterCodingException()
                } else if (ch.isLowSurrogate()) throw CharacterCodingException()
            }
            execution.ensureActive()
            val result = AIToolHandler.getInstance(context.applicationContext).executeTool(AITool("write_file", listOf(
                ToolParameter("path", path), ToolParameter("environment", environment),
                ToolParameter("content", if (encoding.bom.isEmpty()) content else encoding.bom + content),
            )))
            check(result.success) { result.error.orEmpty() }
        } else {
            val staged = File.createTempFile("workspace-encoding-", ".tmp", context.cacheDir)
            try {
                staged.outputStream().use { writeEncodedText(it, content, encoding) { execution.ensureActive() } }
                execution.ensureActive()
                staged.inputStream().use { ToolGetter.getFileSystemTools(context).writeBinaryFrom(path, environment, it) }
            } finally {
                if (!staged.delete() && staged.exists()) AppLogger.w("WorkspaceEditor", "清理转码临时文件失败")
            }
        }
    } catch (failure: CharacterCodingException) {
        throw IOException(context.getString(R.string.workspace_encoding_unrepresentable, encoding.charsetName), failure)
    }
}
