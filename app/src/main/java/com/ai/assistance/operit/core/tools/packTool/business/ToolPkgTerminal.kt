package com.ai.assistance.operit.core.tools.packTool.business

import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** 后端只接收宿主创建的会话。插件可见的句柄不能拿来操作用户或其他插件的终端。 */
internal interface ToolPkgTerminalDriver {
    fun profile(): String
    suspend fun authorize(operation: String, args: JSONObject)
    suspend fun create(profile: String, automation: Boolean): String
    fun verify(id: String, profile: String)
    fun busy(id: String): Boolean
    fun close(id: String)
    fun input(id: String, args: JSONObject): String
    fun screen(id: String): JSONObject
    suspend fun execute(id: String, command: String, emit: suspend (String) -> Unit): JSONObject
    suspend fun hidden(profile: String, args: JSONObject): JSONObject
    fun dispose()
}

internal class ToolPkgTerminal(private val driver: ToolPkgTerminalDriver, private val scope: CoroutineScope) {
    private class Session(val id: String, val name: String, val profile: String, val oneShot: Boolean) {
        val handle = UUID.randomUUID().toString()
        var task: Deferred<JSONObject>? = null
        var streaming = false
        var pending: JSONObject? = null
        val output = StringBuilder()
        var released = false
    }
    private val sessions = mutableMapOf<String, Session>()
    private val admission = Mutex()
    private val streams = ToolPkgPullStreams<JSONObject>(scope, 1_800_000L)
    private var closed = false

    private fun describe(profile: String, out: JSONObject = JSONObject()) = out.put("platform", "android")
        .put("terminal", profile).put("terminalType", "bash")
    private fun info(profile: String): JSONObject {
        val label = "Ubuntu ($profile)"
        val item = describe(profile).put("id", profile).put("name", label).put("available", true)
        val type = describe(profile).put("available", true).put("description", label)
        return describe(profile).put("defaultProfileId", profile).put("profiles", JSONArray().put(item))
            .put("types", JSONArray().put(type))
    }

    private fun select(args: JSONObject): String {
        require(args.isNull("profileId") || args.isNull("terminalType"))
        val profile = driver.profile()
        if ((!args.isNull("profileId") && args.getString("profileId") != profile) ||
            (!args.isNull("terminalType") && args.getString("terminalType") != "bash")) {
            throw UnsupportedOperationException("Terminal profile")
        }
        // VFS 工作区与终端内部目录的启动协议不同，不能把 cwd 拼进插件命令。
        if (!args.isNull("cwd")) throw UnsupportedOperationException("Terminal cwd")
        return profile
    }

    private suspend fun open(args: JSONObject, op: String): Pair<Session, Boolean> = admission.withLock {
        val name = args.getString("sessionName").also { require(it.isNotBlank() && it.length <= 256) }
        val profile = select(args)
        val fresh = op == "run" || op == "runStream"
        synchronized(this) {
            check(!closed)
            if (op == "create") sessions.values.firstOrNull { !it.oneShot && it.name == name }?.let {
                require(it.profile == profile)
                driver.verify(it.id, profile)
                return@withLock it to false
            }
            check(sessions.size < 16) { "Too many terminal sessions" }
        }
        val id = driver.create(profile, op != "open")
        try {
            val session = Session(id, name, profile, fresh)
            synchronized(this) {
                check(!closed)
                driver.verify(id, profile)
                sessions[session.handle] = session
            }
            session to true
        } catch (failure: Throwable) {
            driver.close(id)
            throw failure
        }
    }

    @Synchronized private fun own(args: JSONObject): Session =
        requireNotNull(sessions[args.getString("sessionId")]) { "Unknown plugin session" }

    private fun verify(session: Session) {
        check(!closed && sessions[session.handle] === session && !session.released)
        driver.verify(session.id, session.profile)
    }
    private fun active(session: Session) = session.streaming || session.task?.isCompleted == false
    @Synchronized private fun release(session: Session) {
        if (session.released) return
        session.released = true
        driver.close(session.id)
    }
    @Synchronized private fun remove(session: Session) {
        sessions.remove(session.handle)
        session.task?.cancel()
        release(session)
    }
    private fun metadata(session: Session, command: String) = describe(session.profile)
        .put("sessionId", session.handle).put("command", command)

