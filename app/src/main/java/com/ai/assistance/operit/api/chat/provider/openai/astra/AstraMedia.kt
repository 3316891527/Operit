package com.ai.assistance.operit.api.chat.provider.openai.astra

import java.io.IOException
import java.util.Base64
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/** 仅处理 Astra Responses，上传和引用共用本次尝试已经选定的端点与请求头。 */
internal object AstraMedia {
    private val model = Regex("""gpt-6\.3-astra(?:-\d{4}-\d{2}-\d{2})?""", RegexOption.IGNORE_CASE)
    private const val INLINE_LIMIT = 50 * 1024 * 1024

    fun matches(name: String) = model.matches(name.substringAfterLast('/'))

    internal class FilesNotFound : IOException("Astra Files 上传失败：HTTP 404")

    suspend fun prepare(root: JSONObject, request: Request, upload: suspend (Request) -> String): AstraClientVideo? {
        val input = root.optJSONArray("input") ?: return null
        val videos = mutableListOf<Pair<JSONObject, String>>()
        val uploaded = mutableMapOf<String, String>()
        suspend fun file(url: String): String = uploaded.getOrPut(url) { upload(fileRequest(request, url)) }
        for (i in 0 until input.length()) {
            val item = input.optJSONObject(i) ?: continue
            val parts = item.optJSONArray("content") ?: item.optJSONArray("output") ?: continue
            for (j in 0 until parts.length()) {
                val part = parts.optJSONObject(j) ?: continue
                when (part.optString("type")) {
                    "input_audio" -> {
                        val audio = part.optJSONObject("input_audio") ?: continue
                        val mime = when (val format = audio.getString("format").lowercase()) {
                            "mp3", "mpeg" -> "audio/mpeg"
                            "m4a", "x-m4a", "mp4" -> "audio/mp4"
                            "wav", "ogg", "webm" -> "audio/$format"
                            else -> throw IOException("Astra 不支持该音频格式或缺少采样率：$format")
                        }
                        val url = "data:$mime;base64,${audio.getString("data")}"
                        part.remove("input_audio")
                        if (url.length <= INLINE_LIMIT) part.put("audio_url", url)
                        else part.put("file_id", file(url))
                    }
                    "input_video" -> {
                        videos.add(part to part.getString("video_url"))
                    }
                }
            }
        }
        if (videos.isEmpty()) return null
        // 先确定整轮的执行模式，不能把已改写的服务端引用混入客户端重放。
        val urls = videos.map { it.second }.distinct()
        val ids = try {
            urls.associateWith { file(it) }
        } catch (_: FilesNotFound) {
            val local = urls.mapIndexed { index, url -> "video_${index + 1}" to url }.toMap()
            for ((part, url) in videos) {
                part.remove("video_url")
                part.put("type", "input_video_reference").put("execution", "client")
                    .put("video_id", local.entries.first { it.value == url }.key)
            }
            addVideoTool(root, "client")
            return AstraClientVideo(root, local)
        }
        for ((part, url) in videos) {
            part.remove("video_url")
            part.put("type", "input_video_reference").put("execution", "server").put("file_id", ids.getValue(url))
        }
        addVideoTool(root, "server")
        return null
    }

    private fun addVideoTool(root: JSONObject, mode: String) {
        val tools = root.optJSONArray("tools") ?: JSONArray().also { root.put("tools", it) }
        for (i in 0 until tools.length()) {
            val tool = tools.optJSONObject(i) ?: continue
            if (tool.optString("type") == "video_read") {
                tool.put("execution", mode)
                return
            }
        }
        tools.put(JSONObject().put("type", "video_read").put("execution", mode))
    }

    private fun fileRequest(request: Request, url: String): Request {
        val path = request.url.encodedPath.trimEnd('/')
        if (!path.endsWith("/responses")) throw IOException("无法从 Responses 地址确定 Files 接口")
        val files = request.url.newBuilder().encodedPath(path.removeSuffix("/responses") + "/files").build()
        val mime = url.substringBefore(";base64,").removePrefix("data:")
        require(url.startsWith("data:") && url.contains(";base64,")) { "Astra 需要本地媒体数据" }
        val data = DecodedMediaBody(url, mime)
        if (mime.startsWith("audio/") && data.contentLength() > 100 * 1024 * 1024) {
            throw IOException("音频超过 100 MiB")
        }
        val ext = when (mime) {
            "audio/mpeg" -> "mp3"
            "audio/mp4" -> "m4a"
            "video/quicktime" -> "mov"
            else -> mime.substringAfter('/')
        }
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("purpose", "user_data")
            .addFormDataPart("expires_after[anchor]", "created_at")
            .addFormDataPart("expires_after[seconds]", "3600")
            .addFormDataPart("file", "media.$ext", data)
            .build()
        return request.newBuilder().url(files).removeHeader("Content-Type").removeHeader("Content-Length")
            .post(form).build()
    }

    /** 按四字符边界解码，不额外保留一整份视频字节数组。 */
    internal class DecodedMediaBody(private val url: String, mime: String) : RequestBody() {
        private val type = mime.toMediaType()
        private val start = url.indexOf(',') + 1
        private val padding = when {
            url.endsWith("==") -> 2
            url.endsWith("=") -> 1
            else -> 0
        }

        override fun contentType() = type
        override fun contentLength() = (url.length - start - padding) * 3L / 4

        override fun writeTo(sink: BufferedSink) {
            val decoder = Base64.getDecoder()
            var offset = start
            while (offset < url.length) {
                val end = minOf(offset + 64 * 1024, url.length)
                sink.write(decoder.decode(url.substring(offset, end)))
                offset = end
            }
        }
    }

    suspend fun upload(call: Call): String = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                val id = try {
                    response.use {
                        if (it.code == 404) throw FilesNotFound()
                        if (!it.isSuccessful) throw IOException("Astra Files 上传失败：HTTP ${it.code}")
                        (JSONObject(it.body?.string().orEmpty()).opt("id") as? String)?.takeIf(String::isNotBlank)
                            ?: throw IOException("Astra Files 未返回文件 ID")
                    }
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                    return
                }
                continuation.resume(id)
            }
        })
    }
}
