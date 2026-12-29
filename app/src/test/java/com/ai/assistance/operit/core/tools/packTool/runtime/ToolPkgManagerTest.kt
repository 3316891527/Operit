package com.ai.assistance.operit.core.tools.packTool.runtime

import android.content.Context
import com.ai.assistance.operit.core.tools.javascript.JsEngine
import java.util.ArrayDeque
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

class ToolPkgManagerTest {
    @Test
    fun `execution context cannot be shared by different containers`() {
        val engine = mock<JsEngine>()
        val manager = createManager(engine)

        assertSame(
            engine,
            manager.getToolPkgExecutionEngine(
                contextKey = "toolpkg_main:package-a",
                containerPackageName = "package-a"
            )
        )

        assertThrows(IllegalStateException::class.java) {
            manager.getToolPkgExecutionEngine(
                contextKey = "toolpkg_main:package-a",
                containerPackageName = "package-b"
            )
        }
    }

    @Test
    fun `destroying container releases every owned context only`() {
        val mainEngine = mock<JsEngine>()
        val xmlEngine = mock<JsEngine>()
        val otherEngine = mock<JsEngine>()
        val manager = createManager(mainEngine, xmlEngine, otherEngine)

        manager.getToolPkgExecutionEngine("toolpkg_main:package-a", "package-a")
        manager.getToolPkgExecutionEngine("toolpkg_xml_render:package-a:screen:node", "package-a")
        manager.getToolPkgExecutionEngine("toolpkg_main:package-b", "package-b")

        manager.destroyToolPkgExecutionEngines("package-a")

        assertNull(manager.findToolPkgExecutionEngine("toolpkg_main:package-a"))
        assertNull(manager.findToolPkgExecutionEngine("toolpkg_xml_render:package-a:screen:node"))
        assertSame(otherEngine, manager.findToolPkgExecutionEngine("toolpkg_main:package-b"))
        verify(mainEngine).destroy()
        verify(xmlEngine).destroy()
        verify(otherEngine, never()).destroy()
    }

    @Test
    fun `stale context release does not destroy replacement engine`() {
        val previousEngine = mock<JsEngine>()
        val replacementEngine = mock<JsEngine>()
        val manager = createManager(previousEngine, replacementEngine)
        val contextKey = "toolpkg_xml_render:package-a:screen:node"

        manager.getToolPkgExecutionEngine(contextKey, "package-a")
        manager.releaseToolPkgExecutionEngine(contextKey, previousEngine)
        manager.getToolPkgExecutionEngine(contextKey, "package-a")

        manager.releaseToolPkgExecutionEngine(contextKey, previousEngine)

        assertSame(replacementEngine, manager.findToolPkgExecutionEngine(contextKey))
        verify(previousEngine).destroy()
        verify(replacementEngine, never()).destroy()
    }

    @Test
    fun `releasing one of multiple context leases keeps the engine active`() {
        val engine = mock<JsEngine>()
        val manager = createManager(engine)
        val contextKey = "toolpkg_xml_render:package-a:screen:node"

        val firstLease = manager.acquireToolPkgExecutionEngine(contextKey, "package-a")
        val secondLease = manager.acquireToolPkgExecutionEngine(contextKey, "package-a")

        manager.releaseToolPkgExecutionEngine(contextKey, firstLease)

        assertSame(engine, manager.findToolPkgExecutionEngine(contextKey))
        verify(engine, never()).destroy()

        manager.releaseToolPkgExecutionEngine(contextKey, secondLease)

        assertNull(manager.findToolPkgExecutionEngine(contextKey))
        verify(engine).destroy()
    }

    @Test
    fun `destroy closes registry and rejects later acquisition`() {
        val engine = mock<JsEngine>()
        val manager = createManager(engine)
        manager.getToolPkgExecutionEngine("toolpkg_main:package-a", "package-a")

        manager.destroy()

        verify(engine).destroy()
        assertThrows(IllegalStateException::class.java) {
            manager.getToolPkgExecutionEngine("toolpkg_main:package-a", "package-a")
        }
    }

