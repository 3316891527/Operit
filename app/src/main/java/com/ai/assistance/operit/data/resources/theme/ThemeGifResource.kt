package com.ai.assistance.operit.data.resources.theme

import com.ai.assistance.operit.data.theme.script.ThemeResourceLimit

/** 解码前检查逻辑画布和每帧矩形。跳过压缩数据块，不为每帧分配像素数组。 */
internal fun themeGifPixels(path: String, bytes: ByteArray): Long {
    ThemeResourceLimit.AssetBytes.check(bytes.size.toLong(), resource = path)
    fun valid(condition: Boolean) = require(condition) { "Invalid theme GIF: $path" }
    valid(bytes.size >= 14 && String(bytes, 0, 6, Charsets.US_ASCII) in setOf("GIF87a", "GIF89a"))
    var cursor = 6
    fun read(): Int {
        valid(cursor < bytes.size)
        return bytes[cursor++].toInt() and 255
    }
    fun word() = read() or (read() shl 8)
    fun skip(count: Int) {
        valid(count <= bytes.size - cursor)
        cursor += count
    }
    fun palette(flags: Int) {
        if (flags and 128 != 0) skip(3 * (2 shl (flags and 7)))
    }
    fun blocks(): Boolean {
        val start = cursor
        while (true) {
            val size = read()
            if (size == 0) return cursor > start + 1
            skip(size)
        }
    }
    val width = word()
    val height = word()
    valid(width > 0 && height > 0)
    val pixels = width.toLong() * height
    ThemeResourceLimit.BitmapPixels.check(pixels, resource = path)
    val flags = read()
    skip(2)
    palette(flags)
    var hasFrame = false
    while (true) {
        when (read()) {
            0x21 -> { read(); blocks() }
            0x2c -> {
                val x = word()
                val y = word()
                val w = word()
                val h = word()
                valid(w > 0 && h > 0 && x + w <= width && y + h <= height)
                val frameFlags = read()
                valid((flags or frameFlags) and 128 != 0)
                palette(frameFlags)
                valid(read() in 2..8 && blocks())
                hasFrame = true
            }
            0x3b -> {
                valid(hasFrame && cursor == bytes.size)
                return pixels
            }
            else -> throw IllegalArgumentException("Invalid theme GIF block: $path")
        }
    }
}
