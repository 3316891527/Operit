package com.ai.assistance.operit.api.chat.provider.openai.astra

import java.io.IOException
import org.json.JSONObject

/** Files 不存在时才使用官方客户端读取协议。视频 ID 仅在当前尝试内解析，不接受远端路径。 */
internal class AstraClientVideo(private val root: JSONObject, private val sources: Map<String, String>) {
    // https://developers.openai.com/api/docs/guides/tools-video-understanding/#read-video-in-your-app
    init {
        // 无状态回放需要完整输出，不能把中间工具调用直接交给聊天的流式处理器。
        root.put("store", false).put("stream", false).put("parallel_tool_calls", false)
        root.remove("stream_options")
        if (root.has("previous_response_id") && !root.isNull("previous_response_id")) {
            throw IOException("Astra Files 返回 404，客户端视频读取需要完整对话历史")
        }
        val include = root.optJSONArray("include") ?: org.json.JSONArray().also { root.put("include", it) }
        val reasoning = "reasoning.encrypted_content"
        if ((0 until include.length()).none { include.optString(it) == reasoning }) include.put(reasoning)
    }

    suspend fun complete(
        first: String,
        read: suspend (String, JSONObject) -> Any,
        post: suspend (JSONObject) -> String,
    ): String {
        val input = root.getJSONArray("input")
        val seen = mutableSetOf<String>()
        var response = JSONObject(first)
        val totals = JSONObject()
        repeat(9) { round ->
            if (response.has("error") && !response.isNull("error")) return response.toString()
            val output = response.optJSONArray("output") ?: throw IOException("Astra 客户端视频响应缺少 output")
            response.optJSONObject("usage")?.let { accumulate(totals, it) }
            val requests = (0 until output.length()).mapNotNull { output.optJSONObject(it) }.filter {
                it.optString("type") in setOf("video_metadata_call", "video_read_call")
            }
            if (requests.isEmpty()) {
                if (totals.length() > 0) response.put("usage", totals)
                return response.toString()
            }
            if (round == 8 || requests.size > 8 || response.optString("status") != "completed") {
                throw IOException("Astra 客户端视频读取未完成或超过轮次限制")
            }
            for (call in requests) {
                val segment = call.getString("type") == "video_read_call"
                val client = call.optString("execution") == "client" || (segment && call.isNull("execution"))
                if (!client || !call.isNull("file_id") || call.opt("video_id") !is String || call.optString("video_id") !in sources ||
                    call.opt("call_id") !is String || call.optString("call_id").isBlank() || !seen.add(call.getString("call_id")) ||
                    (segment && call.optString("status") != "completed")) {
                    throw IOException("Astra 返回了无效的视频读取请求")
                }
                call.put("execution", "client")
            }
            // 保留原顺序、加密推理与 compression，随后按调用顺序追加结果。
            for (index in 0 until output.length()) input.put(output.get(index))
            for (call in requests) {
                val type = call.getString("type")
                val result = JSONObject().put("type", "${type}_output").put("execution", "client")
                    .put("call_id", call.getString("call_id"))
                if (type == "video_read_call") result.put("status", "completed")
                input.put(result.put("output", read(sources.getValue(call.getString("video_id")), call)))
            }
            response = JSONObject(post(root))
        }
        throw IOException("Astra 客户端视频读取未返回结果")
    }

    private fun accumulate(total: JSONObject, usage: JSONObject) {
        for (key in usage.keys()) {
            when (val value = usage.opt(key)) {
                is Number -> total.put(key, total.optLong(key) + value.toLong())
                is JSONObject -> {
                    val details = total.optJSONObject(key) ?: JSONObject().also { total.put(key, it) }
                    accumulate(details, value)
                }
            }
        }
    }
}
