package com.ai.assistance.operit.core.tools.packTool.install

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PackageErrorSummaryTest {
    @Test fun importKeepsOnlyTheFirstOriginalReason() {
        val message = """Error importing package: Failed to load ToolPkg: Source: /data/user/0/app/cache/file.toolpkg
            java.lang.IllegalArgumentException: Cannot find manifest.main entry 'dist/main.js'
                at com.example.Foo.parse(Foo.kt:123)
            Source: another.toolpkg
            Another problem""".trimIndent()
        assertEquals("Cannot find manifest.main entry 'dist/main.js'", packageErrorSummary(message))
    }

    @Test fun subpackagePathsAndSerializerDetailsDoNotObscureFirstCause() {
        val error = "/data/user/0/app/cache/a/b.toolpkg:dist/packages/shop_tools.js: " +
            "kotlinx.serialization.MissingFieldException: Field 'description' is required for type with serial name " +
            "'com.example.PackageTool', but it was missing at path: $.tools[0]\r\n at kotlin.Unit.f(Unit.kt:1)"
        assertEquals("Field 'description' is required, but it was missing at path: $.tools[0]", packageErrorSummary(error))
    }

    @Test fun arbitraryLanguageAndPluginPathsRemainUntranslated() {
        for (reason in listOf("资源加载失败：images/icon.png", "Missing: assets/main.js", "HTTP 404: https://example.org/app.js", "連携できません")) {
            assertEquals(reason, packageErrorSummary("\n  $reason\nextra"))
        }
    }

    @Test fun internalSourceIsNotShownEvenInsideAnError() {
        val raw = "Cannot access file at path: /data/user/0/app/cache/market_downloads/temp/demo.toolpkg"
        assertEquals("Cannot access file at path: demo.toolpkg", packageErrorSummary(raw))
        assertNull(packageErrorSummary("Error importing package: null"))
    }

    @Test fun noDiagnosticLineIsShownAsAnError() {
        assertNull(packageErrorSummary(null))
        assertNull(packageErrorSummary("\nSource: /data/tmp\njava.lang.IllegalStateException\n\tat a.b.c(D.kt:2)\n... 4 more"))
        assertEquals("unknown id", packageErrorSummary("java.lang.IllegalStateException:\nCaused by: FooException: unknown id"))
    }
}
