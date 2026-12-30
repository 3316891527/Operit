package com.ai.assistance.operit.core.workspace.files

import java.io.File
import kotlinx.serialization.Serializable

/** 仅存于本次编辑会话。归档口令和写入能力不能进入持久记录。 */
internal class ArchiveTextTarget(
    val cachePath: String,
    val archivePath: String,
    val entryPath: String,
    val signed: Boolean,
    val write: (suspend (String, String) -> Unit)?,
)

/** 打开文件时携带来源，保存和预览不依赖当前浏览目录。 */
@Serializable
data class OpenFileInfo(
    val path: String,
    val content: String,
    val lastModified: Long,
    val name: String = File(path).name,
    val mimeType: String = "",
    val environment: String = "android",
    val initialLine: Int? = null,
    // 源文件编码随标签和副本传递；旧序列化记录使用原来的 UTF-8 语义。
    internal val textEncoding: String = "UTF8",
) {
    // 归档回写目标与预览快照都只随本次打开传递。
    @kotlinx.serialization.Transient
    internal var archiveTarget: ArchiveTextTarget? = null

    @kotlinx.serialization.Transient
    internal var imageSiblings: List<OpenFileInfo> = emptyList()
}

internal val OpenFileInfo.key: String
    get() = "$environment:$path"

/** 同一标签的文本视图共用内存内容；切到只读查看器之前必须保存修改。 */
internal fun OpenFileInfo.reopenAs(request: OpenFileInfo, unsaved: Boolean): OpenFileInfo? {
    require(key == request.key)
    if (mimeType == request.mimeType) return this
    if (request.isReadOnlyPreview && unsaved) return null
    val opened = if (isReadOnlyPreview || request.isReadOnlyPreview) request else copy(mimeType = request.mimeType)
    if (opened.archiveTarget == null) opened.archiveTarget = archiveTarget
    return opened
}
