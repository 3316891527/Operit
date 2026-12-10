package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import java.io.InputStream

private val sqliteSignature = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

internal data class WorkspaceSqliteHeader(val usesWal: Boolean)

/** 读取签名、页大小与读写版本。短文件和非法头不进入 SQLite 引擎。 */
internal fun readWorkspaceSqliteHeader(input: InputStream): WorkspaceSqliteHeader? {
    val header = ByteArray(20)
    var offset = 0
    while (offset < header.size) {
        val read = input.read(header, offset, header.size - offset)
        if (read < 0) return null
        offset += read
    }
    if (sqliteSignature.indices.any { header[it] != sqliteSignature[it] }) return null
    val pageSize = ((header[16].toInt() and 255) shl 8) or (header[17].toInt() and 255)
    if (pageSize != 1 && (pageSize !in 512..32768 || pageSize and (pageSize - 1) != 0)) return null
    val write = header[18].toInt()
    val read = header[19].toInt()
    if (write !in 1..2 || read !in 1..2) return null
    return WorkspaceSqliteHeader(usesWal = write == 2 || read == 2)
}
