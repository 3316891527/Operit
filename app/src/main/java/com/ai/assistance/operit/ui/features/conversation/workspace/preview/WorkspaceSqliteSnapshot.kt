package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import com.ai.assistance.operit.core.workspace.files.WorkspaceSqliteHeader
import com.ai.assistance.operit.core.workspace.files.readWorkspaceSqliteHeader

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import com.ai.assistance.operit.core.tools.builtin.ToolGetter
import com.ai.assistance.operit.core.workspace.files.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceLocation
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceSearchRepository
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class WorkspaceSqliteSourceChanged : IllegalStateException()
internal class WorkspaceSqliteInsufficientSpace : IllegalStateException()
internal data class WorkspaceSqliteCopyProgress(val copied: Long, val total: Long?)

private const val SQLITE_COPY_RESERVE = 16L * 1024 * 1024
private val supportsReadOnlyWal: Boolean by lazy {
    SQLiteDatabase.create(null).use { database ->
        database.rawQuery("SELECT sqlite_version()", null).use { cursor ->
            check(cursor.moveToFirst())
            val version = cursor.getString(0).split('.').map { it.toIntOrNull() ?: 0 }
            version[0] > 3 || (version[0] == 3 && version[1] >= 22)
        }
    }
}

private data class SqliteSourcePart(val path: String, val size: Long?, val modified: FileTime?, val fileKey: Any? = null)

// 保留原始异常，禁止 Android 默认损坏处理删除文件。
private val preserveDatabaseOnError = DatabaseErrorHandler { }

/** 文件复制、SQLite 连接及临时目录的生命周期由同一个协程管理。 */
internal suspend fun <T> withWorkspaceSqliteReader(
    context: Context,
    file: OpenFileInfo,
    onCopy: (WorkspaceSqliteCopyProgress) -> Unit = {},
    use: suspend (WorkspaceSqliteReader) -> T,
): T {
    var directory: File? = null
    var reader: WorkspaceSqliteReader? = null
    try {
        val session = withContext(Dispatchers.IO) {
            val local = if (file.environment == "android") File(file.path).canonicalFile else null
            val localHeader = local?.takeIf { it.isFile && it.canRead() }?.let {
                requireNotNull(it.inputStream().use(::readWorkspaceSqliteHeader))
            }
            val path = if (localHeader != null && canReadInPlace(checkNotNull(local), localHeader)) {
                rejectActiveJournal(File("${local.path}-journal"))
                local
            } else {
                val temporary = Files.createTempDirectory(context.cacheDir.toPath(), "workspace-sqlite-").toFile()
                directory = temporary
                copyWorkspaceSqliteSource(context, file, temporary, onCopy)
            }
            val flags = SQLiteDatabase.OPEN_READONLY
            fun openConnection() = SQLiteDatabase.openDatabase(path.path, null, flags, preserveDatabaseOnError)
            WorkspaceSqliteReader(openConnection(), ::openConnection).also { reader = it }
        }
        return use(session)
    } finally {
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                reader?.close()
            } finally {
                directory?.deleteRecursively()
            }
        }
    }
}

private fun canReadInPlace(file: File, header: WorkspaceSqliteHeader): Boolean {
    if (!header.usesWal) return true
    if (!supportsReadOnlyWal) return false
    val wal = File("${file.path}-wal")
    val shm = File("${file.path}-shm")
    // WAL 读取需要共享内存索引。允许 SQLite 使用现有索引或在可写目录创建索引。
    return (wal.isFile && wal.canRead() && shm.isFile && shm.canRead()) || file.parentFile?.canWrite() == true
}

private fun rejectActiveJournal(journal: File) {
    if (journal.isFile && journal.length() > 0 && journal.inputStream().use(::isActiveSqliteJournal)) {
        throw WorkspaceSqliteSourceChanged()
    }
}

private fun isActiveSqliteJournal(input: java.io.InputStream): Boolean = try {
    DataInputStream(input).readLong() == 0xD9D505F920A163D7UL.toLong()
} catch (_: EOFException) {
    false
}

