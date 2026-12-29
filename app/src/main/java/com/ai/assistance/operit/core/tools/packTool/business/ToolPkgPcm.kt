package com.ai.assistance.operit.core.tools.packTool.business

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 识别器接收单声道 16kHz 浮点采样。只接受可无损解释的 PCM16 WAV。 */
internal fun toolPkgPcm16(bytes: ByteArray): FloatArray {
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    fun tag() = String(ByteArray(4).also { data.get(it) }, Charsets.US_ASCII)
    require(data.remaining() >= 12 && tag() == "RIFF" && data.int == bytes.size - 8 && tag() == "WAVE") { "Invalid WAV container" }
    var format = false
    while (data.remaining() >= 8) {
        val name = tag()
        val length = data.int
        require(length in 0..data.remaining())
        val start = data.position()
        if (name == "fmt ") {
            require(length >= 16 && !format)
            if (data.short.toInt() != 1 || data.short.toInt() != 1 || data.int != 16000 || data.int != 32000 ||
                data.short.toInt() != 2 || data.short.toInt() != 16) throw UnsupportedOperationException("Expected mono 16kHz PCM16 WAV")
            format = true
        } else if (name == "data") {
            require(format && length > 0 && length % 2 == 0)
            return FloatArray(length / 2) { data.short / 32768f }
        }
        data.position(start + length + (length and 1))
    }
    throw IllegalArgumentException("Missing PCM samples")
}

/** 与转写端共用单声道、16 kHz、16 位小端格式。 */
internal fun encodeToolPkgWav(samples: ShortArray, start: Int, end: Int): ByteArray {
    require(start >= 0 && end in (start + 1)..samples.size && end - start <= 320_000)
    val length = (end - start) * 2
    return ByteBuffer.allocate(44 + length).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(length + 36); put("WAVEfmt ".toByteArray())
        putInt(16); putShort(1); putShort(1); putInt(16000); putInt(32000); putShort(2); putShort(16)
        put("data".toByteArray()); putInt(length)
        for (i in start until end) putShort(samples[i])
    }.array()
}
