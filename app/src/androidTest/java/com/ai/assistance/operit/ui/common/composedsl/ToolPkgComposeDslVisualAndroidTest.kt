package com.ai.assistance.operit.ui.common.composedsl

import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.core.tools.packTool.business.ToolPkgBusinessPaths
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import java.io.File
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToolPkgComposeDslVisualAndroidTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val folder = TemporaryFolder()

    @Test fun virtualGifPlaysAndOnlyRestartsWhenPlaybackIdentityChanges() {
        val dir = folder.root
        val mounts = ToolPkgBusinessPaths("demo", dir, dir, dir, dir, File(dir, "resources"))
        val src = "/operitapp/toolpkg_resources/demo/test/motion.gif"
        val file = mounts.resolve(src)
        checkNotNull(file.parentFile).mkdirs()
        // 只用测试目录中的红蓝两帧图，不需要安装插件或申请设备权限。
        file.writeBytes(Base64.decode(
            "R0lGODlhAQABAIAAAP8AAAAA/yH/C05FVFNDQVBFMi4wAwEAAAAh+QQEFAAAACwAAAAAAQABAAACAkQBACH5BAQUAAAALAAAAAABAAEAAAICTAEAOw==",
            Base64.DEFAULT
        ))
        val host = ToolPkgImageHost { mounts }
        val playback = mutableStateOf("first")
        val label = mutableStateOf("before")
        lateinit var latest: Painter
        compose.setContent {
            CompositionLocalProvider(LocalToolPkgImageHost provides host) {
                val painter = rememberToolPkgImagePainter(src, playback.value)
                SideEffect { latest = painter }
                Image(painter, label.value, Modifier.testTag("animation").size(40.dp))
            }
        }
        fun awaitBothFrames() {
            var red = false
            var blue = false
            compose.waitUntil(5000) {
                val pixels = compose.onNodeWithTag("animation").captureToImage().toPixelMap()
                val center = pixels[pixels.width / 2, pixels.height / 2]
                red = red || center.red > 0.8f && center.blue < 0.2f
                blue = blue || center.blue > 0.8f && center.red < 0.2f
                red && blue
            }
        }
        awaitBothFrames()
        val first = compose.runOnIdle { latest }
        compose.runOnIdle { label.value = "after" }
        compose.runOnIdle { assertSame(first, latest) }
        compose.runOnIdle { playback.value = "second" }
        compose.runOnIdle { assertNotSame(first, latest) }
        awaitBothFrames()
    }

    @Test fun editGlyphIsCenteredInsideCircularSurfaceContent() {
        // 重建相同的布局与修饰符，测图标实际像素边界，而不是只算对齐公式。
        fun op(name: String, vararg args: Any) = mapOf("name" to name, "args" to args.toList())
        val circle = mapOf("type" to "circle")
        val modifier = mapOf("__modifierOps" to listOf(
            op("fillMaxSize"), op("clip", circle), op("background", "#FFFFFF"),
            op("border", 1, "#E4E7EC", circle), op("shadow", 6, circle),
            op("clickable", mapOf("__actionId" to "toggle"))
        ))
        val pen = ToolPkgComposeDslNode("Icon", mapOf("name" to "Edit", "size" to 22, "tint" to "#111114"), emptyList())
        val root = ToolPkgComposeDslNode("Box", mapOf("modifier" to modifier, "contentAlignment" to "center"), listOf(pen))
        compose.setContent {
            MaterialTheme {
                RenderToolPkgComposeDslNode(root, Modifier.testTag("pen").size(52.dp).background(Color.White))
            }
        }
        val pixels = compose.onNodeWithTag("pen").captureToImage().toPixelMap()
        var left = pixels.width
        var right = -1
        var top = pixels.height
        var bottom = -1
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val color = pixels[x, y]
            if (color.alpha > 0.8f && maxOf(color.red, color.green, color.blue) < 0.35f) {
                left = minOf(left, x)
                right = maxOf(right, x)
                top = minOf(top, y)
                bottom = maxOf(bottom, y)
            }
        }
        val bounds = "${pixels.width}×${pixels.height}: [$left,$top]–[$right,$bottom]"
        assertTrue(bounds, right > left && bottom > top)
        val tolerance = with(compose.density) { 1.dp.toPx() } + 0.5f
        assertTrue(bounds, kotlin.math.abs((left + right + 1 - pixels.width) / 2f) <= tolerance)
        assertTrue(bounds, kotlin.math.abs((top + bottom + 1 - pixels.height) / 2f) <= tolerance)
    }
}
