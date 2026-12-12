package com.ai.assistance.operit.integrations.files

import com.ai.assistance.operit.core.tools.packTool.install.PackageTemplateFactory
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.WorkspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.isWorkspaceApk
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.workspaceApkName
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class ExternalFilePolicyTest {
    private val policy = ExternalFilePolicy

    @Test fun qqNamesIgnoreCaseAndNormalizeOnlyLastSuffix() {
        for (suffix in listOf(".apk", ".APK", ".aPk.1", ".ApK.23", ".APK.001")) {
            val name = "Operit Debug_2.0.0+7(95)$suffix"
            assertTrue(isWorkspaceApk(name))
            assertEquals(ExternalFileKind.APK, policy.classify(name, null))
            assertEquals("Operit Debug_2.0.0+7(95).apk", workspaceApkName(name))
        }
    }

    @Test fun unrelatedSuffixesAreNotPackages() {
        for (name in listOf("a.1", "a.apk.zip", "a.apk.txt", "a.apk.", "a.apk.1.2", "a.apk.x", "a.xapk")) {
            assertFalse(isWorkspaceApk(name))
            assertNotEquals(ExternalFileKind.APK, policy.classify(name, "application/octet-stream"))
        }
    }

    private fun route(name: String, mime: String = "", text: Boolean = true, size: Long = 12) =
        externalWorkspaceRoute(name, mime, size) { text }

    @Test fun textMateOwnsSourceRecognition() {
        for (name in listOf("main.kt", "README", "a.py", "a.json", "a.xml", "a.LOG", "a.HTML", "a.ts", "a.css", "main.zig", "x.clj")) {
            assertEquals(ExternalFileKind.WORKSPACE, policy.classify(name, null))
            assertEquals(name, WorkspaceFileRoute.TEXT, route(name))
        }
        assertEquals(WorkspaceFileRoute.PREVIEW, route("a.ts", "video/mp2t"))
    }

    @Test fun documentsMediaAndArchivesUseWorkspace() {
        for (name in listOf("a.docx", "a.xls", "a.xlsx", "a.pdf", "a.mp3", "a.webm", "a.jpg", "a.ttf", "a.db")) {
            assertEquals(ExternalFileKind.WORKSPACE, policy.classify(name, null))
            assertEquals(name, WorkspaceFileRoute.PREVIEW, route(name, size = 100_000_000))
        }
        for (name in listOf("a.7z", "a.zip", "a.rar", "a.tar.gz")) {
            assertEquals(WorkspaceFileRoute.ARCHIVE, route(name))
        }
        assertEquals(WorkspaceFileRoute.PREVIEW, route("42", "application/pdf"))
    }

    @Test fun unsupportedAndOversizedFilesRemainOnActionPage() {
        assertEquals(WorkspaceFileRoute.SYSTEM, route("a.unknown"))
        assertEquals(WorkspaceFileRoute.SYSTEM, route("42", text = false))
        assertEquals(WorkspaceFileRoute.TEXT, route("42", text = true))
        assertEquals(WorkspaceFileRoute.SYSTEM, route("a.txt", size = 10485761))
    }

    @Test fun unsupportedSlidesDoNotUseTheWordPreview() {
        val mime = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        assertEquals(WorkspaceFileRoute.SYSTEM, route("slides.pptx", mime))
    }
    @Test fun textLimitIsInclusive() {
        assertEquals(WorkspaceFileRoute.TEXT, route("main.kt", size = 10485760))
        assertEquals(WorkspaceFileRoute.SYSTEM, route("main.kt", size = 10485761))
    }
    @Test fun dedicatedFormatsTakePriorityOverZip() {
        assertEquals(ExternalFileKind.PACKAGE, policy.classify("a.TOOLPKG", "application/zip"))
        assertEquals(ExternalFileKind.THEME, policy.classify("a.OKTHEME", "application/zip"))
        assertEquals(ExternalFileKind.APK, policy.classify("42", "application/vnd.android.package-archive"))
    }

    @Test fun sandboxTemplateAndPlainScriptDiffer() {
        assertEquals(ExternalFileKind.SCRIPT, policy.classify("test.JS", "text/plain"))
        val source = PackageTemplateFactory.buildSandboxJs("示例", "sample")
        assertTrue(policy.hasPluginHeader(source))
        assertTrue(policy.hasPluginHeader("\uFEFF$source"))
        assertFalse(policy.hasPluginHeader("console.log('hello')"))
    }

    @Test fun themeDetectionHandlesAliasesAndRenamedDownloads() {
        for (name in listOf("a.OKTHEME.1", "a.oktheme.zip", "a.oktheme.zip.2")) {
            assertEquals(ExternalFileKind.THEME, policy.classify(name, null))
        }
        val file = File.createTempFile("download", ".zip")
        try {
            fun detect(json: String): ExternalFileKind? {
                ZipOutputStream(file.outputStream()).use {
                    it.putNextEntry(ZipEntry("manifest.json"))
                    it.write(json.toByteArray())
                }
                return policy.archiveKind(file)
            }
            assertEquals(ExternalFileKind.THEME, detect("""{"format":"oktheme"}"""))
            assertEquals(ExternalFileKind.THEME, detect("""{"format":"operit-theme-v1"}"""))
            assertNull(detect("""{"name":"ordinary"}"""))
            assertNull(detect(" ".repeat(196609)))
        } finally { file.delete() }
    }

    @Test fun renamedToolPackageRequiresAnActualEntryPoint() {
        val file = File.createTempFile("download", ".zip")
        try {
            for (hasEntry in listOf(false, true)) {
                ZipOutputStream(file.outputStream()).use {
                    it.putNextEntry(ZipEntry("manifest.json"))
                    it.write(PackageTemplateFactory.buildPluginManifest("Test", "local.sample").toByteArray())
                    if (hasEntry) it.putNextEntry(ZipEntry("dist/main.js"))
                }
                assertEquals(if (hasEntry) ExternalFileKind.PACKAGE else null, policy.archiveKind(file))
            }
        } finally { file.delete() }
    }

    @Test fun namesStayInsideSingleDirectory() {
        assertEquals("file", policy.safeName("../.."))
        assertEquals("file", policy.safeName(null))
        assertEquals("a.apk.1", policy.safeName("../../folder\\a.apk.1"))
        assertTrue(policy.safeName("文".repeat(300) + ".APK.1").endsWith(".APK.1"))
    }
}