    @Test
    fun `window identity survives page release but not disable replacement or shutdown`() {
        val main = mock<JsEngine>()
        val page = mock<JsEngine>()
        val next = mock<JsEngine>()
        val other = mock<JsEngine>()
        val manager = createManager(main, page, other, next)
        fun bound(engine: JsEngine): ToolPkgRuntimeOwner {
            val owner = argumentCaptor<ToolPkgRuntimeOwner>()
            verify(engine).bindToolPkgOwner(owner.capture())
            return owner.firstValue
        }
        manager.getToolPkgExecutionEngine("main", "demo")
        val old = bound(main)
        val posts = mutableListOf<ToolPkgRuntimeOwner>()
        old.watchWindows { posts.add(it) }
        manager.acquireToolPkgExecutionEngine("page", "demo", old)
        assertSame(old, bound(page))
        manager.releaseToolPkgExecutionEngine("page", page)
        assertTrue(old.active)
        assertTrue(posts.isEmpty())
        manager.getToolPkgExecutionEngine("other", "other")
        val otherOwner = bound(other)
        manager.destroyToolPkgExecutionEngines("demo")
        assertFalse(old.active)
        assertTrue(otherOwner.active)
        assertEquals(listOf(old), posts)
        assertThrows(IllegalStateException::class.java) {
            manager.acquireToolPkgExecutionEngine("page", "demo", old)
        }
        manager.getToolPkgExecutionEngine("main", "demo")
        val fresh = bound(next)
        assertTrue(fresh.active)
        assertThrows(IllegalStateException::class.java) {
            manager.acquireToolPkgExecutionEngine("main", "demo", old)
        }
        fresh.watchWindows { posts.add(it) }
        manager.destroy()
        assertFalse(fresh.active)
        assertFalse(otherOwner.active)
        assertEquals(listOf(old, fresh), posts)
    }

    @Test
    fun suspensionRevokesLeasesAndNativeAccessWithoutIssuingNativeEngines() {
        val main = mock<JsEngine>()
        val page = mock<JsEngine>()
        val next = mock<JsEngine>()
        val manager = createManager(main, page, next)
        manager.publishAdmission(setOf("demo"), setOf("native"))
        val old = manager.dependencyOwner("demo")
        val native = manager.dependencyOwner("native")
        assertSame(old, manager.activeOwners.value["demo"])
        assertNull(manager.activeOwners.value["native"])
        assertNull(manager.tryAcquirePage("other", native))
        val closed = mutableListOf<ToolPkgRuntimeOwner>()
        old.watchWindows { closed.add(it) }
        manager.getToolPkgExecutionEngine("main", "demo", old)
        manager.acquireToolPkgExecutionEngine("page", "demo", old)
        assertThrows(IllegalStateException::class.java) { manager.getToolPkgExecutionEngine("x", "native") }
        val retired = manager.publishAdmission(emptySet())
        assertNull(manager.tryAcquirePage("obsolete", old))
        assertTrue(manager.activeOwners.value.isEmpty())
        assertEquals(setOf(main, page), retired.toSet())
        assertEquals(listOf(old), closed)
        assertFalse(native.active)
        assertNull(manager.findToolPkgExecutionEngine("main"))
        assertThrows(IllegalStateException::class.java) { manager.getToolPkgExecutionEngine("main", "demo") }
        assertThrows(UnsupportedOperationException::class.java) { manager.dependencyOwner("native") }
        retired.forEach { it.destroy() }
        manager.publishAdmission(setOf("demo"), setOf("native"))
        assertFalse(native === manager.dependencyOwner("native"))
        assertNull(manager.tryAcquirePage("main", old))
        assertFalse(old === manager.activeOwners.value["demo"])
        assertThrows(IllegalStateException::class.java) { manager.getToolPkgExecutionEngine("main", "demo", old) }
        assertSame(next, manager.getToolPkgExecutionEngine("main", "demo"))
        manager.releaseToolPkgExecutionEngine("main", main)
        assertSame(next, manager.findToolPkgExecutionEngine("main"))
        verify(main).destroy()
        verify(page).destroy()
    }

    private fun createManager(vararg engines: JsEngine): ToolPkgManager {
        val availableEngines = ArrayDeque(engines.toList())
        return ToolPkgManager(mock<Context>()) {
            availableEngines.removeFirst()
        }.also { it.publishAdmission(setOf("package-a", "package-b", "demo", "other")) }
    }
}
