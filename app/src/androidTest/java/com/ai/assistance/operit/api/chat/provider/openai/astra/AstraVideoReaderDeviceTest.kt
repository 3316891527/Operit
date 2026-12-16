package com.ai.assistance.operit.api.chat.provider.openai.astra

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import android.graphics.BitmapFactory
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AstraVideoReaderDeviceTest {
    @Test fun bundledVideoProducesMetadataAndDecodableFrames() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val data = context.assets.open("test/1.mp4").use { it.readBytes() }
        val url = "data:video/mp4;base64," + Base64.getEncoder().encodeToString(data)
        AstraVideoReader(context).use { reader ->
            val info = reader.read(url, JSONObject().put("type", "video_metadata_call")) {} as JSONObject
            assertTrue(info.getDouble("duration_seconds") > 0)
            assertTrue(info.getDouble("source_fps") > 0)
            val size = JSONObject().put("width", 240).put("height", 120)
            val call = JSONObject().put("type", "video_read_call").put("start_seconds", 0).put("end_seconds", 0.5)
                .put("modalities", JSONArray().put("frames"))
                .put("frames", JSONObject().put("fps", 2).put("size", size))
            val result = reader.read(url, call) {} as JSONObject
            val frames = result.getJSONArray("frames")
            assertEquals(1, frames.length())
            val image = frames.getJSONObject(0).getString("image_url")
            val bytes = Base64.getDecoder().decode(image.substringAfter(','))
            val bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            try {
                assertEquals(240, bitmap.width)
                assertEquals(120, bitmap.height)
            } finally { bitmap.recycle() }
        }
    }
}
