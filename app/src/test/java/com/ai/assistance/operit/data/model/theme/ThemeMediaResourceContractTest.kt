package com.ai.assistance.operit.data.model.theme

import com.ai.assistance.operit.data.resources.theme.themeGifPixels
import com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException
import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceCompletions
import java.util.Base64
import com.ai.assistance.operit.data.theme.script.*
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class ThemeMediaResourceContractTest {
    @Test fun jpegExtensionsWorkForIconsImagesAndNineSliceInBothModes() {
        for (extension in listOf("jpg", "jpeg", "JPG", "JPEG", "JpEg")) {
            val path = "assets/图片/照片 1.$extension"
            assertTrue(path, ThemeAssetPaths.isFile(path))
            assertTrue(path, ThemeAssetFormats.isImage(path))
            assertTrue(ThemeAssetFormats.extension(path) in ThemeAssetFormats.resources)
            val surface = ThemeScriptSurface(layers = listOf(
                ThemeScriptLayer("image", asset = "photo"),
                ThemeScriptLayer("nineSlice", asset = "photo"),
            ))
            val appearance = ThemeScriptAppearance(1,
                surfaces = mapOf("background" to surface),
                icons = mapOf("composer.send" to ThemeAppearanceIcon("photo")),
                modes = mapOf("dark" to ThemeAppearanceMode(surfaces = mapOf("background" to surface))),
            )
            val manifest = ThemeScriptManifest(1, "assets/main.js", mapOf("photo" to path), appearance)
            ThemeScriptContract.validate(manifest)
            assertEquals(manifest, ThemeScriptContract.decodeManifest(ThemeScriptContract.json.encodeToString(ThemeScriptManifest.serializer(), manifest)))
        }
    }

    @Test fun formatDetectionIsIndependentOfTheDeviceLocale() {
        val former = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertTrue(ThemeAssetFormats.isImage("assets/PHOTO.JPEG"))
            assertTrue(ThemeAssetFormats.isFont("assets/FONT.TTF"))
        } finally { Locale.setDefault(former) }
    }

    @Test fun validJpegFormatDoesNotHideAnInvalidNameOrTraversal() {
        for (path in listOf("assets/photo(1).jpg", "assets/../photo.JPG", "assets/photo..jpeg")) {
            assertTrue(path, ThemeAssetFormats.isImage(path))
            assertFalse(path, ThemeAssetPaths.isFile(path))
        }
        assertFalse(ThemeAssetFormats.isImage("assets/photo.heic"))
        assertFalse(ThemeAssetFormats.isImage("assets/photo.jpg.exe"))
    }

    @Test fun gifIsAnImageButNeverANineSliceSkin() {
        for (extension in listOf("gif", "GIF", "GiF", "svg")) {
            val path = "assets/motion.$extension"
            assertTrue(ThemeAssetFormats.isImage(path))
            assertFalse(ThemeAssetFormats.extension(path) in ThemeAssetFormats.bitmaps)
            val manifest = ThemeScriptManifest(1, "assets/main.js", mapOf("motion" to path))
            fun surface(type: String) = ThemeScriptSurface(layers = listOf(ThemeScriptLayer(type, asset = "motion")))
            val appearance = ThemeScriptAppearance(1, surfaces = mapOf("background" to surface("image")),
                icons = mapOf("composer.send" to ThemeAppearanceIcon("motion")))
            ThemeScriptContract.validate(manifest.copy(appearance = appearance))
            val invalid = appearance.copy(modes = mapOf("dark" to ThemeAppearanceMode(
                surfaces = mapOf("background" to surface("nineSlice")))))
            val failure = assertThrows(ThemeContractException::class.java) { ThemeScriptContract.validate(invalid, manifest) }
            assertEquals(listOf("modes", "dark", "surfaces", "background", "layers", "0", "asset"), failure.path)
        }
    }

    @Test fun gifIsSuggestedOnlyForImageLayersAndIcons() {
        val files = mapOf("motion" to "assets/test.gif", "static" to "assets/test.png", "font" to "assets/test.ttf")
        fun choices(text: String) = ThemeSourceCompletions.suggest("theme.json", text, text.indexOf("\"\"}") + 1, files)
            .map { it.label }.toSet()
        val image = """{"apiVersion":1,"surfaces":{"background":{"layers":[{"type":"image","asset":""}]}}}"""
        assertEquals(setOf("motion", "static"), choices(image))
        assertEquals(setOf("static"), choices(image.replace("image", "nineSlice")))
        assertEquals(setOf("motion", "static"), choices("""{"apiVersion":1,"icons":{"composer.send":{"asset":""}}}"""))
    }

    @Test fun animatedGifCountsOneCanvasAndRejectsTruncationOutOfBoundsAndOversize() {
        val bytes = Base64.getDecoder().decode("R0lGODlhAQABAIAAAP8AAAAA/yH/C05FVFNDQVBFMi4wAwEAAAAh+QQEFAAAACwAAAAAAQABAAACAkQBACH5BAQUAAAALAAAAAABAAEAAAICTAEAOw==")
        val path = "assets/test.gif"
        assertEquals(1L, themeGifPixels(path, bytes))
        for (length in 0 until bytes.size) {
            assertThrows(IllegalArgumentException::class.java) { themeGifPixels(path, bytes.copyOf(length)) }
        }
        val outside = bytes.clone().apply { this[indexOf(0x2c.toByte()) + 1] = 1 }
        assertThrows(IllegalArgumentException::class.java) { themeGifPixels(path, outside) }
        val large = bytes.clone().apply { for (i in 6..9) this[i] = -1 }
        val failure = assertThrows(ThemeResourceLimitException::class.java) { themeGifPixels(path, large) }
        assertEquals(ThemeResourceLimit.BitmapPixels, failure.budget)
    }
}
