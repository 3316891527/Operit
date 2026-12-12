package com.ai.assistance.operit.ui.features.extensions.packages.components

import android.content.res.AssetManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import com.ai.assistance.operit.ui.common.icons.rememberImageAssetPainter
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 内置市场与已安装扩展使用同一个主包名；不按显示名或子包名猜测资源路径。 */
internal object BuiltInExtensionLogos {
    private val indexes = mutableMapOf<Boolean, Map<String, String>>()

    @Synchronized
    fun path(assets: AssetManager, packageName: String, dark: Boolean = false): String? {
        val index = indexes.getOrPut(dark) {
            val result = mutableMapOf<String, String>()
            fun include(directory: String) {
                assets.list(directory).orEmpty().forEach { filename ->
                    result[filename.substringBeforeLast('.')] = "$directory/$filename"
                }
            }
            include("extension-logos")
            if (dark) include("extension-logos-dark")
            result
        }
        return index[packageName]
    }
}

@Composable
internal fun rememberBuiltInExtensionLogo(packageName: String, size: Dp): Painter? {
    // 按应用表面实际亮度选稿，避免跟随系统而忽略手动主题。
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return key(packageName, dark) {
        val assets = LocalContext.current.assets
        val path by produceState<String?>(initialValue = null, assets) {
            value = try {
                withContext(Dispatchers.IO) { BuiltInExtensionLogos.path(assets, packageName, dark) }
            } catch (error: IOException) {
                AppLogger.w("ExtensionLogo", "无法读取内置扩展图标目录", error)
                null
            }
        }
        val asset = path
        if (asset == null) null else rememberImageAssetPainter(asset, size)
    }
}

/** 只保留原布局的占位尺寸，图片自身决定边缘、底色与留白。 */
@Composable
internal fun ExtensionTitleLogo(
    title: String,
    logo: Painter?,
    size: Dp,
    style: TextStyle,
    enabled: Boolean = true,
    contentDescription: String? = null,
) {
    if (logo != null) {
        val filter = if (enabled) null else remember {
            ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
        }
        Image(
            painter = logo,
            contentDescription = contentDescription,
            modifier = Modifier.size(size),
            contentScale = ContentScale.Fit,
            colorFilter = filter,
            alpha = if (enabled) 1f else 0.38f,
        )
    } else {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Text(
                text = remember(title) { extensionInitial(title) },
                style = style,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                color = if (enabled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
            )
        }
    }
}