private suspend fun copyWorkspaceSqliteSource(
    context: Context, file: OpenFileInfo, directory: File, onCopy: (WorkspaceSqliteCopyProgress) -> Unit,
): File {
    val tools = ToolGetter.getFileSystemTools(context)
    val execution = currentCoroutineContext()
    val local = if (file.environment == "android") File(file.path).canonicalFile else null
    val sourcePath = local?.path ?: file.path
    val siblingPaths = listOf(sourcePath, "$sourcePath-wal", "$sourcePath-journal")
    val search = if (local == null) WorkspaceSearchRepository(context) else null
    suspend fun sourceParts(): List<SqliteSourcePart?> {
        if (search == null) return siblingPaths.map(::statLocalSqlitePart)
        search.beginSearch()
        val parent = sourcePath.substringBeforeLast('/', "").ifEmpty { "/" }
        val siblings = search.children(WorkspaceLocation(parent, file.environment)).associateBy { it.name }
        return siblingPaths.map { path ->
            siblings[path.substringAfterLast('/')]?.let { entry ->
                check(!entry.directory && !entry.symbolicLink)
                SqliteSourcePart(path, entry.size, entry.modified?.let(FileTime::fromMillis))
            }
        }
    }

    val before = sourceParts()
    val main = checkNotNull(before[0])
    val wal = before[1]
    val journal = before[2]
    if (journal != null && journal.size != 0L && tools.openBinaryInput(journal.path, file.environment).use {
            isActiveSqliteJournal(it.stream)
        }) throw WorkspaceSqliteSourceChanged()

    val parts = listOfNotNull(main, wal?.takeIf { it.size != 0L })
    val total = if (parts.all { it.size != null }) parts.fold(0L) { sum, part -> Math.addExact(sum, checkNotNull(part.size)) } else null
    val capacity = (directory.usableSpace - SQLITE_COPY_RESERVE).coerceAtLeast(0)
    if (total != null && total > capacity) throw WorkspaceSqliteInsufficientSpace()
    val snapshot = File(directory, "preview.sqlite")
    val buffer = ByteArray(256 * 1024)
    var copied = 0L
    var lastReport = System.nanoTime()
    onCopy(WorkspaceSqliteCopyProgress(copied, total))
    for (part in parts) {
        val target = if (part == main) snapshot else File(directory, "preview.sqlite-wal")
        val start = copied
        tools.openBinaryInput(part.path, file.environment).use { input ->
            target.outputStream().buffered().use { output ->
                while (true) {
                    execution.ensureActive()
                    val count = input.stream.read(buffer)
                    if (count < 0) break
                    if (count > capacity - copied) throw WorkspaceSqliteInsufficientSpace()
                    output.write(buffer, 0, count)
                    copied += count
                    val now = System.nanoTime()
                    if (now - lastReport >= 150_000_000L) {
                        onCopy(WorkspaceSqliteCopyProgress(copied, total))
                        lastReport = now
                    }
                }
            }
        }
        if (part.size != null && part.size != copied - start) throw WorkspaceSqliteSourceChanged()
    }
    onCopy(WorkspaceSqliteCopyProgress(copied, total))
    if (before != sourceParts()) throw WorkspaceSqliteSourceChanged()
    execution.ensureActive()

    val usesWal = requireNotNull(snapshot.inputStream().use(::readWorkspaceSqliteHeader)).usesWal
    // 先在私有副本归并 WAL 已提交的页，使 Android 8 也能以只读方式打开预览。
    if (usesWal) {
        val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        SQLiteDatabase.openDatabase(snapshot.path, null, flags, preserveDatabaseOnError).use { database ->
            database.rawQuery("PRAGMA journal_mode=DELETE", null).use { cursor ->
                check(cursor.moveToFirst() && cursor.getString(0).equals("delete", ignoreCase = true))
            }
        }
    }
    return snapshot
}

private fun statLocalSqlitePart(path: String): SqliteSourcePart? {
    val attributes = try {
        Files.readAttributes(File(path).toPath(), BasicFileAttributes::class.java)
    } catch (_: NoSuchFileException) {
        return null
    }
    check(attributes.isRegularFile)
    return SqliteSourcePart(path, attributes.size(), attributes.lastModifiedTime(), attributes.fileKey())
}
