package com.ai.assistance.operit.core.tools.packTool.parser

import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.core.tools.LocalizedText
import com.ai.assistance.operit.core.tools.javascript.JsToolPkgRegistrationSession
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPkgArchivePlanTest {
    @Test fun suspendsIsExactV2MetadataNotACustomFieldOrLegacyFlag() {
        fun raw(value: String) = """{$declared,"main":"main.js","requires":[{"id":"lib"}],"suspends":$value}"""
        val good = raw("""["a","b"]""")
        assertEquals(listOf("a", "b"), inspect(good, "main.js").suspends)
        assertEquals("{}", decodeArchiveManifest(good).manifestFields)
        assertTrue(decodeArchiveManifest("""{"toolpkg_id":"old","suspends":false}""").suspends.isEmpty())
        for (bad in listOf("null", "false", "{}", "[1]", "[null]", "[true]", """[" "]""", """[" a"]""",
            """["a "]""", """["a","a"]""", """["demo"]""", """["lib"]""")) {
            assertThrows(IllegalArgumentException::class.java) { decodeArchiveManifest(raw(bad)) }
        }
    }

    @Test fun onlyV2CustomFieldsReachManifestHandlers() {
        val doc = """{"toolpkg_id":"test.pkg","api_version":"2.0.1","requires":[{"id":"handler"}],
          "custom":{"n":2},"workflow_templates":[],"public_api":"private.json"}"""
        val fields = org.json.JSONObject(decodeArchiveManifest(doc).manifestFields)
        assertEquals(2, fields.length())
        assertEquals(2, fields.getJSONObject("custom").getInt("n"))
        assertTrue(fields.has("workflow_templates"))
        assertEquals("{}", decodeArchiveManifest("""{"toolpkg_id":"old","custom":1}""").manifestFields)
    }

    private fun <T> archive(manifest: String, vararg entries: String, block: (ZipFile) -> T): T {
        val zip = File.createTempFile("toolpkg-layout-", ".zip")
        try {
            ZipOutputStream(zip.outputStream()).use { output ->
                for (path in listOf("manifest.json") + entries) {
                    output.putNextEntry(ZipEntry("wrapper/$path"))
                    output.write(if (path == "manifest.json") manifest.toByteArray() else byteArrayOf(1))
                    output.closeEntry()
                }
            }
            return ZipFile(zip).use(block)
        } finally {
            zip.delete()
        }
    }

    private fun inspect(manifest: String, vararg entries: String) =
        archive(manifest, *entries) { ToolPkgArchiveParser.inspectArchive(it) }

    private val theme = """{"id":"moss","path":"moss/theme.json","preview":"moss/preview.png"}"""
    private val declared = "\"toolpkg_id\":\"demo\",\"api_version\":\"2.0.0\""

    @Test
    fun inspectThemeAndResourcePackagesWithoutExecuting() {
        val plan = inspect("""{$declared,"themes":[$theme]}""", "moss/theme.json", "moss/preview.png")
        assertEquals(ToolPkgApiContract.V200, plan.contract)
        assertNull(plan.mainEntry)
        assertEquals(ToolPkgArchiveKind.EXCLUDED_THEME_ONLY, plan.kind)
        assertEquals(mapOf("moss" to "wrapper/moss/theme.json"), plan.themeEntries)
        val resource = inspect("""{$declared,"resources":[{"key":"doc","path":"doc.txt"}]}""", "doc.txt")
        assertNull(resource.mainEntry)
        assertEquals(ToolPkgArchiveKind.RESOURCES, resource.kind)
        val mixed = inspect("""{$declared,"themes":[$theme],"main":"main.js"}""", "main.js", "moss/theme.json", "moss/preview.png")
        assertEquals(ToolPkgArchiveKind.SCRIPT, mixed.kind)
        assertTrue(resource.themeEntries.isEmpty())
    }

    @Test
    fun logoIsNotAnIndependentResourceButAnotherAssetIs() {
        val logo = """{"key":"icon","path":"resources/logo.svg","mime":"image/svg+xml"}"""
        val doc = """{"key":"doc","path":"doc.txt"}"""
        fun classify(resources: String) = inspect(
            """{$declared,"themes":[$theme],"logo":"icon","resources":[$resources]}""",
            "moss/theme.json", "moss/preview.png", "resources/logo.svg", "doc.txt"
        ).kind
        assertEquals(ToolPkgArchiveKind.EXCLUDED_THEME_ONLY, classify(logo))
        assertEquals(ToolPkgArchiveKind.RESOURCES, classify("$logo,$doc"))
        assertEquals(ToolPkgArchiveKind.RESOURCES, inspect("""{$declared,"resources":[$logo]}""", "resources/logo.svg").kind)
    }

    @Test
    fun rejectIncompleteOrConflictingDeclarations() {
        val invalid = listOf(
            """{$declared}""",
            """{$declared,"themes":[$theme,$theme]}""",
            """{$declared,"themes":[$theme],"public_api":"api.ts"}""",
            """{$declared,"themes":[$theme],"subpackages":[{"id":"x","entry":"a.js"}]}""",
            """{$declared,"themes":[$theme],"main":"missing.js"}""",
            """{$declared,"main":"/a.js"}""",
            """{$declared,"main":"../a.js"}""",
            """{$declared,"main":"a.js","public_api":"a.js"}""",
            """{$declared,"resources":[{"key":"doc","path":"absent.txt"}]}"""
        )
        for (manifest in invalid) {
            assertThrows(manifest, IllegalArgumentException::class.java) {
                inspect(manifest, "moss/theme.json", "moss/preview.png", "api.ts", "a.js")
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            inspect("""{$declared,"themes":[$theme]}""", "moss/theme.json")
        }
    }

    @Test
    fun scriptHasExactContractAndOptionalDependencyDescriptionOnlyOnV2() {
        val spec = """{"toolpkg_id":"demo","api_version":"2.0.1","main":"a.js","requires":[{"id":"base"}],"public_api":"api.ts"}"""
        val plan = inspect(spec, "a.js", "api.ts")
        assertEquals(ToolPkgApiContract.V201, plan.contract)
        assertEquals("wrapper/a.js", plan.mainEntry)
        assertEquals("wrapper/api.ts", plan.publicApiEntry)
        assertEquals("", plan.requirements.single().description)
        for (version in listOf("1.0.1", "1.1.0")) {
            assertThrows(IllegalArgumentException::class.java) { inspect(spec.replace("2.0.1", version), "a.js", "api.ts") }
        }
        assertThrows(IllegalArgumentException::class.java) {
            inspect("""{"toolpkg_id":"old","themes":[$theme]}""", "moss/theme.json", "moss/preview.png")
        }
    }

    @Test
    fun unknownMinorOrPatchDoesNotSelectAnotherContract() {
        for (api in listOf("2.0.2", "2.1.0", "3.0.0")) {
            val failure = assertThrows(IllegalArgumentException::class.java) {
                inspect("""{"toolpkg_id":"unknown","api_version":"$api","main":"main.js"}""", "main.js")
            }
            assertTrue(failure.message.orEmpty().contains("Unknown ToolPkg API contract: $api"))
        }
    }

    @Test
    fun legacyStillRequiresDescriptionAndIgnoresForeignExtensions() {
        val legacy = """{"toolpkg_id":"old","main":"main.js","public_api":42,"themes":"custom"}"""
        val plan = inspect(legacy, "main.js")
        assertEquals(ToolPkgApiContract.LEGACY, plan.contract)
        assertNull(plan.publicApiEntry)
        assertTrue(plan.themeEntries.isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            inspect("""{"toolpkg_id":"old","main":"a.js","requires":[{"id":"b","description":" "}]}""", "a.js")
        }
    }

    private fun load(zip: ZipFile, register: (String) -> ToolPkgMainRegistrationParseResult): ToolPkgLoadResult {
        val index = ToolPkgArchiveParser.buildZipEntryIndex(zip)
        return ToolPkgArchiveParser.parseToolPkgFromIndexedEntries(
            index, { ToolPkgArchiveParser.readZipEntryText(zip, index, it) },
            ToolPkgSourceType.EXTERNAL, "fixture.toolpkg", false,
            { _, _, _ -> error("不应执行子包") }, { _, _, _, api -> register(api) }, { _, message -> error(message) }
        )
    }

    @Test
    fun childMetadataInheritsTheValidatedContractBeforeMainRegistration() {
        for (api in listOf("1.0.0", "1.1.0", "2.0.0", "2.0.1")) {
            val manifest = """{"toolpkg_id":"parent","api_version":"$api","main":"main.js",
                "subpackages":[{"id":"child","entry":"tools.js"}]}"""
            archive(manifest, "main.js", "tools.js") { zip ->
                val index = ToolPkgArchiveParser.buildZipEntryIndex(zip)
                var parsed = false
                var registered = false
                val attempt = runCatching {
                    ToolPkgArchiveParser.parseToolPkgFromIndexedEntries(
                        index, { ToolPkgArchiveParser.readZipEntryText(zip, index, it) },
                        ToolPkgSourceType.EXTERNAL, "fixture.toolpkg", false,
                        { _, contract, _ ->
                            parsed = true
                            assertEquals(api, contract.version.toString())
                            decodeScriptPackageMetadata(org.json.JSONObject(
                                """{"name":"child","description":"tools","tools":[{"name":"shop_tools","parameters":[]}]}"""
                            ), contract)
                        },
                        { _, _, _, _ ->
                            registered = true
                            ToolPkgMainRegistrationParseResult.Success(ToolPkgMainRegistration())
                        },
                        { _, _ -> }
                    )
                }
                val v2 = api.startsWith("2.")
                val eligible = !v2 || BuildConfig.BUILD_TYPE == "debug"
                assertEquals(eligible, parsed)
                assertEquals(v2 && eligible, registered)
                assertEquals(v2 && eligible, attempt.isSuccess)
            }
        }
    }

    @Test
    fun preflightRecognizesBothTrialContractsButOnlyDebugReachesRegistration() {
        for (api in listOf("2.0.0", "2.0.1")) {
            archive("""{"toolpkg_id":"demo","api_version":"$api","main":"main.js"}""", "main.js") { zip ->
                assertEquals(api, ToolPkgArchiveParser.inspectArchive(zip).contract.version.toString())
                if (BuildConfig.BUILD_TYPE == "debug") {
                    val registered = mutableListOf<String>()
                    val loaded = load(zip) { version ->
                        registered += version
                        ToolPkgMainRegistrationParseResult.Success(ToolPkgMainRegistration())
                    }
                    assertEquals(listOf(api), registered)
                    assertEquals(api, loaded.containerRuntime.apiVersion)
                } else {
                    val failure = assertThrows(IllegalArgumentException::class.java) {
                        load(zip) { error("非 Debug 构建不应注册二代脚本") }
                    }
                    assertTrue(failure.message.orEmpty().contains("'$api' is not supported"))
                }
            }
        }
    }

    @Test
    fun unknownContractsNeverReachRegistration() {
        for (api in listOf("2.0.2", "2.1.0")) {
            archive("""{"toolpkg_id":"demo","api_version":"$api","main":"main.js"}""", "main.js") { zip ->
                val failure = assertThrows(IllegalArgumentException::class.java) {
                    load(zip) { error("未知契约不应进入注册阶段") }
                }
                assertTrue(failure.message.orEmpty().contains("'$api' is not supported"))
            }
        }
    }

    @Test
    fun unresolvedSecondRouteRejectsTheWholeResultAndDoesNotContaminateNextLoad() {
        archive("""{"toolpkg_id":"demo","main":"main.js"}""", "main.js", "pages.ui.js") { zip ->
            fun attempt(second: String): ToolPkgLoadResult = load(zip) {
                val routes = listOf("wrapper/pages.ui.js", second).mapIndexed { index, path ->
                    ToolPkgRegisteredUiRoute(
                        id = "page$index",
                        routeId = "toolpkg:demo:ui:page$index",
                        runtime = "compose_dsl",
                        screen = path,
                        title = LocalizedText.of("page"),
                        screenExport = "part$index"
                    )
                }
                ToolPkgMainRegistrationParseResult.Success(ToolPkgMainRegistration(uiRoutes = routes))
            }
            val failure = assertThrows(IllegalArgumentException::class.java) { attempt("wrapper/missing.js") }
            assertTrue(failure.message.orEmpty().contains("screen not found"))
            val clean = attempt("wrapper/pages.ui.js").containerRuntime
            assertEquals(listOf("part0", "part1"), clean.uiRoutes.map { it.screenExport })
        }
    }

    @Test
    fun registrationPreservesDifferentPageNamesAcrossReloads() {
        archive("""{"toolpkg_id":"demo","main":"main.js"}""", "main.js", "pages.ui.js") { zip ->
            repeat(2) {
                val loaded = load(zip) {
                    ToolPkgMainRegistrationScriptParser.parseRegistration("demo", "wrapper/main.js", ToolPkgApiContract.LEGACY) {
                        val session = JsToolPkgRegistrationSession()
                        session.begin()
                        try {
                            session.appendUiModule("""{"id":"config","screen":"wrapper/pages.ui.js","screenExport":"overview"}""")
                            session.appendUiRoute("""{"id":"more","route":"toolpkg:demo:ui:more","screen":"wrapper/pages.ui.js","screenExport":"details"}""")
                            session.appendChatMessageMenuItem("""{"id":"show","function":"show","senders":["ai"],"dialog":{"screen":"wrapper/pages.ui.js","screenExport":"prompt"}}""")
                            session.finish(null)
                        } finally {
                            session.end()
                        }
                    }
                }.containerRuntime
                assertEquals(listOf("overview", "details"), loaded.uiModules.map { it.screenExport })
                assertEquals(listOf("overview", "details"), loaded.uiRoutes.map { it.screenExport })
                assertEquals("prompt", loaded.chatMessageMenuItems.single().dialog?.screenExport)
            }
        }
    }

    @Test fun optionalDependenciesAreNotRequiredForLoading() {
        val plan = inspect("""{$declared,"main":"main.js","optional_requires":[{"id":"addon","min_version":"2.0.0"}]}""", "main.js")
        assertTrue(plan.requirements.isEmpty())
        assertEquals("addon", plan.optionalRequirements.single().id)
        assertEquals("2.0.0", plan.optionalRequirements.single().minVersion)
    }
}
