package com.ai.assistance.operit.ui.common.composedsl

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import coil.compose.rememberAsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.ai.assistance.operit.core.tools.packTool.business.ToolPkgBusinessPaths
import com.ai.assistance.operit.core.tools.packTool.business.ToolPkgImageSource
import com.ai.assistance.operit.core.tools.packTool.business.toolPkgBusinessPaths
import com.ai.assistance.operit.ui.common.image.currentAppImageLoader
import java.io.File
import java.io.IOException
import java.net.URISyntaxException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val LocalToolPkgImageHost = staticCompositionLocalOf<ToolPkgImageHost?> { null }

/** 每个执行会话独立持有挂载和缓存域，节点属性不能指定归属包。 */
internal class ToolPkgImageHost(createPaths: () -> ToolPkgBusinessPaths) {
    private val paths by lazy(createPaths)
    val cacheScope = "toolpkg:${UUID.randomUUID()}"

    suspend fun file(source: String): File? = withContext(Dispatchers.IO) {
        // 拒绝的虚拟路径不是系统文件名，不能再转交给其他解码器。
        try {
            paths.resolve(ToolPkgImageSource.path(source)).takeIf { it.isFile }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: URISyntaxException) {
            null
        }
    }
}

@Composable
internal fun rememberToolPkgImageHost(owner: String?, session: Any): ToolPkgImageHost? {
    val context = LocalContext.current.applicationContext
    return remember(context, owner, session) {
        owner?.let { ToolPkgImageHost { toolPkgBusinessPaths(context, it) } }
    }
}

internal fun Map<String, Any?>.imageSourceOrNull(): String? =
    stringOrNull("url") ?: stringOrNull("uri") ?: stringOrNull("path") ?: stringOrNull("fileUri") ?: stringOrNull("src")

private fun nativeImageModel(source: String): Any = when {
    source.startsWith("content://", true) || source.startsWith("file://", true) ||
        source.startsWith("android.resource://", true) -> Uri.parse(source)
    source.startsWith('/') || Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(source) -> File(source)
    else -> source
}

@Composable
internal fun rememberToolPkgImagePainter(source: String, animationKey: String?): Painter {
    val host = LocalToolPkgImageHost.current
    val playback = animationKey.takeIf { host != null }
    val context = LocalContext.current
    val loader = currentAppImageLoader()
    return key(host, source, playback) {
        val model = if (host != null && ToolPkgImageSource.isLocal(source)) {
            val file by produceState<File?>(null, host, source) { value = host.file(source) }
            file
        } else {
            remember(source) { nativeImageModel(source) }
        }
        val request = remember(context, model, host, playback) {
            if (host == null || model == null) model else ImageRequest.Builder(context).data(model).apply {
                // 重播必须创建新的解码实例，不能复用已停在最后一帧的 Drawable。
                if (playback != null) memoryCachePolicy(CachePolicy.DISABLED)
                else if (model is File) memoryCacheKey("${host.cacheScope}:${model.path}")
            }.build()
        }
        rememberAsyncImagePainter(model = request, imageLoader = loader)
    }
}
