package com.ai.assistance.operit.data.theme.script

import java.util.Locale

/** JPG and JPEG are the same supported bitmap format at every resource entry point. */
object ThemeAssetFormats {
    val bitmaps = setOf("png", "jpg", "jpeg", "webp")
    // 动图可作为普通图层和图标，九宫格只使用静态位图集合。
    val images = bitmaps + setOf("svg", "gif")
    val fonts = setOf("ttf", "otf")
    val resources = images + fonts

    fun extension(path: String): String = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
    fun isImage(path: String): Boolean = extension(path) in images
    fun isFont(path: String): Boolean = extension(path) in fonts
}
