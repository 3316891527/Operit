package com.ai.assistance.operit.integrations.files

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.system.Os
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.packTool.install.PackageFileImportSupport
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.WorkspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.isWorkspaceApk
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.workspaceApkName
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.properties.WorkspacePropertyAccess
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.workspaceMimeTypeForFile
import com.ai.assistance.operit.ui.features.conversation.workspace.text.WORKSPACE_TEXT_PREVIEW_LIMIT_BYTES
import com.ai.assistance.operit.util.files.FileUtils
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
    val route: WorkspaceFileRoute = WorkspaceFileRoute.SYSTEM,
    val mime: String = "application/octet-stream",
    val size: Long = 0,
) {
    fun importUri(context: Context, fallback: Uri): Uri = if (temporary && file != null) {
        androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    } else fallback
}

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
        val mime = (request.mime?.takeUnless { it == "*/*" || it == "application/octet-stream" }
            ?: runCatching { resolver.getType(uri) }.getOrNull()).orEmpty().substringBefore(';').trim().lowercase()
        val kind = ExternalFilePolicy.classify(name, mime)
        val result = ExternalFile(request.id, name, kind)
        if (kind == ExternalFileKind.THEME || kind == ExternalFileKind.PACKAGE) return@withContext result
        val apk = kind == ExternalFileKind.APK
        // 无扩展名的文档和媒体保留提供器的类型提示，不用外部名称推导磁盘路径。
        val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            ?.takeIf { it.matches(Regex("[a-zA-Z0-9]{1,12}")) && it != "bin" }
        val copyName = when {
            apk -> workspaceApkName(name)
            extension != null && !name.contains('.') && ExternalFilePolicy.classify("a.$extension", null) == ExternalFileKind.WORKSPACE -> "$name.$extension"
            else -> name
        }
        val root = File(context.cacheDir, "external_files")
        val folder = File(root, UUID.randomUUID().toString())
        try {
            var original = direct
            var usable = requireNotNull(resolver.openFileDescriptor(uri, "r")).let { descriptor ->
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
                    if (candidate != null && canUsePath && (direct != null && copyName == name || apk) &&
                        (!apk || isWorkspaceApk(candidate.name)) &&
                        (!apk || readableParent(context, candidate) != null)
                    ) {
                        candidate
                    } else {
                        check(folder.mkdirs())
                        val copy = File(folder, copyName)
                        val budget = root.usableSpace - reserve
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
            val temporary = usable.parentFile == folder
            val size = usable.length()
            val parent = if (apk && !temporary) usable.parentFile else null
            if (apk) return@withContext result.copy(file = usable, directory = parent, temporary = temporary,
                size = size, route = WorkspaceFileRoute.ARCHIVE, mime = "application/vnd.android.package-archive")

            val special = if (kind == ExternalFileKind.WORKSPACE) ExternalFilePolicy.archiveKind(usable) else null
            if (special != null) {
                // 清单识别出的工具包要提供正确的导入文件名，不能改名原件。
                if (special == ExternalFileKind.PACKAGE) {
                    val normalized = File(folder, "${usable.name.take(48)}.toolpkg")
                    if (temporary) check(usable.renameTo(normalized)) else {
                        check(folder.mkdirs())
                        check(size <= folder.usableSpace - reserve)
                        usable.copyTo(normalized)
                    }
                    usable = normalized
                }
                return@withContext result.copy(kind = special, file = usable, temporary = usable.parentFile == folder, size = size)
            }
            if (kind == ExternalFileKind.SCRIPT && size <= WORKSPACE_TEXT_PREVIEW_LIMIT_BYTES) {
                val header = usable.bufferedReader().use { reader ->
                    val buffer = CharArray(4096)
                    String(buffer, 0, reader.read(buffer).coerceAtLeast(0))
                }
                if (ExternalFilePolicy.hasPluginHeader(header) && PackageManager.getInstance(context,
                        AIToolHandler.getInstance(context)).isExternalScriptPackage(usable.readText())) {
                    return@withContext result.copy(file = usable, temporary = temporary, size = size,
                        route = WorkspaceFileRoute.TEXT, mime = "application/javascript")
                }
            }
            val detected = try {
                workspaceMimeTypeForFile(context, usable.path, "android")
            } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) {
                com.ai.assistance.operit.ui.features.conversation.workspace.preview.workspaceMimeTypeForPath(usable.path)
            }
            val effective = if (detected == "application/octet-stream" && mime.isNotBlank()) mime else detected
            val route = externalWorkspaceRoute(usable.name, effective, size) { FileUtils.isTextLike(usable) }
            result.copy(kind = ExternalFileKind.WORKSPACE, file = usable, temporary = temporary,
                size = size, route = route, mime = effective)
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
