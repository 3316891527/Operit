package com.ai.assistance.operit.ui.features.conversation.workspace

import com.ai.assistance.operit.ui.features.conversation.workspace.preview.isReadOnlyPreview
import java.io.File
import kotlinx.serialization.Serializable

/** 打开文件时携带来源，保存和预览不依赖当前浏览目录。 */
@Serializable
data class OpenFileInfo(
    val path: String,
    val content: String,
    val lastModified: Long,
    val name: String = File(path).name,
    val mimeType: String = "",
    val environment: String = "android",
    val initialLine: Int? = null
)

internal val OpenFileInfo.key: String
    get() = "$environment:$path"

/** 同一标签的文本视图共用内存内容；切到只读查看器之前必须保存修改。 */
internal fun OpenFileInfo.reopenAs(request: OpenFileInfo, unsaved: Boolean): OpenFileInfo? {
    require(key == request.key)
    if (mimeType == request.mimeType) return this
    if (request.isReadOnlyPreview && unsaved) return null
    return if (isReadOnlyPreview || request.isReadOnlyPreview) request else copy(mimeType = request.mimeType)
}
