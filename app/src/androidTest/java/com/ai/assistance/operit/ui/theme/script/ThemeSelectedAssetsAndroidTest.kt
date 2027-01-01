package com.ai.assistance.operit.ui.theme.script

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.ThemeScriptDefaults
import com.ai.assistance.operit.data.theme.script.ThemeScriptManifest
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeSelectedAssetsAndroidTest {
    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        return ByteArrayOutputStream().use { bytes ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes))
            bytes.toByteArray()
        }
    }

    @Test fun unusedAssetsAreValidatedButNotDecodedAndChangedBytesReplaceCachedImage() {
        val paths = mapOf("left" to "assets/a.png", "right" to "assets/a.png", "other" to "assets/b.png")
        val original = ThemeScriptBundle(ThemeScriptManifest(1, "assets/main.js", assets = paths), ThemeScriptDefaults.SOURCE,
            mapOf("assets/a.png" to png(0xff112233.toInt()), "assets/b.png" to png(0xff445566.toInt())))
        ThemeScriptBundleStore.validate(original)
        val selected = ThemeScriptAssets.prepare(original, requested = setOf("left", "right"))
        assertEquals(setOf("left", "right"), selected.keys)
        assertSame(selected.getValue("left"), selected.getValue("right"))
        val again = ThemeScriptAssets.prepare(original, previous = original, images = selected, requested = setOf("right"))
        assertSame(selected.getValue("right"), again.getValue("right"))
        val updated = original.copy(assets = original.assets + ("assets/a.png" to png(0xff778899.toInt())))
        val next = ThemeScriptAssets.prepare(updated, previous = original, images = selected, requested = setOf("left"))
        assertNotSame(selected.getValue("left"), next.getValue("left"))
        val invalid = original.copy(assets = original.assets + ("assets/b.png" to byteArrayOf()))
        assertThrows(IllegalArgumentException::class.java) { ThemeScriptBundleStore.validate(invalid) }
    }
}
