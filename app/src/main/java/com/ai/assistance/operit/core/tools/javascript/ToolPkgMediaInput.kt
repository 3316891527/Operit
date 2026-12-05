package com.ai.assistance.operit.core.tools.javascript

import java.io.DataInputStream
import java.io.File
import java.util.Base64
import java.util.Locale

internal enum class ToolPkgMediaKind(val wireName: String) {
    IMAGE("image"),
    AUDIO("audio"),
    VIDEO("video");

    companion object {
        fun parse(value: String): ToolPkgMediaKind =
            entries.firstOrNull { it.wireName == value }
                ?: throw IllegalArgumentException("Media type must be image, audio, or video")
    }
}

internal object ToolPkgMediaInput {
    const val MAX_BYTES = 20 * 1024 * 1024
    private const val MAX_BASE64_LENGTH = ((MAX_BYTES + 2) / 3) * 4
    private val androidRoots = listOf("/sdcard", "/storage/emulated/0", "/data")

    data class Payload(val bytes: ByteArray, val mimeType: String?)

    fun fromBase64(kind: ToolPkgMediaKind, input: String, explicitMime: String): Payload {
        val value = input.trim()
        val dataOffset: Int
        val headerMime: String
        if (value.startsWith("data:")) {
            val comma = value.indexOf(',')
            require(comma >= 0) { "Media data URL is missing its payload" }
            val delimiter = value.indexOf(';', startIndex = 5)
            val mimeEnd = if (delimiter in 5 until comma) delimiter else comma
            headerMime = value.substring(5, mimeEnd).trim()
            dataOffset = comma + 1
        } else {
            headerMime = ""
            dataOffset = 0
        }
        val encodedLength = (dataOffset until value.length).count { !value[it].isWhitespace() }
        require(encodedLength > 0) { "Media bytes must not be empty" }
        require(encodedLength <= MAX_BASE64_LENGTH) { "Media input exceeds 20 MiB" }
        val mime = explicitMime.trim().ifEmpty { headerMime }
        if (kind != ToolPkgMediaKind.IMAGE) {
            require(mime.startsWith("${kind.wireName}/")) {
                "${kind.wireName} registration requires a MIME type starting with ${kind.wireName}/"
            }
        }
        val payload = value.substring(dataOffset)
        val encoded = if (payload.length == encodedLength) payload else payload.filterNot(Char::isWhitespace)
        val bytes = try {
            Base64.getDecoder().decode(encoded)
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid media Base64", error)
        }
        require(bytes.isNotEmpty()) { "Media bytes must not be empty" }
        require(bytes.size <= MAX_BYTES) { "Media input exceeds 20 MiB" }
        return Payload(bytes, mime.ifEmpty { null })
    }

    fun fromPath(kind: ToolPkgMediaKind, path: String): Payload {
        require('\u0000' !in path && '\\' !in path && ".." !in path.split('/') &&
            androidRoots.any { isInside(path, it) }) {
            "Unsupported Operit2 media path: $path"
        }
        val file = File(path).canonicalFile
        require(androidRoots.any { isInside(file.path, File(it).canonicalPath) }) {
            "Media path resolves outside the supported Android roots: $path"
        }
        val mime = mimeForPath(kind, path)
        return Payload(readBoundedFile(file), mime)
    }

    private fun isInside(path: String, root: String): Boolean = path == root || path.startsWith("$root/")

    internal fun readBoundedFile(file: File): ByteArray {
        require(file.isFile) { "Media path does not point to a regular file: ${file.path}" }
        val size = file.length()
        require(size > 0) { "Media bytes must not be empty" }
        require(size <= MAX_BYTES) { "Media input exceeds 20 MiB" }
        val bytes = ByteArray(size.toInt())
        // 只读取校验过的长度，文件在读取期间增长时也不会突破上限。
        DataInputStream(file.inputStream().buffered()).use { stream ->
            stream.readFully(bytes)
            require(stream.read() == -1) { "Media file changed size while reading" }
        }
        return bytes
    }

    internal fun mimeForPath(kind: ToolPkgMediaKind, path: String): String? {
        val extension = File(path).extension.lowercase(Locale.ROOT)
        val mime = when (kind) {
            ToolPkgMediaKind.IMAGE -> return null
            ToolPkgMediaKind.AUDIO -> when (extension) {
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                "m4a" -> "audio/mp4"
                "aac" -> "audio/aac"
                "flac" -> "audio/flac"
                "ogg" -> "audio/ogg"
                "opus" -> "audio/opus"
                else -> null
            }
            ToolPkgMediaKind.VIDEO -> when (extension) {
                "mp4" -> "video/mp4"
                "mkv" -> "video/x-matroska"
                "mov" -> "video/quicktime"
                "webm" -> "video/webm"
                "avi" -> "video/x-msvideo"
                "m4v" -> "video/x-m4v"
                else -> null
            }
        }
        requireNotNull(mime) { "${kind.wireName} file extension is not supported: $extension" }
        return mime
    }
}
