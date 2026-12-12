package com.ai.assistance.operit.integrations.files

import com.ai.assistance.operit.core.tools.packTool.install.PackageTemplateFactory
import org.junit.Assert.*
import org.junit.Test

class ExternalFilePolicyTest {
    private val policy = ExternalFilePolicy

    @Test fun qqNamesIgnoreCaseAndNormalizeOnlyLastSuffix() {
        for (suffix in listOf(".apk", ".APK", ".aPk.1", ".ApK.23", ".APK.001")) {
            val name = "Operit Debug_2.0.0+7(95)$suffix"
            assertTrue(policy.isApk(name))
            assertEquals(ExternalFileKind.APK, policy.classify(name, null))
            assertEquals("Operit Debug_2.0.0+7(95).apk", policy.apkName(name))
        }
    }

    @Test fun unrelatedSuffixesAreNotPackages() {
        for (name in listOf("a.1", "a.apk.zip", "a.apk.txt", "a.apk.", "a.apk.1.2", "a.apk.x", "a.xapk")) {
            assertFalse(policy.isApk(name))
            assertNotEquals(ExternalFileKind.APK, policy.classify(name, "application/octet-stream"))
        }
    }

    @Test fun textWithoutMimeUsesWorkspace() {
        for (name in listOf("main.kt", "README", "a.py", "a.json", "a.xml", "a.LOG", "a.HTML", "a.ts", "a.css")) {
            assertEquals(name, ExternalFileKind.TEXT, policy.classify(name, null))
        }
        assertEquals(ExternalFileKind.TEXT, policy.classify("42", "text/plain; charset=utf-8"))
    }

    @Test fun attachmentsKeepConversationPicker() {
        for (name in listOf("a.7z", "a.zip", "a.mp3", "a.webm", "a.jpg", "a.unknown")) {
            assertEquals(ExternalFileKind.ATTACHMENT, policy.classify(name, null))
        }
        assertEquals(ExternalFileKind.ATTACHMENT, policy.classify("a.ts", "video/mp2t"))
    }

    @Test fun dedicatedFormatsTakePriorityOverZip() {
        assertEquals(ExternalFileKind.PACKAGE, policy.classify("a.TOOLPKG", "application/zip"))
        assertEquals(ExternalFileKind.THEME, policy.classify("a.OKTHEME", "application/zip"))
        assertEquals(ExternalFileKind.APK, policy.classify("42", "application/vnd.android.package-archive"))
    }

    @Test fun sandboxTemplateAndPlainScriptDiffer() {
        assertEquals(ExternalFileKind.SCRIPT, policy.classify("test.JS", "text/plain"))
        val source = PackageTemplateFactory.buildSandboxJs("示例", "sample")
        assertTrue(policy.isPlugin(source))
        assertTrue(policy.isPlugin("\uFEFF$source"))
        assertFalse(policy.isPlugin("console.log('hello')"))
        assertFalse(policy.isPlugin("/* METADATA invalid */"))
        assertFalse(policy.isPlugin("/* METADATA {} */"))
    }

    @Test fun namesStayInsideSingleDirectory() {
        assertEquals("file", policy.safeName("../.."))
        assertEquals("file", policy.safeName(null))
        assertEquals("a.apk.1", policy.safeName("../../folder\\a.apk.1"))
        assertTrue(policy.safeName("文".repeat(300) + ".APK.1").endsWith(".APK.1"))
    }
}
