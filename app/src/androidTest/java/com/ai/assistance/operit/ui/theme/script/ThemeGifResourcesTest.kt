package com.ai.assistance.operit.ui.theme.script

import android.graphics.Color
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.ThemeAppearanceIcon
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeScriptLayer
import com.ai.assistance.operit.data.theme.script.ThemeScriptManifest
import com.ai.assistance.operit.data.theme.script.ThemeScriptSurface as ScriptSurface
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeGifResourcesTest {
    @get:Rule val folder = TemporaryFolder()
    @get:Rule val compose = createComposeRule()

    // 两帧纯色像素，红蓝交替，每帧 200 毫秒，循环播放。
    private val bytes = Base64.decode("R0lGODlhAQABAIAAAP8AAAAA/yH/C05FVFNDQVBFMi4wAwEAAAAh+QQEFAAAACwAAAAAAQABAAACAkQBACH5BAQUAAAALAAAAAABAAEAAAICTAEAOw==", Base64.DEFAULT)
    private val path = "assets/motion.GIF"
    private val layer = ThemeScriptLayer("image", asset = "motion", fit = "tile")
    private val appearance = ThemeScriptAppearance(1,
        surfaces = mapOf("background" to ScriptSurface(layers = listOf(layer))),
        icons = mapOf("composer.send" to ThemeAppearanceIcon("motion")))
    private val manifest = ThemeScriptManifest(1, "assets/main.js", mapOf("motion" to path), appearance)
    private val bundle = ThemeScriptBundle(manifest, "module.exports={apiVersion:1,render(c){return c.appearance}}", mapOf(path to bytes))

    @Test fun archiveAndExportPreserveAnimationAndTheCanvasActuallyChangesColor() {
        val archive = ThemeScriptBundleStore.create(folder.newFolder(), bundle)
        val restored = ThemeScriptBundleStore.read(archive)
        val (stored, files) = ThemeScriptBundleStore.exportFiles(restored, folder.newFolder())
        val imported = ThemeScriptBundleStore.fromFiles(stored, files)
        assertEquals(manifest, imported.manifest)
        assertArrayEquals(bytes, imported.assets.getValue(path))
        val images = ThemeScriptAssets.prepare(imported)
        ThemeScriptAssets.validateAppearance(appearance, images)
        val gif = images.getValue("motion") as ThemeGif
        assertEquals(2, gif.frameCount)
        assertSame(gif, ThemeScriptAssets.prepare(imported, previous = imported, images = images)["motion"])
        val attached = mutableStateOf(true)
        compose.setContent {
            if (attached.value) Canvas(Modifier.size(32.dp).testTag("gif").playThemeGifs(listOf(gif))) {
                drawThemeLayer(layer, images, 1f)
            }
        }
        val seen = mutableSetOf<Int>()
        compose.waitUntil(timeoutMillis = 5000) {
            val pixels = compose.onNodeWithTag("gif").captureToImage().toPixelMap()
            seen.add(pixels[pixels.width / 2, pixels.height / 2].toArgb())
            Color.RED in seen && Color.BLUE in seen
        }
        compose.runOnIdle { attached.value = false }
        compose.runOnIdle { assertFalse(gif.isPlaying) }
    }

    @Test fun disguisedGifCannotBecomeAStaticSkinAndInvalidBytesCannotBeImported() {
        val renamed = "assets/motion.png"
        assertThrows(IllegalArgumentException::class.java) {
            ThemeScriptBundleStore.validate(bundle.copy(manifest = manifest.copy(assets = mapOf("motion" to renamed)),
                assets = mapOf(renamed to bytes)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ThemeScriptBundleStore.validate(bundle.copy(assets = mapOf(path to byteArrayOf(1, 2, 3))))
        }
        val images = ThemeScriptAssets.prepare(bundle)
        val invalid = appearance.copy(surfaces = mapOf("background" to ScriptSurface(
            layers = listOf(layer.copy(type = "nineSlice", fit = "fill")))))
        assertThrows(IllegalArgumentException::class.java) { ThemeScriptAssets.validateAppearance(invalid, images) }
    }
}
