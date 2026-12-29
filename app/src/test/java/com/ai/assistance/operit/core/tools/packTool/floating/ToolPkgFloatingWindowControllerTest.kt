package com.ai.assistance.operit.core.tools.packTool.floating

import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner

import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ToolPkgFloatingWindowControllerTest {
    private var previousSystemLogEnabled = true

    @Before
    fun disableAndroidSystemLog() {
        // 审计会写入系统日志，纯 JVM 测试使用 AppLogger 的测试开关。
        previousSystemLogEnabled = AppLogger.enableSystemLog
        AppLogger.enableSystemLog = false
    }

    @After
    fun restoreAndroidSystemLog() {
        AppLogger.enableSystemLog = previousSystemLogEnabled
    }

    private class FakeSurface(override val id: String) : ToolPkgFloatingWindowSurface {
        var alive = true
        var closeCount = 0
        var closed = false
        val appliedOptions = mutableListOf<ToolPkgFloatingWindowOptions>()
        val updatedStates = mutableListOf<JSONObject>()
        val statePatches = mutableListOf<JSONObject>()
        var shown = 0
        var hidden = 0

        override fun applyOptions(options: ToolPkgFloatingWindowOptions) {
            appliedOptions.add(options)
        }

        override fun show() {
            shown++
        }

        override fun hide() {
            hidden++
        }

        override fun close() {
            closeCount++
            closed = true
            alive = false
        }

        override fun updateState(state: JSONObject, patch: JSONObject) {
            updatedStates.add(state)
            statePatches.add(patch)
        }

        override fun isAlive(): Boolean = alive
    }

    private class Harness(vararg enabledOwners: String) {
        private val identities = mutableMapOf<String, ToolPkgRuntimeOwner>()
        fun owner(name: String) = identities.getOrPut(name) { ToolPkgRuntimeOwner(name) }
        val enabled = enabledOwners.toMutableSet()
        val surfaces = mutableListOf<FakeSurface>()
        var granted = true

        private val factory = ToolPkgFloatingWindowSurfaceFactory { _, id, _, options, state ->
            FakeSurface(id).also { surface ->
                surfaces.add(surface)
                surface.appliedOptions.add(options)
                surface.updatedStates.add(state)
            }
        }

        val controller = ToolPkgFloatingWindowController(
            surfaceFactory = factory,
            capabilitiesProvider = { JSONObject().put("supported", true).put("permissionGranted", granted) },
            requestPermissionAction = { true },
            enabledOwnersProvider = { enabled.toSet() },
        )

        fun open(owner: String = "com.example.plugin", id: String = "w1"): JSONObject {
            return controller.command(
                this.owner(owner), "open",
                JSONObject()
                    .put("id", id)
                    .put("route", "demo")
            ) as JSONObject
        }
    }

    @Test
    fun `open returns info with defaults merged`() {
        val harness = Harness("com.example.plugin")
        val info = harness.open()

        assertEquals("w1", info.getString("id"))
        assertEquals("demo", info.getString("route"))
        assertTrue(info.getBoolean("visible"))
        val options = info.getJSONObject("options")
        assertTrue(options.getBoolean("alwaysOnTop"))
        assertFalse(options.getBoolean("clickThrough"))
        assertFalse(options.getBoolean("focusable"))
        assertFalse(options.getBoolean("draggable"))
    }

    @Test
    fun `duplicate open fails`() {
        val harness = Harness("com.example.plugin")
        harness.open()
        try {
            harness.open()
            fail("Expected IllegalStateException")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("already exists"))
        }
    }

    @Test
    fun `id must be trimmed 1-128 characters`() {
        val harness = Harness("com.example.plugin")
        for (invalid in listOf("", "  ", " lead", "trail ", "a".repeat(129))) {
            try {
                harness.open(id = invalid)
                fail("Expected IllegalArgumentException for id '$invalid'")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("trimmed"))
            }
        }
        harness.open(id = "a".repeat(128))
    }

    @Test
    fun `plugin may own at most 16 windows`() {
        val harness = Harness("com.example.plugin")
        repeat(16) { index -> harness.open(id = "w$index") }
        try {
            harness.open(id = "overflow")
            fail("Expected IllegalStateException")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("at most 16"))
        }
    }

    @Test
    fun `update merges options patch and shallow-merges state`() {
        val harness = Harness("com.example.plugin")
        harness.controller.command(
            harness.owner("com.example.plugin"), "open",
            JSONObject()
                .put("id", "w1")
                .put("route", "demo")
                .put("state", JSONObject().put("count", 1).put("label", "a"))
        )
        val info = harness.controller.command(
            harness.owner("com.example.plugin"), "update",
            JSONObject()
                .put("id", "w1")
                .put("state", JSONObject().put("count", 2))
        ) as JSONObject

        val surface = harness.surfaces.single()
        val merged = surface.updatedStates.last()
        assertEquals(2, merged.getInt("count"))
        assertEquals("a", merged.getString("label"))
        assertEquals(2, surface.updatedStates.size)
        assertEquals(2, surface.statePatches.single().getInt("count"))
        assertFalse(surface.statePatches.single().has("label"))
        assertTrue(info.getBoolean("visible"))

        val geometry = harness.controller.command(
            harness.owner("com.example.plugin"), "update",
            JSONObject()
                .put("id", "w1")
                .put("options", JSONObject().put("x", 120).put("width", 300))
        ) as JSONObject
        val options = geometry.getJSONObject("options")
        assertEquals(120, options.getInt("x"))
        assertEquals(300, options.getInt("width"))
        assertEquals(1, surface.statePatches.size)
        val applied = surface.appliedOptions.last()
        assertEquals(120, applied.x)
        assertEquals(300, applied.width)
        assertTrue(applied.alwaysOnTop == true)
    }

    @Test
    fun `state-only update preserves non-default interaction flags`() {
        val harness = Harness("com.example.plugin")
        harness.controller.command(
            harness.owner("com.example.plugin"), "open",
            JSONObject().put("id", "w1").put("route", "demo")
                .put("options", JSONObject().put("draggable", true))
        )
        val info = harness.controller.command(
            harness.owner("com.example.plugin"), "update",
            JSONObject().put("id", "w1").put("state", JSONObject().put("count", 2))
        ) as JSONObject
        assertTrue(info.getJSONObject("options").getBoolean("draggable"))
    }

    @Test
    fun `show and hide keep the session alive`() {
        val harness = Harness("com.example.plugin")
        harness.open()
        val hidden = harness.controller.command(
            harness.owner("com.example.plugin"), "hide", JSONObject().put("id", "w1")
        ) as JSONObject
        assertFalse(hidden.getBoolean("visible"))
        val shown = harness.controller.command(
            harness.owner("com.example.plugin"), "show", JSONObject().put("id", "w1")
        ) as JSONObject
        assertTrue(shown.getBoolean("visible"))
        val surface = harness.surfaces.single()
        assertFalse(surface.closed)
        assertEquals(1, surface.hidden)
        assertEquals(1, surface.shown)
    }

    @Test
    fun `close releases and unlists the window`() {
        val harness = Harness("com.example.plugin")
        harness.open()
        val result = harness.controller.command(
            harness.owner("com.example.plugin"), "close", JSONObject().put("id", "w1")
        )
        assertNull(result)
        val list = harness.controller.command(
            harness.owner("com.example.plugin"), "list", JSONObject()
        ) as JSONArray
        assertEquals(0, list.length())
        try {
            harness.controller.command(
                harness.owner("com.example.plugin"), "show", JSONObject().put("id", "w1")
            )
            fail("Expected IllegalStateException")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("Unknown window"))
        }
    }

    @Test
    fun `owners are isolated`() {
        val harness = Harness("com.example.a", "com.example.b")
        harness.open(owner = "com.example.a", id = "w1")
        harness.open(owner = "com.example.b", id = "w1")

        val listA = harness.controller.command(harness.owner("com.example.a"), "list", JSONObject()) as JSONArray
        assertEquals(1, listA.length())

        harness.controller.command(harness.owner("com.example.a"), "close", JSONObject().put("id", "w1"))
        assertTrue(harness.surfaces[0].closed)
        try {
            harness.controller.command(
                harness.owner("com.example.a"), "close", JSONObject().put("id", "w1")
            )
            fail("close must not affect another owner's window with the same id")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("Unknown window"))
        }
        assertFalse(harness.surfaces[1].closed)
    }

    @Test
    fun `audit closes windows of disabled plugins and prunes dead surfaces`() {
        val harness = Harness("com.example.a", "com.example.b")
        harness.open(owner = "com.example.a", id = "w1")
        harness.open(owner = "com.example.b", id = "w2")

        harness.enabled.remove("com.example.b")
        harness.surfaces[0].alive = false

        val closed = harness.controller.audit()

        assertEquals(1, closed)
        assertTrue(harness.surfaces[1].closed)
        assertTrue(harness.surfaces[0].closed)
        val listAll = harness.controller.command(harness.owner("com.example.a"), "list", JSONObject()) as JSONArray
        assertEquals(0, listAll.length())
    }

    @Test
    fun `geometry validation rejects out-of-range sizes`() {
        val harness = Harness("com.example.plugin")
        for (invalid in listOf(15, 4097)) {
            try {
                harness.controller.command(
                    harness.owner("com.example.plugin"), "open",
                    JSONObject()
                        .put("id", "w$invalid")
                        .put("route", "demo")
                        .put("options", JSONObject().put("width", invalid))
                )
                fail("Expected IllegalArgumentException for width $invalid")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("width"))
            }
        }
        harness.controller.command(
            harness.owner("com.example.plugin"), "open",
            JSONObject()
                .put("id", "ok")
                .put("route", "demo")
                .put("options", JSONObject().put("width", 16).put("height", 4096))
        )
    }

    @Test
    fun `shallow merge helper overrides only patched keys`() {
        val base = JSONObject().put("a", 1).put("b", JSONObject().put("nested", true))
        val patch = JSONObject().put("b", "replaced")
        val merged = ToolPkgFloatingWindowController.shallowMerge(base, patch)

        assertEquals(1, merged.getInt("a"))
        assertEquals("replaced", merged.get("b"))
    }

    @Test fun revokeClosesHiddenAndVisibleWindowsWithoutWaitingForAudit() {
        val h = Harness("demo", "other")
        val old = h.owner("demo")
        val posts = mutableListOf<ToolPkgRuntimeOwner>()
        repeat(2) { old.watchWindows { posts.add(it) } }
        h.open("demo", "pen")
        h.open("demo", "panel")
        h.open("other", "pen")
        val id = JSONObject().put("id", "pen")
        h.controller.command(old, "hide", id)
        repeat(2) { old.revoke() }
        assertEquals(listOf(old), posts)
        assertThrows(IllegalStateException::class.java) { old.watchWindows { fail() } }
        assertThrows(IllegalStateException::class.java) { h.controller.command(old, "show", id) }
        assertThrows(IllegalStateException::class.java) {
            h.controller.command(old, "set", JSONObject().put("id", "pen").put("content", JSONObject().put("route", "demo")))
        }
        // 新容器先打开同名窗口，迟到的旧清理任务也不能关闭它。
        val fresh = ToolPkgRuntimeOwner("demo")
        h.controller.command(fresh, "open", JSONObject().put("id", "pen").put("route", "demo"))
        repeat(2) { h.controller.closeRevoked(posts.single()) }
        assertEquals(listOf(1, 1, 0, 0), h.surfaces.map { it.closeCount })
        assertTrue(h.controller.surface(fresh, id, true) === h.surfaces.last())
        assertTrue(h.controller.surface(h.owner("other"), id, true) === h.surfaces[2])
    }

    @Test fun staleGeometryAndFocusAreRejectedAfterReopen() {
        val h = Harness("demo")
        val owner = h.owner("demo")
        val request = JSONObject().put("id", "pen")
        h.open("demo", "pen")
        val old = h.surfaces.single()
        h.controller.command(owner, "close", request)
        h.open("demo", "pen")
        h.controller.reportGeometry(owner, h.surfaces.last(), 10, 20)
        h.controller.reportGeometry(owner, old, 80, 90)
        val info = (h.controller.command(owner, "list", JSONObject()) as JSONArray).getJSONObject(0)
        assertEquals(10, info.getJSONObject("options").getInt("x"))
        assertThrows(IllegalStateException::class.java) {
            h.controller.command(owner, "close", request, expectedSurface = old)
        }
        assertFalse(h.surfaces.last().closed)
    }

    @Test fun revokeWhileOpeningDiscardsTheResult() {
        val owner = ToolPkgRuntimeOwner("demo")
        val surface = FakeSurface("pen")
        val controller = ToolPkgFloatingWindowController(
            surfaceFactory = ToolPkgFloatingWindowSurfaceFactory { _, _, _, _, _ -> owner.revoke(); surface },
            capabilitiesProvider = { JSONObject() }, requestPermissionAction = { false },
            enabledOwnersProvider = { setOf("demo") },
        )
        assertThrows(IllegalStateException::class.java) {
            controller.command(owner, "open", JSONObject().put("id", "pen").put("route", "demo"))
        }
        assertEquals(1, surface.closeCount)
        assertFalse(controller.hasWindows())
    }

    @Test fun captureSurfaceRequiresOwnerAndVisibleWindow() {
        val h = Harness("demo")
        val request = JSONObject().put("id", "win")
        h.open("demo", "win")
        assertTrue(h.controller.surface(h.owner("demo"), request, true) === h.surfaces.single())
        assertTrue(runCatching { h.controller.surface(h.owner("other"), request, true) }.isFailure)
        h.controller.command(h.owner("demo"), "hide", request)
        assertNull(h.controller.surface(h.owner("demo"), request, true))
        h.controller.command(h.owner("demo"), "close", request)
        assertTrue(runCatching { h.controller.surface(h.owner("demo"), request, false) }.isFailure)
    }

    @Test fun setSerializesUpdatesWithoutRequestingOrEscalatingPermissions() {
        val h = Harness("demo")
        val content = JSONObject().put("route", "panel")
        val request = JSONObject().put("id", "same").put("content", content)
        fun set() = h.controller.command(h.owner("demo"), "set", request)
        h.granted = false
        assertEquals("permission_required", set())
        assertTrue(h.surfaces.isEmpty())
        h.granted = true
        content.put("applicationOnly", true)
        assertEquals("unsupported", set())
        assertTrue(h.surfaces.isEmpty())
        content.remove("applicationOnly")
        assertEquals("shown", set())
        h.controller.command(h.owner("demo"), "hide", request)
        content.put("state", JSONObject().put("counter", 1))
        assertEquals("shown", set())
        assertEquals(1, h.surfaces.single().shown)
        assertEquals(1, h.surfaces.single().updatedStates.last().getInt("counter"))
        content.put("state", JSONObject().put("text", JSONObject.NULL))
        assertEquals("shown", set())
        val surface = h.surfaces.single()
        assertEquals(1, surface.updatedStates.last().getInt("counter"))
        assertFalse(surface.statePatches.last().has("counter"))
        assertEquals(JSONObject.NULL, surface.statePatches.last().get("text"))
        content.put("route", "other")
        assertEquals("unsupported", set())
        assertFalse(h.surfaces.single().closed)
        request.put("content", JSONObject.NULL)
        repeat(2) { assertEquals("closed", set()) }
        assertTrue(h.surfaces.single().closed)
    }
}
