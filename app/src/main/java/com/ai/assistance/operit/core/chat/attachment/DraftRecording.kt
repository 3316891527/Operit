package com.ai.assistance.operit.core.chat.attachment

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** 只随本次录音进入内存草稿；从文件选择器导入的同名文件不会取得删除权。 */
internal class DraftRecording(
    private val file: File,
    val durationMs: Long,
    val waveform: List<Float>,
) {
    private val draftOwned = AtomicBoolean(true)

    fun asAttachment(): AttachmentInfo = AttachmentInfo(
        file.absolutePath, file.name, "audio/wav", file.length(),
    ).also { it.recording = this }

    /** 消息开始读取附件后，移除输入栏条目也不能删除发送链路仍使用的原件。 */
    fun retainForMessage() { draftOwned.set(false) }

    fun discard() {
        if (draftOwned.compareAndSet(true, false)) file.delete()
    }
}