    private suspend fun execute(session: Session, command: String, emit: (suspend (JSONObject) -> Unit)?): JSONObject {
        var index = 0
        var received = 0
        emit?.invoke(metadata(session, command).put("type", "start"))
        synchronized(this) { verify(session) }
        val result = driver.execute(session.id, command) { chunk ->
            check(chunk.length <= 4_000_000 - received) { "Terminal output limit" }
            received += chunk.length
            if (emit == null) synchronized(this) { session.output.append(chunk) }
            else emit(metadata(session, command).put("type", "chunk").put("chunk", chunk)
                .put("chunkIndex", index++).put("receivedChars", received))
        }
        return describe(session.profile, result).put("sessionId", session.handle).put("command", command)
    }

    private suspend fun waitFor(session: Session, budget: Long): JSONObject {
        require(budget >= 0)
        val task = synchronized(this) { requireNotNull(session.task) }
        // 等待期满不取消生产者。后续 wait 只观察原任务，不会重发命令。
        if (!task.isCompleted) withTimeoutOrNull(budget) { task.join() }
        if (!task.isCompleted) return synchronized(this) {
            JSONObject(requireNotNull(session.pending).toString()).put("output", session.output.toString())
        }
        return try { task.await() } finally {
            if (session.oneShot) synchronized(this) { sessions.remove(session.handle) }
        }
    }

    private suspend fun start(op: String, args: JSONObject): JSONObject {
        val stream = op == "execStream" || op == "runStream"
        val command = args.getString("command").also { require(it.isNotBlank()) }
        val budget = if (op == "run") args.getLong("waitMs") else args.optLong("timeoutMs", 20_000)
        require(budget >= 0)
        val session = if (op == "run" || op == "runStream") open(args, op).first else own(args)
        try {
            synchronized(this) {
                verify(session)
                check(!active(session) && !driver.busy(session.id)) { "Terminal session busy" }
                if (stream) {
                    val opened = streams.open(onStop = {
                        synchronized(this) {
                            session.streaming = false
                            if (session.oneShot) remove(session)
                        }
                    }) { send ->
                        val result = execute(session, command, send)
                        send(JSONObject().put("type", "completed").put("result", result))
                    }
                    session.streaming = true
                    session.task = null
                    return opened
                }
                session.output.setLength(0)
                session.pending = metadata(session, command).put("output", "").put("timedOut", true).put("exitCode", -1)
                val job = scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
                    try { execute(session, command, null) } finally { if (session.oneShot) release(session) }
                }
                session.task = job
                job.start()
            }
        } catch (failure: Throwable) {
            synchronized(this) {
                if (session.oneShot) remove(session)
            }
            throw failure
        }
        return waitFor(session, budget)
    }

    suspend fun request(args: JSONObject): Any {
        val op = args.getString("op")
        if (op == "next") return streams.next(args.getString("handle"))
        if (op == "dispose") return streams.dispose(args.getString("handle"))
        if (op == "wait") return waitFor(own(args), args.getLong("waitMs"))
        if (op == "info") return info(driver.profile())
        if (op == "execStream" && !args.isNull("timeoutMs")) throw UnsupportedOperationException("Terminal stream deadline")
        if (op in setOf("create", "open", "run", "runStream", "hiddenExec")) select(args)
        else own(args)
        driver.authorize(op, args)
        return when (op) {
            "open", "create" -> {
                val (s, fresh) = open(args, op)
                describe(s.profile).put("sessionId", s.handle).put("sessionName", s.name).put("isNewSession", fresh)
            }
            "run", "exec", "runStream", "execStream" -> start(op, args)
            "hiddenExec" -> select(args).let { describe(it, driver.hidden(it, args)) }
            else -> synchronized(this) {
                val s = own(args)
                if (op == "close" || op == "closeIfIdle") {
                    if (op == "closeIfIdle") {
                        require(s.name == args.getString("sessionName"))
                        check(!active(s) && !driver.busy(s.id)) { "Terminal session busy" }
                    }
                    remove(s)
                    JSONObject().put("sessionId", s.handle).put("success", true).put("message", "Closed")
                } else {
                    verify(s)
                    when (op) {
                        "screen" -> describe(s.profile, driver.screen(s.id)).put("sessionId", s.handle)
                            .put("commandRunning", active(s) || driver.busy(s.id))
                        "input" -> driver.input(s.id, args)
                        else -> throw UnsupportedOperationException(op)
                    }
                }
            }
        }
    }

    fun close() {
        synchronized(this) {
            closed = true
            sessions.values.toList().forEach { remove(it) }
        }
        streams.close()
        driver.dispose()
    }
}
