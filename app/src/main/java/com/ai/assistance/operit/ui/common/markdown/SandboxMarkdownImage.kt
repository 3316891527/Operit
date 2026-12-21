package com.ai.assistance.operit.ui.common.markdown

import android.content.Context
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.ImageRequest
import com.ai.assistance.operit.util.files.PathMapper
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import okio.buffer
import okio.source

/** 只解释本机终端直接输出的图片，不把聊天中的地址当成任意宿主文件。 */
internal data class SandboxMarkdownImage(private val address: String) {
    private val name: String
        get() {
            val path = runCatching { URI(address).path }.getOrNull()
            if (!address.startsWith("sandbox:/mnt/data/") || '?' in address || '#' in address || path == null) {
                throw IOException("无效的本机图片地址")
            }
            val fileName = path.removePrefix("/mnt/data/")
            if (fileName.startsWith('.') || fileName.any { it == '/' || it == '\\' || it.isISOControl() }) {
                throw IOException("图片不在本机输出目录中")
            }
            return fileName
        }

    val extension: String get() = name.substringAfterLast('.', "").lowercase()
    val mime: String get() = when (val ext = extension) {
        "jpg", "jpeg" -> "image/jpeg"
        "png", "gif", "webp", "bmp", "avif", "heic" -> "image/$ext"
        else -> throw IOException("不支持的本机图片格式")
    }

    fun open(context: Context): InputStream = open(File(PathMapper.mapLinuxPath(context, "/")))

    internal fun open(root: File): InputStream {
        // 不在主线程解析宿主路径，也不向诊断日志传递包含私有目录的系统异常。
        mime
        val fileName = name
        try {
            val mount = root.toPath().resolve("mnt")
            val output = mount.resolve("data")
            val file = output.resolve(fileName)
            if (!Files.isDirectory(root.toPath(), NOFOLLOW_LINKS) || !Files.isDirectory(mount, NOFOLLOW_LINKS) ||
                !Files.isDirectory(output, NOFOLLOW_LINKS) || !Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                throw IOException()
            }
            return Files.newInputStream(file, NOFOLLOW_LINKS)
        } catch (_: IOException) {
            throw IOException("本机终端输出目录中没有可读取的图片")
        }
    }
}

internal fun sandboxImageOrNull(address: String): SandboxMarkdownImage? =
    if (address.startsWith("sandbox:", ignoreCase = true)) SandboxMarkdownImage(address) else null

internal fun markdownImageRequest(context: Context, address: String): ImageRequest {
    val builder = ImageRequest.Builder(context).crossfade(true)
    val image = sandboxImageOrNull(address) ?: return builder.data(address).build()
    return builder.data(image).fetcherFactory<SandboxMarkdownImage> { data, options, _ ->
        Fetcher {
            SourceResult(
                source = ImageSource(data.open(options.context).source().buffer(), options.context),
                mimeType = data.mime,
                dataSource = DataSource.DISK,
            )
        }
    }.build()
}
