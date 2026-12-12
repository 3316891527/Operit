package com.ai.assistance.operit.api.chat.runtime

import android.net.Uri
import android.os.Environment
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.File
import java.io.FileOutputStream

/** 只负责生成图片的本地存储，不依赖供应商协议或响应状态。 */
private fun getOutputImagesDir(): File {
    val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    return File(downloadsDir, "Operit/output images")
}

private fun fileExtensionForImageMime(mimeType: String): String {
    return when (mimeType.lowercase().substringBefore(';')) {
        "image/png" -> "png"
        "image/jpeg", "image/jpg" -> "jpg"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> "png"
    }
}

internal fun writeOutputImage(bytes: ByteArray, mimeType: String, prefix: String): Uri? {
    return try {
        val dir = getOutputImagesDir()
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val ext = fileExtensionForImageMime(mimeType)
        val fileName = "${prefix}_${System.currentTimeMillis()}.$ext"
        val outFile = File(dir, fileName)
        FileOutputStream(outFile).use { it.write(bytes) }
        Uri.fromFile(outFile)
    } catch (e: Exception) {
        AppLogger.e("AIService", "保存输出图片失败", e)
        null
    }
}
