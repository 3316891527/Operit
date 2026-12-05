package com.ai.assistance.operit.core.tools.javascript

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.core.chat.media.MediaLinkParser
import com.ai.assistance.operit.util.media.ImagePoolManager
import com.ai.assistance.operit.util.media.MediaPoolManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToolPkgMediaRegistrationAndroidTest {
    @Test
    fun v2ToolsRegisterMediaAndReturnLinksConsumedByTheChatParser() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val png = ByteArrayOutputStream()
        val bitmap = Bitmap.createBitmap(2, 3, Bitmap.Config.ARGB_8888)
        try {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, png))
        } finally {
            bitmap.recycle()
        }
        val imageData = "data:image/png;base64,${Base64.getEncoder().encodeToString(png.toByteArray())}"
        val audioBytes = byteArrayOf(1, 2, 3)
        val audioFile = File.createTempFile("toolpkg-media-", ".wav", context.cacheDir)
        val engine = JsEngine(context)
        var imageId: String? = null
        var audioId: String? = null
        try {
            audioFile.writeBytes(audioBytes)
            val raw = engine.executeScriptFunction(
                script = """
                    exports.main = async () => {
                        const image = await Tools.Media.register({
                            type: 'image', base64: ${JSONObject.quote(imageData)}
                        });
                        const audio = await tools.Media.registerFromPath({
                            type: 'audio', path: ${JSONObject.quote(audioFile.absolutePath)}
                        });
                        return { image, audio };
                    };
                """.trimIndent(),
                functionName = "main",
                params = emptyMap(),
                timeoutSec = 15,
                toolPkgApiVersion = "2.0.0",
            )
            val result = JSONObject(raw as String)
            val image = result.getJSONObject("image")
            val audio = result.getJSONObject("audio")
            imageId = image.getString("id")
            audioId = audio.getString("id")

            val registeredImage = MediaLinkParser.extractImageLinks(image.getString("link")).single()
            assertEquals(imageId, registeredImage.id)
            assertEquals(registeredImage.mimeType, image.getString("mimeType"))
            assertEquals(2, image.getInt("width"))
            assertEquals(3, image.getInt("height"))

            val registeredAudio = MediaLinkParser.extractMediaLinks(audio.getString("link")).single()
            assertEquals(audioId, registeredAudio.id)
            assertEquals("audio", registeredAudio.type)
            assertEquals("audio/wav", registeredAudio.mimeType)
            assertEquals(registeredAudio.mimeType, audio.getString("mimeType"))
            assertArrayEquals(audioBytes, Base64.getDecoder().decode(registeredAudio.base64Data))
            assertFalse(audio.has("width"))
            assertFalse(audio.has("height"))
        } finally {
            engine.destroy()
            imageId?.let(ImagePoolManager::removeImage)
            audioId?.let(MediaPoolManager::removeMedia)
            audioFile.delete()
        }
    }
}
