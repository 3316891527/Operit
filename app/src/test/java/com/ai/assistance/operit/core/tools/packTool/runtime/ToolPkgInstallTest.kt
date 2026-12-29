package com.ai.assistance.operit.core.tools.packTool.runtime

import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.core.tools.packTool.dependency.ToolPkgNativeDependencies
import com.ai.assistance.operit.core.tools.packTool.dependency.ToolPkgNativeMethod
import com.ai.assistance.operit.core.tools.packTool.dependency.ToolPkgNativeProvider
import com.ai.assistance.operit.core.tools.LocalizedText
import com.ai.assistance.operit.core.tools.ToolPackage
import com.ai.assistance.operit.core.tools.javascript.JsToolPkgRegistrationSession
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiVersion
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgMainRegistrationScriptParser
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgArchiveParser
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgLoadResult
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgMainRegistration
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgMainRegistrationParseResult
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgSourceType
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgSubpackageRuntime
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ToolPkgInstallTest {
    @get:Rule val temp = TemporaryFolder()
    private val directory by lazy { temp.newFolder("packages") }
    private val destination by lazy { File(directory, "original.toolpkg") }
    private val available = mutableMapOf<String, ToolPackage>()
    private val containers = mutableMapOf<String, ToolPkgContainerRuntime>()
    private val children = mutableMapOf<String, ToolPkgSubpackageRuntime>()
    private val enabled = mutableSetOf<String>()
    private val installer = ToolPkgInstall(available, containers, children, enabled)

    private fun archive(
        name: String = "demo",
        version: String = "1.0.0",
        ids: List<String> = listOf("old"),
        requires: String = "[]",
        api: String = "1.0.0",
        suspends: String = "[]",
    ): File {
        val source = File.createTempFile("download-", ".toolpkg", temp.root)
        val entries = ids.joinToString { """{"id":"$it","entry":"$it.js"}""" }
        val manifest = """{"toolpkg_id":"$name","main":"main.js","api_version":"$api","version":"$version","subpackages":[$entries],"requires":$requires,"suspends":$suspends}"""
        ZipOutputStream(source.outputStream()).use { zip ->
            fun entry(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            entry("manifest.json", manifest)
            entry("main.js", version)
            ids.distinct().filterNot { it == "missing" }.forEach { entry("$it.js", it) }
        }
        return source
    }

    // 只替代 JS 引擎；归档读取、清单解析、依赖校验和目标文件移动都走真实实现。
    private fun load(file: File): ToolPkgLoadResult = loadWithRegistration(file) { _, _ ->
        ToolPkgMainRegistrationParseResult.Success(ToolPkgMainRegistration())
    }

    private fun loadWithRegistration(
        file: File,
        register: (String, String) -> ToolPkgMainRegistrationParseResult
    ): ToolPkgLoadResult = ZipFile(file).use { zip ->
        val index = ToolPkgArchiveParser.buildZipEntryIndex(zip)
        ToolPkgArchiveParser.parseToolPkgFromIndexedEntries(
            index, { ToolPkgArchiveParser.readZipEntryText(zip, index, it) },
            ToolPkgSourceType.EXTERNAL, file.absolutePath, false,
            { script, _, _ -> ToolPackage(name = script, description = LocalizedText.of(script), tools = emptyList()) },
            { _, owner, _, api -> register(owner, api) },
            { _, _ -> }
        )
    }

    private fun install(source: File) = installer.install(source, destination, "demo", containers["demo"], ::load)

    private fun assertOldSurvives(block: () -> Unit) {
        val bytes = destination.readBytes()
        val old = containers.getValue("demo")
        val sub = children.getValue("old")
        val packages = available.toMap()
        val files = directory.listFiles()!!.toSet()
        block()
        assertArrayEquals(bytes, destination.readBytes())
        assertSame(old, containers.getValue("demo"))
        assertSame(sub, children.getValue("old"))
        assertEquals(packages, available)
        assertEquals(files, directory.listFiles()!!.toSet())
        assertEquals("1.0.0", load(destination).containerRuntime.version)
    }

    @Test
    fun invalidArchiveAndIncompleteRegistrationNeverAppearInTheInstallDirectory() {
        assertThrows(IOException::class.java) { install(temp.newFile("invalid.toolpkg")) }
        assertThrows(IllegalArgumentException::class.java) { install(archive(ids = listOf("good", "missing"))) }
        assertThrows(IllegalArgumentException::class.java) { install(archive(ids = listOf("good", "GOOD"))) }
        assertThrows(IllegalArgumentException::class.java) { install(archive(ids = listOf("demo"))) }
        assertTrue(directory.listFiles()!!.isEmpty())
        assertTrue(available.isEmpty() && children.isEmpty() && containers.isEmpty())
    }

    @Test
    fun mixedTopBarAndMessagePagesSurviveReopenAndAnInvalidNavigationUpgrade() {
        val source = archive(api = "2.0.1")
        fun parsed(file: File, bar: String) = loadWithRegistration(file) { owner, version ->
            val contract = ToolPkgApiContract.identify(ToolPkgApiVersion.parse(version))
            ToolPkgMainRegistrationScriptParser.parseRegistration(owner, "main.js", contract) {
                val session = JsToolPkgRegistrationSession()
                session.begin()
                try {
                    session.appendUiRoute("""{"id":"panel","screen":"main.js","screenExport":"panel"}""")
                    session.appendNavigationEntry("""{"id":"after-reply","surface":"chat_message_after","route":"toolpkg:demo:ui:panel"}""")
                    session.appendNavigationEntry("""{"id":"top-action","surface":"$bar","action":"open"}""")
                    session.finish(null)
                } finally {
                    session.end()
                }
            }
        }
        fun put(file: File, bar: String) = installer.install(file, destination, "demo", containers["demo"]) { parsed(it, bar) }
        if (BuildConfig.BUILD_TYPE != "debug") {
            assertThrows(IllegalArgumentException::class.java) { put(source, "app_bar") }
            assertFalse(destination.exists())
            return
        }
        val installed = put(source, "app_bar").containerRuntime
        assertEquals(listOf("chat_message_after", "app_bar"), installed.navigationEntries.map { it.surface })
        assertEquals("panel", installed.navigationEntries.first().mount?.page?.screenExport)
        assertEquals("open", installed.navigationEntries.last().action?.function)
        assertOldSurvives {
            assertThrows(IllegalArgumentException::class.java) {
                put(archive(version = "1.0.1", api = "2.0.1"), "unknown")
            }
        }
        assertEquals(installed.navigationEntries, parsed(destination, "app_bar").containerRuntime.navigationEntries)
    }

    @Test
    fun failedValidationKeepsTheSameRuntimeAndReopenableArchive() {
        install(archive())
        for (source in listOf(
            archive(name = "other"), archive(api = "2.0.2"), archive(ids = listOf("new", "missing")),
            archive(requires = """[{"id":"absent","description":"required"}]""")
        )) {
            assertOldSurvives { assertThrows(IllegalArgumentException::class.java) { install(source) } }
        }
        assertOldSurvives { assertThrows(IOException::class.java) { install(temp.newFile("broken.toolpkg")) } }
    }

    @Test
    fun installedNativeContractChecksVersionAndProtectsContainerAndChildNames() {
        val directoryApi = ToolPkgNativeProvider("directory", "0.2.1", mapOf(
            "list" to ToolPkgNativeMethod("directory_read") { _, _ -> error("安装不得执行业务方法") }
        ))
        val candidateInstaller = ToolPkgInstall(available, containers, children, enabled,
            ToolPkgNativeDependencies(listOf(directoryApi)))
        for (source in listOf(archive(name = "directory"), archive(ids = listOf("directory")))) {
            assertThrows(IllegalArgumentException::class.java) {
                candidateInstaller.install(source, destination, null, null, ::load)
            }
            assertTrue(containers.isEmpty() && !destination.exists())
        }
        if (BuildConfig.BUILD_TYPE != "debug") return
        fun requiring(min: String) = archive(api = "2.0.1",
            requires = """[{"id":"directory","min_version":"$min"}]""")
        assertThrows(IllegalArgumentException::class.java) { install(requiring("0.2.1")) }
        assertThrows(IllegalArgumentException::class.java) {
            candidateInstaller.install(requiring("0.2.2"), destination, "demo", null, ::load)
        }
        candidateInstaller.install(requiring("0.2.1"), destination, "demo", null, ::load)
        assertEquals(setOf("demo"), containers.keys)
        assertFalse("directory" in available)
    }

    @Test
    fun updatingSuspensionRulesDoesNotInvalidateInstalledDependents() {
        if (BuildConfig.BUILD_TYPE != "debug") return
        install(archive(api = "2.0.1"))
        installer.install(archive("library", ids = emptyList()), File(directory, "lib.toolpkg"), "library", null, ::load)
        enabled += listOf("demo", "library", "old")
        install(archive(api = "2.0.1", suspends = """["library"]"""))
        assertEquals(listOf("library"), load(destination).containerRuntime.suspends)
        assertThrows(IllegalArgumentException::class.java) { install(archive(api = "2.0.1", suspends = """["demo"]""")) }
        assertEquals(listOf("library"), load(destination).containerRuntime.suspends)
        assertTrue(install(archive(api = "2.0.1")).containerRuntime.suspends.isEmpty())
        assertEquals(setOf("demo", "library", "old"), enabled)
    }

    @Test
    fun onlyDebugCanInstallUpgradeAndReopenTrialPackages() {
        if (BuildConfig.BUILD_TYPE != "debug") {
            install(archive())
            for (api in listOf("2.0.0", "2.0.1")) {
                assertOldSurvives {
                    assertThrows(IllegalArgumentException::class.java) { install(archive(api = api)) }
                }
            }
            return
        }

        for ((index, api) in listOf("2.0.0", "2.0.1").withIndex()) {
            val source = archive(version = "1.0.$index", api = api)
            val installed = install(source).containerRuntime
            assertEquals(api, installed.apiVersion)
            assertSame(installed, containers["demo"])
            assertArrayEquals(source.readBytes(), destination.readBytes())
            assertEquals(api, load(destination).containerRuntime.apiVersion)
            assertEquals(listOf(destination), directory.listFiles()!!.toList())
        }
    }

    @Test
    fun versionConflictWithExistingDependentAndForeignSubpackageBothRejectTheUpdate() {
        install(archive())
        val requires = """[{"id":"demo","max_version":"1.0.0","description":"required"}]"""
        installer.install(archive("client", ids = listOf("taken"), requires = requires),
            File(directory, "client.toolpkg"), "client", null, ::load)
        assertOldSurvives {
            val version = assertThrows(IllegalArgumentException::class.java) { install(archive(version = "1.0.1")) }
            assertTrue(version.message.orEmpty().contains("client"))
            assertThrows(IllegalArgumentException::class.java) { install(archive(ids = listOf("new", "taken"))) }
        }
        assertEquals("client", children.getValue("taken").containerPackageName)
        assertFalse("new" in children)
    }

    @Test
    fun newDisabledDependencyCannotSilentlyDeactivateAnEnabledPackage() {
        install(archive())
        installer.install(archive("library", ids = emptyList()), File(directory, "lib.toolpkg"), "library", null, ::load)
        enabled += "demo"
        val update = archive(version = "1.0.1", requires = """[{"id":"library","description":"required"}]""")
        assertOldSurvives { assertThrows(IllegalArgumentException::class.java) { install(update) } }
        assertEquals(setOf("demo"), enabled)
        enabled += "library"
        assertEquals("1.0.1", install(update).containerRuntime.version)
    }

    @Test
    fun missingStagedFileAtMoveDoesNotCommitOrRemoveInstalledArchive() {
        install(archive())
        assertOldSurvives {
            assertThrows(IOException::class.java) {
                installer.install(archive(version = "1.0.1"), destination, "demo", containers["demo"]) { staged ->
                    load(staged).also { assertTrue(staged.delete()) }
                }
            }
        }
    }

    @Test
    fun firstInstallNeverOverwritesAnUnrelatedFileEvenIfItAppearsDuringValidation() {
        assertThrows(IOException::class.java) {
            installer.install(archive(), destination, "demo", null) { staged ->
                load(staged).also { destination.writeText("other") }
            }
        }
        assertThrows(IllegalArgumentException::class.java) { install(archive()) }
        assertEquals("other", destination.readText())
        assertTrue(available.isEmpty() && children.isEmpty() && containers.isEmpty())
    }

    @Test
    fun successfulReplacementBindsFinalPathAndRemovesOnlySupersededChildren() {
        install(archive())
        val replacement = archive(version = "1.0.1", ids = listOf("new"))
        val installed = install(replacement)
        assertEquals(destination.absolutePath, installed.containerRuntime.sourcePath)
        assertArrayEquals(replacement.readBytes(), destination.readBytes())
        assertSame(installed.containerRuntime, containers["demo"])
        assertEquals(setOf("demo", "new"), available.keys)
        assertEquals(setOf("new"), children.keys)
        assertEquals("1.0.1", load(destination).containerRuntime.version)
        assertEquals(listOf(destination), directory.listFiles()!!.toList())
    }
}
