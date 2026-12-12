package com.ai.assistance.operit.api.chat.llmprovider

import okhttp3.MediaType
import okhttp3.RequestBody
import okio.BufferedSink
import okio.utf8Size
import org.json.JSONArray
import org.json.JSONObject

/** 接管本次请求已经定稿的 JSON 树，计长和每次重发都从同一份内容开始。 */
internal class StreamingJsonRequestBody(
    internal val root: JSONObject,
    private val mediaType: MediaType,
) : RequestBody() {
    // 上传引用在发送前才确定，首次计长后不再修改请求树。
    private val length by lazy { JsonUtf8Writer(null).apply { write(root) }.byteCount }

    override fun contentType(): MediaType = mediaType
    override fun contentLength(): Long = length
    override fun writeTo(sink: BufferedSink) = JsonUtf8Writer(sink).write(root)
}

private class JsonUtf8Writer(private val sink: BufferedSink?) {
    var byteCount = 0L
        private set

    fun write(value: Any?) {
        when (value) {
            is JSONObject -> {
                ascii("{")
                val names = value.keys()
                while (names.hasNext()) {
                    val name = names.next()
                    quoted(name)
                    ascii(":")
                    write(value.get(name))
                    if (names.hasNext()) ascii(",")
                }
                ascii("}")
            }
            is JSONArray -> {
                ascii("[")
                for (index in 0 until value.length()) {
                    if (index > 0) ascii(",")
                    write(value.opt(index))
                }
                ascii("]")
            }
            null, JSONObject.NULL -> ascii("null")
            is Boolean -> ascii(value.toString())
            is Number -> ascii(JSONObject.numberToString(value))
            else -> quoted(value.toString())
        }
    }

    private fun quoted(value: String) {
        ascii("\"")
        var start = 0
        for (index in value.indices) {
            val code = value[index].code
            val escape = if (code < escapes.size) escapes[code] else null
            if (escape != null) {
                text(value, start, index)
                ascii(escape)
                start = index + 1
            }
        }
        text(value, start, value.length)
        ascii("\"")
    }

    private fun ascii(value: String) {
        if (sink == null) byteCount += value.length else sink.writeUtf8(value)
    }

    private fun text(value: String, start: Int, end: Int) {
        if (sink == null) {
            byteCount += value.utf8Size(start, end)
            return
        }
        // Okio 会先把整个传入区间编码到缓冲区。限制区间大小，并让一个代理对在同一块内编码。
        var offset = start
        while (offset < end) {
            var next = offset + minOf(2048, end - offset)
            if (next < end && value[next - 1].isHighSurrogate() && value[next].isLowSurrogate()) next--
            sink.writeUtf8(value, offset, next)
            offset = next
        }
    }
}

// 对齐 Android JSONStringer 的紧凑字符串格式，包括斜杠与小写十六进制控制符转义。
private val escapes = arrayOfNulls<String>('\\'.code + 1).apply {
    val hex = "0123456789abcdef"
    for (code in 0..31) this[code] = "\\u00${hex[code ushr 4]}${hex[code and 15]}"
    this['\b'.code] = "\\b"
    this['\t'.code] = "\\t"
    this['\n'.code] = "\\n"
    this['\u000c'.code] = "\\f"
    this['\r'.code] = "\\r"
    this['\"'.code] = "\\\""
    this['/'.code] = "\\/"
    this['\\'.code] = "\\\\"
}
