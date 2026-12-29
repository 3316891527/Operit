package com.ai.assistance.operit.core.tools.packTool.business

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.TerminalCommandResultData
import com.ai.assistance.operit.core.tools.TerminalSessionScreenResultData
import com.ai.assistance.operit.core.tools.TerminalStreamEventData
import com.ai.assistance.operit.core.tools.builtin.terminal.StandardTerminalCommandExecutor
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import com.ai.assistance.operit.core.tools.system.terminal.Terminal
import com.ai.assistance.operit.terminal.TerminalManager
import com.ai.assistance.operit.terminal.provider.filesystem.LocalFileSystemProvider
import com.ai.assistance.operit.terminal.provider.type.HiddenExecResult
import com.ai.assistance.operit.terminal.provider.type.LocalTerminalProvider
import com.ai.assistance.operit.terminal.provider.type.TerminalType
import com.ai.assistance.operit.terminal.utils.SSHConfigManager
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** 不调用按标题查找的一代入口。只在本机配置和实际提供者都匹配时才创建独立会话。 */
internal class ToolPkgLocalTerminal(
    private val context: Context,
    private val permission: suspend (AITool) -> Unit
) : ToolPkgTerminalDriver {
    private val ssh by lazy { SSHConfigManager(context) }
    private val terminal by lazy { Terminal.getInstance(context) }
    private val manager by lazy { TerminalManager.getInstance(context) }
    private val tools by lazy { StandardTerminalCommandExecutor(context) }
    private val hiddenLock = Mutex()
    private val hiddenKeys = mutableSetOf<String>()
    @Volatile private var hiddenProvider: LocalTerminalProvider? = null
    private var hiddenProfile: String? = null
    @Volatile private var disposed = false

    override fun profile(): String {
        check(!disposed)
        // 查询目录时不能初始化 TerminalManager：其构造函数会自动启动默认会话。
        if (ssh.isEnabled() || TerminalManager.environmentMaintenanceState.value || TerminalManager.isEnvironmentRemovalPending(context)) {
            throw UnsupportedOperationException("Local Ubuntu unavailable")
        }
        val chroot = context.getSharedPreferences("terminal_settings", Context.MODE_PRIVATE).getBoolean("chroot_enabled", false)
        return if (chroot) "chroot" else "proot"
    }

    private fun checkLocal(expected: String) {
        if (profile() != expected || manager.getFileSystemProvider() !is LocalFileSystemProvider || profile() != expected) {
            throw UnsupportedOperationException("Terminal backend changed")
        }
    }

    override suspend fun authorize(operation: String, args: JSONObject) {
        val name = when (operation) {
            "create", "open" -> "create_terminal_session"
            "runStream", "execStream" -> "execute_in_terminal_session_streaming"
            "run", "exec" -> "execute_in_terminal_session"
            "close", "closeIfIdle" -> "close_terminal_session"
            "screen" -> "get_terminal_session_screen"
            "input" -> "input_in_terminal_session"
            "hiddenExec" -> "execute_hidden_terminal_command"
            else -> throw UnsupportedOperationException(operation)
        }
        val parameters = buildList {
            for ((field, key) in listOf("sessionId" to "session_id", "sessionName" to "session_name", "command" to "command", "control" to "control", "input" to "input")) {
                if (!args.isNull(field)) add(ToolParameter(key, args.getString(field)))
            }
        }
        if (operation == "run" || operation == "runStream") permission(AITool("create_terminal_session", parameters))
        permission(AITool(name, parameters))
    }

    override suspend fun create(profile: String, automation: Boolean): String {
        checkLocal(profile)
        return terminal.createSession("ToolPkg-${UUID.randomUUID()}", automation)
    }

    private fun session(id: String) = terminal.terminalState.value.sessions.singleOrNull { it.id == id && !it.commandLifecycle.closed }

    override fun verify(id: String, profile: String) {
        checkLocal(profile)
        if (session(id)?.terminalType != TerminalType.LOCAL) throw UnsupportedOperationException("Not a local session")
    }
    override fun busy(id: String): Boolean {
        val s = session(id) ?: return false
        return s.currentExecutingCommand?.isExecuting == true || s.commandQueue.isNotEmpty() || s.isWaitingForInteractiveInput
    }
    override fun close(id: String) = terminal.closeSession(id)

    override fun input(id: String, args: JSONObject): String {
        val parameters = buildList {
            add(ToolParameter("session_id", id))
            for (field in listOf("input", "control")) if (!args.isNull(field)) add(ToolParameter(field, args.getString(field)))
        }
        val answer = tools.inputInSession(AITool("input_in_terminal_session", parameters))
        check(answer.success)
        return (answer.result as StringResultData).value
    }
    override fun screen(id: String): JSONObject {
        val answer = tools.getSessionScreen(AITool("get_terminal_session_screen", listOf(ToolParameter("session_id", id))))
        check(answer.success)
        val screen = answer.result as TerminalSessionScreenResultData
        return JSONObject().put("cols", screen.cols).put("rows", screen.rows).put("content", screen.content)
    }

    override suspend fun execute(id: String, command: String, emit: suspend (String) -> Unit): JSONObject {
        val tool = AITool("execute_in_terminal_session_streaming", listOf(ToolParameter("session_id", id), ToolParameter("command", command)))
        var answer: TerminalCommandResultData? = null
        tools.executeCommandInSessionStream(tool).collect { event ->
            when (val value = event.result) {
                is TerminalStreamEventData -> if (value.type == "chunk") emit(requireNotNull(value.chunk))
                is TerminalCommandResultData -> answer = value
                else -> error("Terminal failed before completion")
            }
        }
        val result = checkNotNull(answer)
        return JSONObject().put("output", result.output).put("exitCode", result.exitCode).put("timedOut", result.timedOut)
    }

    override suspend fun hidden(profile: String, args: JSONObject): JSONObject = hiddenLock.withLock {
        val key = if (args.isNull("executorKey")) "default" else args.getString("executorKey")
        val command = args.getString("command")
        val timeout = args.optLong("timeoutMs", 120_000L)
        require(key.isNotBlank() && command.isNotBlank() && timeout > 0 && (key in hiddenKeys || hiddenKeys.size < 4))
        if (hiddenProfile != null && hiddenProfile != profile) throw UnsupportedOperationException("Hidden profile changed")
        checkLocal(profile)
        check(manager.initializeEnvironment())
        checkLocal(profile)
        // 隐藏执行器也不共享一代的 executorKey，容器销毁时只断开自己的后端。
        val provider = hiddenProvider ?: LocalTerminalProvider(context).also {
            it.connect().getOrThrow()
            hiddenProvider = it
            hiddenProfile = profile
        }
        hiddenKeys.add(key)
        val result = provider.executeHiddenCommand(command, key, timeout)
        val expired = result.state == HiddenExecResult.State.TIMEOUT
        check(result.isOk || expired)
        JSONObject().put("command", command).put("output", result.output).put("exitCode", result.exitCode)
            .put("executorKey", key).put("timedOut", expired)
    }

    override fun dispose() {
        disposed = true
        if (hiddenProvider == null && !hiddenLock.isLocked) return
        CoroutineScope(Dispatchers.IO).launch {
            hiddenLock.withLock {
                hiddenProvider?.disconnect()
                hiddenProvider = null
                hiddenKeys.clear()
            }
        }
    }
}
