package com.ai.assistance.operit.core.tools.packTool.parser

import com.ai.assistance.operit.core.tools.javascript.JsToolPkgRegistrationSession
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgManifestRequirement
import com.ai.assistance.operit.util.logging.AppLogger
import org.junit.Assert.*
import org.junit.Test

class ToolPkgV2ExtensionsTest {
    private fun capture(contract: ToolPkgApiContract, register: JsToolPkgRegistrationSession.() -> Unit) =
        ToolPkgMainRegistrationScriptParser.parseRegistration("demo", "main.js", contract) {
            val session = JsToolPkgRegistrationSession()
            session.begin()
            try { session.register(); session.finish(null) } finally { session.end() }
        }

    private fun panel(id: String, order: Int) = """{"kind":"registerChatComposerSlot","definition":{"id":"$id","screen":"dist/panel.js","screenExport":"panel","order":$order,"keepAlive":true,"slot":"above_input"}}"""

    @Test fun composerSlotsKeepNamedExportsAndDoNotBecomeRoutes() {
        for (version in listOf(ToolPkgApiContract.V200, ToolPkgApiContract.V201)) {
            val parsed = capture(version) {
                appendV2Extension(panel("agents", 20))
                appendV2Extension(panel("goal", -100))
            } as ToolPkgMainRegistrationParseResult.Success
            val slots = parsed.registration.extensions.slots
            assertEquals(listOf("goal", "agents"), slots.map { it.id })
            assertTrue(slots.all { it.keepAlive && it.screenExport == "panel" })
            assertTrue(parsed.registration.uiRoutes.isEmpty())
        }
    }

    @Test fun invalidDuplicateAndLegacySlotsFailBeforeDispatch() {
        // 负例会记录解析失败；纯 JVM 没有 Android 系统日志，保留真实解析与错误断言。
        val original = AppLogger.enableSystemLog
        AppLogger.enableSystemLog = false
        try {
            val slot = panel("goal", 0)
            assertTrue(capture(ToolPkgApiContract.FLOATING) { appendV2Extension(slot) } is ToolPkgMainRegistrationParseResult.Failure)
            assertTrue(capture(ToolPkgApiContract.V201) { repeat(2) { appendV2Extension(slot) } } is ToolPkgMainRegistrationParseResult.Failure)
            assertTrue(capture(ToolPkgApiContract.V201) { appendV2Extension(slot.replace("above_input", "unknown")) } is ToolPkgMainRegistrationParseResult.Failure)
        } finally {
            AppLogger.enableSystemLog = original
        }
    }

    @Test fun dependencyRequiresAnExactDeclarationAndCompatibleVersion() {
        val parsed = capture(ToolPkgApiContract.V201) {
            appendV2Extension("""{"kind":"registerApi","definition":{"name":"agents.request","function":"send"}}""")
        } as ToolPkgMainRegistrationParseResult.Success
        val declared = listOf(ToolPkgManifestRequirement("agents", "", "0.1.4"))
        fun lookup(target: String, version: String, method: String = "agents.request") =
            resolveDependencyHandler("caller", declared, target, version, parsed.registration.extensions, method)
        assertEquals("send", lookup("agents", "0.1.4").function)
        assertThrows(SecurityException::class.java) { lookup("other", "0.1.4") }
        assertThrows(IllegalArgumentException::class.java) { lookup("agents", "0.1.3") }
        assertThrows(UnsupportedOperationException::class.java) { lookup("agents", "0.1.4", "send") }
    }

    @Test fun accountCallbacksAreNotKeyProviders() {
        val item = """{"id":"account","displayNames":{"zh":"账号"},"category":"vendor","defaultEndpoint":"https://example.invalid",
            "listModels":{"function":"list"},"sendMessage":{"function":"send"},"testConnection":{"function":"check"},
            "calculateInputTokens":{"function":"count"},"usage":{"function":"usage"},"checkin":{"function":"sign"},
            "authMethods":[{"id":"login","kind":"oauth","label":"Login","start":{"function":"start"},"complete":{"function":"finish"}}]}"""
        fun read(version: ToolPkgApiContract) = (capture(version) { appendAiProvider(item) } as ToolPkgMainRegistrationParseResult.Success)
            .registration.aiProviders.single().extras
        val extras = requireNotNull(read(ToolPkgApiContract.V201))
        assertTrue(extras.requiresAuthHost)
        assertEquals("账号", extras.displayNames["zh"])
        assertEquals("finish", extras.authMethods.single().callbacks["complete"]?.function)
        assertEquals("usage", extras.usage?.function)
        assertEquals("sign", extras.checkin?.function)
        assertNull(read(ToolPkgApiContract.FLOATING))
    }
}
