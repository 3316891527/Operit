package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import com.ai.assistance.operit.core.files.transfer.BinaryFileIo
import com.ai.assistance.operit.core.tools.builtin.ToolGetter
import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceLocation
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceSearchRepository
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.RandomAccessFile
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

private data class SqliteSourcePart(val path: String, val size: Long?, val modified: FileTime?, val fileKey: Any? = null)

// 保留原始异常，禁止 Android 默认损坏处理删除文件。
private val preserveDatabaseOnError = DatabaseErrorHandler { }

/** 文件复制、SQLite 连接及临时目录的生命周期由同一个协程管理。 */
internal suspend fun <T> withWorkspaceSqliteSnapshot(
    context: Context,
    file: OpenFileInfo,
    use: suspend (WorkspaceSqliteReader) -> T,
): T {
    var directory: File? = null
    var reader: WorkspaceSqliteReader? = null
    try {
        val session = withContext(Dispatchers.IO) {
            val temporary = Files.createTempDirectory(context.cacheDir.toPath(), "workspace-sqlite-").toFile()
            directory = temporary
            val snapshot = copyWorkspaceSqliteSource(context, file, temporary)
            val database = SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READONLY, preserveDatabaseOnError)
            WorkspaceSqliteReader(database).also { reader = it }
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

private suspend fun copyWorkspaceSqliteSource(context: Context, file: OpenFileInfo, directory: File): File {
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

    suspend fun copy(part: SqliteSourcePart, target: File) {
        val bytes = tools.openBinaryInput(part.path, file.environment).use { input ->
            target.outputStream().use { output -> BinaryFileIo.copy(input.stream, output) { execution.ensureActive() } }
        }
        if (part.size != null && part.size != bytes) throw WorkspaceSqliteSourceChanged()
    }

    val before = sourceParts()
    val main = checkNotNull(before[0])
    val wal = before[1]
    val journal = before[2]
    if (journal != null && journal.size != 0L) {
        val activeJournal = tools.openBinaryInput(journal.path, file.environment).use { input ->
            try {
                DataInputStream(input.stream).readLong() == 0xD9D505F920A163D7UL.toLong()
            } catch (_: EOFException) {
                false
            }
        }
        if (activeJournal) throw WorkspaceSqliteSourceChanged()
    }
    val snapshot = File(directory, "preview.sqlite")
    copy(main, snapshot)
    if (wal != null && wal.size != 0L) copy(wal, File(directory, "preview.sqlite-wal"))
    if (before != sourceParts()) throw WorkspaceSqliteSourceChanged()
    execution.ensureActive()

    val usesWal = RandomAccessFile(snapshot, "r").use { input ->
        val header = ByteArray(16)
        input.readFully(header)
        require(header.contentEquals("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)))
        input.seek(18)
        val writeVersion = input.readUnsignedByte()
        val readVersion = input.readUnsignedByte()
        writeVersion == 2 || readVersion == 2
    }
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
