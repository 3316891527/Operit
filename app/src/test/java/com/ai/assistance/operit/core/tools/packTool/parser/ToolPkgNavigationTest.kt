package com.ai.assistance.operit.core.tools.packTool.parser

import com.ai.assistance.operit.core.tools.LocalizedText
import com.ai.assistance.operit.core.tools.javascript.JsToolPkgRegistrationSession
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import org.junit.Assert.assertEquals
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
                entries.forEach(session::appendNavigationEntry)
                session.finish(null)
            } finally {
                session.end()
            }
        }
        require(parsed is ToolPkgMainRegistrationParseResult.Success) { parsed.toString() }
        return bindToolPkgNavigation(contract, parsed.registration.navigationEntries, listOf(route))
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

    @Test
    fun unmountedSurfacesAreNotSilentlyDroppedOrRedirected() {
        for (surface in listOf("app_bar", "chat_attachments", "chat_sidebar_tabs", "chat_input_menu",
            "chat_input_menu_sections", "chat_message_after", "workspace", "workspace_file", "workspace_home")) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                bind(ToolPkgApiContract.V201, sidebar, toolbox.replace("toolbox", surface))
            }
            assertTrue(error.message.orEmpty().contains("needs a UI host: $surface"))
        }
        assertEquals(1, bind(ToolPkgApiContract.V201, sidebar).size)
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
