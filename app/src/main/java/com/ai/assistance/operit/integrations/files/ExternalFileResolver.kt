package com.ai.assistance.operit.integrations.files

import com.ai.assistance.operit.ui.features.conversation.workspace.browser.properties.WorkspacePropertyAccess

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.system.Os
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.packTool.install.PackageFileImportSupport
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.ui.features.conversation.workspace.text.WORKSPACE_TEXT_PREVIEW_LIMIT_BYTES
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class ExternalFileRequest(val uri: Uri, val mime: String?) {
    val id = UUID.randomUUID().toString()
}

internal data class ExternalFile(
    val id: String,
    val name: String,
    val kind: ExternalFileKind,
    val file: File? = null,
    val directory: File? = null,
    val temporary: Boolean = false,
)

internal object ExternalFileResolver {
    private const val reserve = 32L * 1024 * 1024
    private const val lifetime = 24L * 60 * 60 * 1000
    private val pruned = java.util.concurrent.atomic.AtomicBoolean()

    // 不把外部提供的显示名称、URI 路径或 _data 当成本机文件路径。
    private fun sharedStorageFile(path: String): File? {
        val root = Environment.getExternalStorageDirectory().canonicalFile
        val file = File(path).canonicalFile
        return file.takeIf { it.path.startsWith(root.path + "/") && it.isFile && it.canRead() }
    }

    private suspend fun readableParent(context: Context, file: File): File? {
        val parent = file.parentFile ?: return null
        val names = runCatching { parent.list() }.getOrNull()
        if (names != null) return parent.takeIf { file.name in names }
        return try {
            val listing = AIToolHandler.getInstance(context).executeTool(AITool("list_files", listOf(
                ToolParameter("path", parent.path), ToolParameter("environment", "android"),
            )))
            parent.takeIf { listing.success && (listing.result as? DirectoryListingData)?.entries?.any { it.name == file.name } == true }
        } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
    }

    suspend fun resolve(context: Context, request: ExternalFileRequest): ExternalFile = withContext(Dispatchers.IO) {
        val uri = request.uri
        val resolver = context.contentResolver
        val direct = if (uri.scheme == "file") requireNotNull(sharedStorageFile(requireNotNull(uri.path))) else null
        require(direct != null || uri.scheme == "content")
        val name = ExternalFilePolicy.safeName(direct?.name ?: PackageFileImportSupport.queryDisplayName(context, uri))
        val mime = request.mime?.takeUnless { it == "*/*" || it == "application/octet-stream" }
            ?: runCatching { resolver.getType(uri) }.getOrNull()
        val kind = ExternalFilePolicy.classify(name, mime)
        val result = ExternalFile(request.id, name, kind)
        if (kind !in setOf(ExternalFileKind.APK, ExternalFileKind.TEXT, ExternalFileKind.SCRIPT)) return@withContext result
        val apk = kind == ExternalFileKind.APK
        val limit = if (apk) Long.MAX_VALUE else WORKSPACE_TEXT_PREVIEW_LIMIT_BYTES
        val root = File(context.cacheDir, "external_files")
        val folder = File(root, UUID.randomUUID().toString())
        try {
            var original = direct
            val usable = requireNotNull(resolver.openFileDescriptor(uri, "r")).let { descriptor ->
                android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                    if (original == null) {
                        original = runCatching {
                            val path = Os.readlink("/proc/self/fd/${descriptor.fd}")
                            val source = Os.fstat(descriptor.fileDescriptor)
                            sharedStorageFile(path)?.takeIf {
                                val local = Os.stat(it.path)
                                it.name == name && source.st_dev == local.st_dev && source.st_ino == local.st_ino
                            }
                        }.getOrNull()
                    }
                    val candidate = original
                    // 单文件只读授权不升级为原件写入权限。
                    val canUsePath = candidate != null && runCatching {
                        WorkspacePropertyAccess(context).requireReadable(candidate)
                    }.isSuccess
                    if (candidate != null && canUsePath && (direct != null || apk) &&
                        (!apk || ExternalFilePolicy.isApk(candidate.name)) &&
                        (!apk || readableParent(context, candidate) != null)
                    ) {
                        require(candidate.length() <= limit)
                        candidate
                    } else {
                        check(folder.mkdirs())
                        val copy = File(folder, if (apk) ExternalFilePolicy.apkName(name) else name)
                        val budget = minOf(limit, root.usableSpace - reserve)
                        val buffer = ByteArray(64 * 1024)
                        var size = 0L
                        copy.outputStream().use { output ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                size += count
                                check(size <= budget)
                                output.write(buffer, 0, count)
                            }
                        }
                        copy
                    }
                }
            }
            val script = kind == ExternalFileKind.SCRIPT && usable.bufferedReader().use { reader ->
                val header = CharArray(128 * 1024)
                var end = 0
                while (end < header.size) {
                    val count = reader.read(header, end, header.size - end)
                    if (count < 0) break
                    end += count
                }
                ExternalFilePolicy.isPlugin(String(header, 0, end))
            }
            val parent = if (apk && usable.parentFile != folder) usable.parentFile else null
            result.copy(kind = if (kind == ExternalFileKind.SCRIPT && !script) ExternalFileKind.TEXT else kind,
                file = usable, directory = parent, temporary = usable.parentFile == folder)
        } catch (failure: Exception) {
            folder.listFiles()?.forEach { it.delete() }
            folder.delete()
            throw failure
        }
    }

    fun prune(context: Context) {
        if (!pruned.compareAndSet(false, true)) return
        val cutoff = System.currentTimeMillis() - lifetime
        File(context.cacheDir, "external_files").listFiles()?.forEach { dir ->
            if (dir.lastModified() < cutoff && !java.nio.file.Files.isSymbolicLink(dir.toPath()) &&
                dir.listFiles()?.none { it.lastModified() >= cutoff } == true) {
                dir.listFiles()?.forEach { it.delete() }
                dir.delete()
            }
        }
    }
}
