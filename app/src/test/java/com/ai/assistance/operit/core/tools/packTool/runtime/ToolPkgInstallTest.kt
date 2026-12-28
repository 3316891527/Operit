package com.ai.assistance.operit.core.tools.packTool.runtime

import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.core.tools.LocalizedText
import com.ai.assistance.operit.core.tools.ToolPackage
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
        api: String = "1.0.0"
    ): File {
        val source = File.createTempFile("download-", ".toolpkg", temp.root)
        val entries = ids.joinToString { """{"id":"$it","entry":"$it.js"}""" }
        val manifest = """{"toolpkg_id":"$name","main":"main.js","api_version":"$api","version":"$version","subpackages":[$entries],"requires":$requires}"""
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
    private fun load(file: File): ToolPkgLoadResult = ZipFile(file).use { zip ->
        val index = ToolPkgArchiveParser.buildZipEntryIndex(zip)
        ToolPkgArchiveParser.parseToolPkgFromIndexedEntries(
            index, { ToolPkgArchiveParser.readZipEntryText(zip, index, it) },
            ToolPkgSourceType.EXTERNAL, file.absolutePath, false,
            { script, _ -> ToolPackage(name = script, description = LocalizedText.of(script), tools = emptyList()) },
            { _, _, _, _ -> ToolPkgMainRegistrationParseResult.Success(ToolPkgMainRegistration()) },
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
