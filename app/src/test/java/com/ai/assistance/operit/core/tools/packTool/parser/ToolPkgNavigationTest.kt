package com.ai.assistance.operit.core.tools.packTool.parser

import com.ai.assistance.operit.core.tools.LocalizedText
import com.ai.assistance.operit.core.tools.javascript.JsToolPkgRegistrationSession
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPkgNavigationTest {
    private val route = ToolPkgUiRouteRuntime(
        "control", "toolpkg:demo:ui:control", "compose_dsl", "main.js", LocalizedText.of("control"), screenExport = "panel"
    )
    private val toolbox = """{"id":"control","route":"${route.routeId}","surface":"toolbox"}"""
    private val sidebar = """{"id":"show","action":"open","surface":"main_sidebar_plugins","order":4}"""

    private fun bind(contract: ToolPkgApiContract, vararg entries: String): List<ToolPkgNavigationEntryRuntime> {
        val parsed = ToolPkgMainRegistrationScriptParser.parseRegistration("demo", "main.js", contract) {
            val session = JsToolPkgRegistrationSession()
            session.begin()
            try {
                session.appendUiRoute("""{"id":"control","screen":"main.js","screenExport":"panel"}""")
                entries.forEach(session::appendNavigationEntry)
                session.finish(null)
            } finally {
                session.end()
            }
        }
        require(parsed is ToolPkgMainRegistrationParseResult.Success) { parsed.toString() }
        return bindToolPkgNavigation(contract, "demo", parsed.registration.navigationEntries, listOf(route))
    }

    @Test
    fun bothV2ContractsBindToolboxPageAndSidebarCallbackWithoutExecutingEither() {
        for (contract in listOf(ToolPkgApiContract.V200, ToolPkgApiContract.V201)) {
            val (page, action) = bind(contract, toolbox, sidebar)
            assertEquals("package_details", page.surface)
            assertEquals(route.routeId, page.routeId)
            assertEquals("main_sidebar_plugins", action.surface)
            assertEquals("open", action.action?.function)
            assertEquals(4, action.order)
        }
    }

    @Test
    fun detailsSelectsOnlyTheDeclaredPageEvenWhenSeveralPagesShareTheFile() {
        val pet = route.copy(id = "pet", routeId = "toolpkg:demo:ui:pet", screenExport = "pet")
        val entries = bind(ToolPkgApiContract.V200, sidebar, toolbox)
        val result = selectPackageDetailsRoutes(listOf(pet, route), entries, "compose_dsl")
        assertEquals(listOf("panel"), result.map { it.screenExport })
        assertTrue(selectPackageDetailsRoutes(listOf(route), entries, "unsupported").isEmpty())
        val legacy = pet.copy(registeredAsUiModule = true)
        assertEquals(listOf(legacy), selectPackageDetailsRoutes(listOf(legacy, route), emptyList(), "compose_dsl"))
    }

    @Test
    fun headerListsIndependentScreensInRegistrationOrderWithoutExpandingTheConfigCard() {
        fun page(id: String) = route.copy(id = id, routeId = "toolpkg:demo:ui:$id", screenExport = id)
        val pages = listOf(route, page("pet"), page("bubble"), page("workshop"))
        for (contract in listOf(ToolPkgApiContract.V200, ToolPkgApiContract.V201)) {
            val entries = bind(contract, sidebar, toolbox)
            assertEquals(listOf(route), selectPackageDetailsRoutes(pages, entries, "compose_dsl"))
            val available = selectStandaloneRoutes(pages, entries, "compose_dsl")
            assertEquals(pages, available)
            assertEquals(listOf("panel", "pet", "bubble", "workshop"), available.map { it.screenExport })
        }
    }

    @Test
    fun workspaceOnlyPagesAreNotLaunchedWithoutTheirRequiredHost() {
        for (surface in listOf("workspace", "workspace_file", "workspace_home")) {
            val workspace = ToolPkgNavigationEntryRuntime("work", route.routeId, surface, route.title)
            val callback = ToolPkgNavigationEntryRuntime(
                "action", route.routeId, "app_bar", route.title, action = ToolPkgNavigationActionHookRuntime("act")
            )
            assertTrue(selectStandaloneRoutes(listOf(route), listOf(workspace, callback), "compose_dsl").isEmpty())
            for (publicSurface in listOf("package_details", "main_sidebar_plugins", "app_bar")) {
                val page = callback.copy(id = "open", surface = publicSurface, action = null)
                val result = selectStandaloneRoutes(listOf(route), listOf(workspace, page, page.copy(id = "again")), "compose_dsl")
                assertEquals(listOf(route), result)
            }
        }
    }

    @Test
    fun standaloneRouteDoesNotRequireAToolboxEntryAndKeepsItsOwnIdentity() {
        val other = route.copy(id = "second", routeId = "toolpkg:demo:ui:second", runtime = "unknown")
        val page = route.copy(keepAlive = true)
        assertEquals(page, selectStandaloneRoutes(listOf(other, page), emptyList(), "compose_dsl").single())
        assertTrue(selectStandaloneRoutes(listOf(other), emptyList(), "compose_dsl").isEmpty())
        assertTrue(selectPackageDetailsRoutes(listOf(page), emptyList(), "compose_dsl").isEmpty())
    }

    @Test
    fun sdkObjectAndKongStringCaptureReferToTheSameCallback() {
        val nested = sidebar.replace("\"open\"", """{"function":"open"}""")
        assertEquals(bind(ToolPkgApiContract.V200, sidebar), bind(ToolPkgApiContract.V200, nested))
    }

    @Test
    fun allLegacyContractsStillIgnoreRetiredToolboxAndKeepDetails() {
        for (contract in ToolPkgApiContract.entries.filterNot { it.isV2 }) {
            val details = toolbox.replace("toolbox", "package_details")
            val result = bind(contract, """{"surface":"toolbox"}""", details, sidebar)
            assertEquals(listOf("package_details", "main_sidebar_plugins"), result.map { it.surface })
            assertThrows(IllegalArgumentException::class.java) { bind(contract, toolbox.replace("toolbox", "app_bar")) }
        }
    }

    private val positions = listOf(
        "app_bar", "chat_attachments", "chat_sidebar_tabs", "chat_input_menu", "chat_input_menu_sections",
        "chat_message_after", "workspace", "workspace_file", "workspace_home"
    )

    @Test
    fun bothV2ContractsBindAllNineHostsWithoutAddingDetailPages() {
        val params = """{"extensions":["docx","tar.gz","c-x"],"opaque":[null,false,2.5,"9223372036854775807"]}"""
        val entries = positions.mapIndexed { index, surface ->
            """{"id":"item$index","route":"${route.routeId}","surface":"$surface","params":$params,"order":-4,"icon":"List"}"""
        }
        for (contract in listOf(ToolPkgApiContract.V200, ToolPkgApiContract.V201)) {
            val result = bind(contract, *entries.toTypedArray())
            assertEquals(positions, result.map { it.surface })
            assertEquals(positions, result.map { it.mount?.host?.surface })
            assertTrue(selectPackageDetailsRoutes(listOf(route), result, "compose_dsl").isEmpty())
            for (entry in result) {
                val mount = requireNotNull(entry.mount)
                assertEquals("panel", mount.page?.screenExport)
                assertEquals(Json.parseToJsonElement(params), mount.params)
                assertEquals("List", entry.icon)
                assertEquals(-4, entry.order)
            }
        }
    }

    @Test
    fun onlyAppBarAllowsAnActionAndAttachmentsNeverExecuteAnAction() {
        val action = sidebar.replace("main_sidebar_plugins", "app_bar")
        val result = bind(ToolPkgApiContract.V201, action).single()
        assertEquals(ToolPkgNavigationHost.APP_BAR, result.mount?.host)
        assertEquals("open", result.action?.function)
        assertNull(result.mount?.page)
        for (surface in positions.drop(1)) {
            val invalid = action.replace("app_bar", surface).dropLast(1) + """, "route":"${route.routeId}"}"""
            assertThrows(IllegalArgumentException::class.java) { bind(ToolPkgApiContract.V201, invalid) }
        }
    }

    @Test
    fun invalidExtensionsAndMisspelledSurfacesCannotCommitOtherEntries() {
        val file = toolbox.replace("toolbox", "workspace_file")
        for (params in listOf("{}", "null", "[]", """{"extensions":[]}""", """{"extensions":[1]}""",
            """{"extensions":["PDF"]}""", """{"extensions":[".pdf"]}""", """{"extensions":["pdf","pdf"]}""",
            """{"extensions":["a/b"]}""", """{"extensions":["tar..gz"]}""")) {
            val invalid = file.dropLast(1) + """, "params":$params}"""
            assertThrows(IllegalArgumentException::class.java) { bind(ToolPkgApiContract.V200, sidebar, invalid) }
        }
        for (invalid in listOf(file, toolbox.replace("toolbox", "APP_BAR"), toolbox.replace("toolbox", " app_bar"),
            toolbox.replace("toolbox", "chat_attachments "), toolbox.replace("toolbox", "app_bar").replace("demo:ui", "other:ui"))) {
            assertThrows(IllegalArgumentException::class.java) { bind(ToolPkgApiContract.V201, sidebar, invalid) }
        }
        assertEquals(1, bind(ToolPkgApiContract.V201, sidebar).size)
    }

    @Test
    fun foreignOwnedPageAndWrongRuntimeAreRejectedEvenWhenDeclaredLocally() {
        val registration = ToolPkgRegisteredNavigationEntry("item", route.routeId, "chat_message_after", route.title)
        for (invalid in listOf(route.copy(routeId = "toolpkg:other:ui:control"), route.copy(runtime = "unknown"))) {
            assertThrows(IllegalArgumentException::class.java) {
                bindToolPkgNavigation(ToolPkgApiContract.V201, "demo",
                    listOf(registration.copy(routeId = invalid.routeId)), listOf(invalid))
            }
        }
    }

    @Test
    fun embeddedRegistrationUsesOnlyRoutesFromEarlierInThisSession() {
        val session = JsToolPkgRegistrationSession()
        val item = toolbox.replace("toolbox", "chat_message_after")
        fun capture(register: () -> Unit) = ToolPkgMainRegistrationScriptParser.parseRegistration(
            "demo", "main.js", ToolPkgApiContract.V201
        ) {
            session.begin()
            try { register(); session.finish(null) } finally { session.end() }
        }
        val page = """{"id":"control","screen":"main.js"}"""
        val ok = capture { session.appendUiModule(page); session.appendNavigationEntry(item) }
        assertTrue(ok is ToolPkgMainRegistrationParseResult.Success)
        // 错误回执会走系统日志，纯 JVM 用例只暂时关闭这一输出并恢复现场。
        val original = AppLogger.enableSystemLog
        AppLogger.enableSystemLog = false
        try {
            val late = capture { session.appendNavigationEntry(item); session.appendUiRoute(page) }
            assertTrue(late is ToolPkgMainRegistrationParseResult.Failure)
        } finally {
            AppLogger.enableSystemLog = original
        }
        val clean = capture { session.appendNavigationEntry(sidebar) } as ToolPkgMainRegistrationParseResult.Success
        assertEquals(listOf("show"), clean.registration.navigationEntries.map { it.id })
    }

    @Test
    fun paramsActionsUnknownSurfacesDuplicateAndMissingRoutesDoNotCommitPartialResults() {
        for (invalid in listOf(
            toolbox.replace("toolbox", "package_details"), toolbox.replace("toolbox", "unknown"),
            toolbox.replace("demo:ui", "other:ui"), toolbox.replace("demo:ui", "DEMO:ui"),
            toolbox.replace("\"id\":\"control\"", "\"id\":\"SHOW\""),
            toolbox.dropLast(1) + """, "params":{"mode":"pick"}}""",
            toolbox.dropLast(1) + """, "action":"open"}"""
        )) {
            assertThrows(IllegalArgumentException::class.java) { bind(ToolPkgApiContract.V200, sidebar, invalid) }
        }
    }
}
