package com.ai.assistance.operit.data.model

/** 预览为 null 表示搜索未命中；空字符串仍是有效的占位消息。 */
data class LocatorPreviewRow(
    val timestamp: Long,
    val sender: String,
    val displayMode: String,
    val isFavorite: Boolean,
    val previewContent: String?,
    val contentLength: Int,
)
