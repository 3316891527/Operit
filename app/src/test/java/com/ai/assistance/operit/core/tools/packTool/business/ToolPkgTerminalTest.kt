package com.ai.assistance.operit.core.tools.packTool.business

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 只模拟设备驱动；会话所有权、等待、流和回收使用实际实现。 */
class ToolPkgTerminalTest {
    private class Driver : ToolPkgTerminalDriver {
        var remote = false
        var deny = false
        var starts = 0
        var creates = 0
        val release = CompletableDeferred<Unit>()
        val closed = mutableListOf<String>()
        override fun profile() = if (remote) throw UnsupportedOperationException() else "proot"
        override suspend fun authorize(operation: String, args: JSONObject) { if (deny) throw SecurityException() }
        override suspend fun create(profile: String, automation: Boolean) = "native-${++creates}"
        override fun verify(id: String, profile: String) { check(profile() == profile) }
        override fun busy(id: String) = false
        override fun close(id: String) { closed.add(id) }
        override fun input(id: String, args: JSONObject) = "input"
        override fun screen(id: String) = JSONObject()
        override suspend fun hidden(profile: String, args: JSONObject) = JSONObject()
        override fun dispose() = Unit
        override suspend fun execute(id: String, command: String, emit: suspend (String) -> Unit): JSONObject {
            starts++
            emit("A")
            release.await()
            return JSONObject().put("exitCode", 7).put("timedOut", false).put("output", "A")
        }
    }

    private fun command(op: String) = JSONObject().put("op", op).put("sessionName", "same").put("command", "example")
    @Test fun waitExpiryDoesNotCancelOrExecuteAgain() = runBlocking {
        val driver = Driver()
        val host = ToolPkgTerminal(driver, this)
        val first = host.request(command("run").put("waitMs", 0)) as JSONObject
        assertTrue(first.getBoolean("timedOut"))
        val id = first.getString("sessionId")
        val wait = command("wait").put("sessionId", id).put("waitMs", 5000)
        assertTrue(runCatching { host.request(command("closeIfIdle").put("sessionId", id)) }.isFailure)
        driver.release.complete(Unit)
        val end = host.request(wait) as JSONObject
        assertEquals(7, end.getInt("exitCode"))
        assertEquals(1, driver.starts)
        assertEquals(listOf("native-1"), driver.closed)
        host.close()
    }

    @Test fun isolatedHandlesRejectRemoteOrChangedBackend() = runBlocking {
        val driver = Driver()
        val a = ToolPkgTerminal(driver, this)
        val b = ToolPkgTerminal(driver, this)
        driver.remote = true
        assertTrue(runCatching { a.request(command("open")) }.exceptionOrNull() is UnsupportedOperationException)
        driver.remote = false
        driver.deny = true
        assertTrue(runCatching { a.request(command("open")) }.exceptionOrNull() is SecurityException)
        driver.deny = false
        assertTrue(runCatching { a.request(command("open").put("profileId", "chroot")) }.isFailure)
        assertEquals(0, driver.creates)
        val aId = (a.request(command("create")) as JSONObject).getString("sessionId")
        assertEquals(aId, (a.request(command("create")) as JSONObject).getString("sessionId"))
        assertNotEquals(aId, (b.request(command("create")) as JSONObject).getString("sessionId"))
        assertTrue(runCatching { b.request(command("close").put("sessionId", aId)) }.isFailure)
        driver.remote = true
        assertTrue(runCatching { a.request(command("input").put("sessionId", aId)) }.isFailure)
        a.close()
        assertEquals(listOf("native-1"), driver.closed)
        b.close()
    }

    @Test fun streamingPreservesOrderAndExitCode() = runBlocking {
        val driver = Driver()
        driver.release.complete(Unit)
        val host = ToolPkgTerminal(driver, this)
        val handle = (host.request(command("runStream")) as JSONObject).getString("handle")
        val next = command("next").put("handle", handle)
        val events = withTimeout(5000) { List(3) { (host.request(next) as JSONObject).getJSONObject("value") } }
        assertEquals(listOf("start", "chunk", "completed"), events.map { it.getString("type") })
        assertEquals(7, events.last().getJSONObject("result").getInt("exitCode"))
        assertEquals(true, host.request(command("dispose").put("handle", handle)))
        host.close()
    }
}
