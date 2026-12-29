package com.ai.assistance.operit.core.tools.packTool.business

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ToolPkgImageSourceTest {
    @get:Rule val temp = TemporaryFolder()
    private val sprite = "/operitapp/toolpkg_resources/demo/frame/idle 1.gif"
    private fun paths() = ToolPkgBusinessPaths(
        "demo", temp.root, File(temp.root, "shared"), File(temp.root, "work"),
        File(temp.root, "output"), File(temp.root, "resources")
    )

    @Test fun uriWrappersResolveToTheExportedFile() {
        val mounts = paths()
        val file = mounts.resolve(sprite)
        for (src in listOf(sprite, "file://$sprite", "file://localhost$sprite", "vfs:$sprite",
            "operit-vfs://$sprite", "vfs://${sprite.drop(1).replace(" ", "%20")}")) {
            assertTrue(ToolPkgImageSource.isLocal(src))
            assertEquals(file, mounts.resolve(ToolPkgImageSource.path(src)))
        }
        assertEquals("/sdcard/100%20.gif", ToolPkgImageSource.path("/sdcard/100%20.gif"))
        assertEquals("/sdcard/100%20.gif", ToolPkgImageSource.path("file:///sdcard/100%2520.gif"))
    }

    @Test fun validatesOwnerAndCanonicalMountBeforeLoading() {
        val mounts = paths()
        val base = mounts.resolve(sprite).parentFile!!
        base.mkdirs()
        Files.createSymbolicLink(File(base, "alias").toPath(), temp.newFolder("other").toPath())
        for (src in listOf(sprite.replace("demo", "other"), "file:///operitapp/data/runtime/plugin_data/space/other/a",
            "vfs:///operitapp/toolpkg_resources/demo/frame/%2e%2e/a", "file://remote$sprite",
            "${sprite.substringBeforeLast('/')}/alias/a")) {
            assertThrows(IllegalArgumentException::class.java) { mounts.resolve(ToolPkgImageSource.path(src)) }
        }
        assertThrows(UnsupportedOperationException::class.java) {
            mounts.resolve(ToolPkgImageSource.path("file:///data/user/0/private/a"))
        }
    }

    @Test fun nativeSourcesDoNotEnterTheVirtualResolver() {
        for (src in listOf("content://pictures/1", "android.resource://app/drawable/icon", "https://example.org/img")) {
            assertFalse(ToolPkgImageSource.isLocal(src))
        }
        val mounts = paths()
        assertEquals(mounts.resolve("/sdcard/a"), mounts.resolve(ToolPkgImageSource.path("vfs://virtual/android/sdcard/a")))
        val data = "/operitapp/data/runtime/plugin_data/config/demo/avatar.png"
        assertEquals(mounts.resolve(data), mounts.resolve(ToolPkgImageSource.path("file://$data")))
    }
}
