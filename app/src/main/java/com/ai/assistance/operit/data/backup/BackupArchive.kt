package com.ai.assistance.operit.data.backup

import java.io.File
import java.io.IOException

internal enum class ArchiveKind { SNAPSHOT, DATABASE, CHAT, CHARACTER, MEMORY, MODEL }

internal data class BackupArchive(
    val file: File,
    val kind: ArchiveKind,
    val modified: Long,
    val bytes: Long,
) {
    // 同名旧版备份和新版备份可同时存在。路径复用后也不能沿用旧选择。
    val key: String get() = "$modified:$bytes:${file.absolutePath}"

    fun isCurrent(): Boolean = bytes > 0L && file.isFile && file.canRead() &&
        file.lastModified() == modified && file.length() == bytes &&
        file.canonicalFile == file.parentFile?.canonicalFile?.resolve(file.name)
}

internal fun archiveKind(name: String): ArchiveKind? = when {
    name.startsWith("operit_raw_snapshot_") && name.endsWith(".zip") -> ArchiveKind.SNAPSHOT
    RoomDatabaseRestoreManager.isRoomDatabaseBackupFile(name) -> ArchiveKind.DATABASE
    (name.startsWith("chat_backup_") || name.startsWith("chat_export_")) &&
        name.substringAfterLast('.') in setOf("zip", "json", "html", "txt", "csv", "md") -> ArchiveKind.CHAT
    name.startsWith("character_cards_backup_") && name.endsWith(".json") -> ArchiveKind.CHARACTER
    name.startsWith("memory_backup_") && name.endsWith(".json") -> ArchiveKind.MEMORY
    name.startsWith("model_config_backup_") && name.endsWith(".json") -> ArchiveKind.MODEL
    else -> null
}

internal data class ArchiveIndex(val files: List<BackupArchive>, val incomplete: Boolean)

/** 只枚举已知目录的直接子文件，不读备份内容，也不递归扫描下载区。 */
internal fun loadArchiveIndex(): ArchiveIndex = scanArchiveDirectories(
    listOf(
        OperitBackupDirs.operitRootDir(), OperitBackupDirs.rawSnapshotDir(),
        OperitBackupDirs.roomDbDir(), OperitBackupDirs.chatDir(),
        OperitBackupDirs.characterCardsDir(), OperitBackupDirs.memoryDir(),
        OperitBackupDirs.modelConfigDir(),
    )
)

internal fun scanArchiveDirectories(directories: List<File>): ArchiveIndex {
    var incomplete = false
    val files = mutableListOf<BackupArchive>()
    for (dir in directories.distinct()) {
        try {
            val folder = dir.canonicalFile
            val entries = dir.listFiles()
            if (entries == null) {
                incomplete = true
                continue
            }
            for (file in entries) {
                val kind = archiveKind(file.name) ?: continue
                if (!file.isFile || file.canonicalFile != folder.resolve(file.name)) continue
                files.add(BackupArchive(file, kind, file.lastModified(), file.length()))
            }
        } catch (_: SecurityException) {
            incomplete = true
        } catch (_: IOException) {
            incomplete = true
        }
    }
    return ArchiveIndex(files.sortedWith(compareByDescending<BackupArchive> { it.modified }
        .thenBy { it.file.absolutePath }), incomplete)
}

internal fun selectedSnapshot(snapshots: List<BackupArchive>, key: String?): BackupArchive? =
    snapshots.firstOrNull { it.kind == ArchiveKind.SNAPSHOT && (key == null || it.key == key) }
