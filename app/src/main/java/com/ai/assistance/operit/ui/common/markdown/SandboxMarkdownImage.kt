package com.ai.assistance.operit.ui.common.markdown

import com.ai.assistance.operit.core.files.sandbox.SandboxOutput
import com.ai.assistance.operit.core.files.sandbox.isSandboxLink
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
import okio.buffer
import okio.source

/** 只解释本机终端直接输出的图片，不把聊天中的地址当成任意宿主文件。 */
internal data class SandboxMarkdownImage(private val address: String) {
    private val output by lazy { SandboxOutput.parse(address) }
    val extension: String get() = output.name.substringAfterLast('.', "").lowercase()
    val mime: String get() = when (val ext = extension) {
        "jpg", "jpeg" -> "image/jpeg"
        "png", "gif", "webp", "bmp", "avif", "heic" -> "image/$ext"
        else -> throw IOException("不支持的本机图片格式")
    }

    fun open(context: Context): InputStream = open(File(PathMapper.mapLinuxPath(context, "/")))

    internal fun open(root: File): InputStream {
        mime
        return output.open(root)
    }
}
internal fun sandboxImageOrNull(address: String): SandboxMarkdownImage? =
    if (isSandboxLink(address)) SandboxMarkdownImage(address) else null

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
