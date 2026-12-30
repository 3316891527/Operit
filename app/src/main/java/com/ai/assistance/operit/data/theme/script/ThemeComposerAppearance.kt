package com.ai.assistance.operit.data.theme.script

import kotlinx.serialization.Serializable

/** 文件标签只保存外观，不向脚本传递附件信息。 */
@Serializable
data class ThemeAttachmentChip(val labelMaxWidth: Float = 80f)

/** 省略颜色保留原生渐变；只有起点时使用纯色。宽度为零关闭展开指示。 */
@Serializable
data class ThemeMenuRing(
    val width: Float,
    val startColor: String? = null,
    val endColor: String? = null,
)

@Serializable
data class ThemeMenuIndicator(
    val rotationDegrees: Float? = null,
    val ring: ThemeMenuRing? = null,
)

internal const val ATTACHMENT_CHIP_ID = "composer.attachment.chip"
internal const val ATTACHMENT_FILE_ICON_ID = "composer.attachment.chip.file"

/** 菜单与触发按钮分别编辑，只在预览时建立展开状态关联。 */
internal val composerMenuButtons = mapOf(
    "attachmentMenu" to "composer.attachment",
    "chatSettingsMenu" to "composer.settings",
)

internal fun ThemeMenuIndicator?.rotationFor(actionId: String): Float =
    this?.rotationDegrees ?: when (actionId) {
        "composer.attachment" -> 45f
        "composer.settings" -> 0f
        else -> error("不支持菜单反馈的按钮：$actionId")
    }
