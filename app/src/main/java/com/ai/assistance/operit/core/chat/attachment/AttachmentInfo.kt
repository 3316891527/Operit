package com.ai.assistance.operit.core.chat.attachment

/**
 * Data class to store information about an attachment This represents a file or content that can be
 * attached to a chat message
 */
data class AttachmentInfo(
        val filePath: String,
        val fileName: String,
        val mimeType: String,
        val fileSize: Long,
        val content: String = "" // Field to store inline content
) {
    // 草稿试听数据不改变附件的构造参数、持久化格式和消息标记。
    @Transient internal var recording: DraftRecording? = null

    internal fun renamed(name: String) = copy(fileName = name).also { it.recording = recording }
}


/** A replacement destination captured from the draft that started an image edit. */
fun interface ImageAttachmentEditTarget {
    fun replace(attachment: AttachmentInfo): Boolean
}
