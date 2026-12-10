package com.ai.assistance.operit.core.tools.builtin.filesystem

import com.ai.assistance.operit.core.tools.DirectoryListingData.FileEntry
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val permissionTexts = Array(8) { bits ->
    val read = if (bits and 4 != 0) 'r' else '-'
    val write = if (bits and 2 != 0) 'w' else '-'
    val execute = if (bits and 1 != 0) 'x' else '-'
    "$read$write$execute$read-$execute$read-$execute"
}

internal fun localFilePermissions(file: File): String {
    var bits = 0
    if (file.canRead()) bits = bits or 4
    if (file.canWrite()) bits = bits or 2
    if (file.canExecute()) bits = bits or 1
    return permissionTexts[bits]
}

internal fun readLocalDirectory(directory: File, checkActive: () -> Unit): List<FileEntry> {
    val entries = ArrayList<FileEntry>()
    val format = SimpleDateFormat("MMM dd HH:mm", Locale.US)
    val modified = Date(0)
    checkActive()
    // 枚举器只持有当前项；权限探测沿用实际调用身份对符号链接和目标的访问语义。
    Files.newDirectoryStream(directory.toPath()).use { paths ->
        for (path in paths) {
            checkActive()
            val file = path.toFile()
            modified.time = file.lastModified()
            entries += FileEntry(file.name, file.isDirectory, file.length(), localFilePermissions(file), format.format(modified))
        }
    }
    return entries
}
