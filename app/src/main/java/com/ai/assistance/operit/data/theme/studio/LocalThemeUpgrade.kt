package com.ai.assistance.operit.data.theme.studio

import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import com.ai.assistance.operit.data.theme.script.authoring.ThemeJsonDocument
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException

/** 只在读取本机持久化工程时使用。导入、脚本求值、源码校验和协议声明不接受历史别名。 */
internal object LocalThemeUpgrade {
    private val renamed = mapOf(
        "assistantMessage" to "aiMessage",
        "assistantAvatar" to "aiAvatar",
        "page.defaultAssistantGuide" to "page.defaultAiGuide",
    )

    private fun surfaceMap(path: List<String>, manifest: Boolean): Boolean {
        val prefix = if (manifest) 1 else 0
        if (manifest && path.firstOrNull() != "appearance") return false
        if (path.lastOrNull() != "surfaces") return false
        return path.size == prefix + 1 || (path.size == prefix + 3 && path[prefix] == "modes" &&
            (path[prefix + 1] == "light" || path[prefix + 1] == "dark"))
    }

    /** 使用原始 UTF-16 区间倒序编辑。出现重名时放弃整份候选，不能丢掉其中一套样式。 */
    internal fun rewrite(text: String, manifest: Boolean): String? {
        if (renamed.keys.none { it in text } && "\\u" !in text) return text
        val doc = ThemeJsonDocument.parse(text)
        if (doc.failure != null) return null
        val slots = doc.keys.filter { it.name != null && surfaceMap(it.parent, manifest) }
        val occupied = slots.mapTo(hashSetOf()) { it.parent to it.name }
        val result = StringBuilder(text)
        for (slot in slots.asReversed()) {
            val next = renamed[slot.name ?: continue] ?: continue
            if ((slot.parent to next) in occupied) return null
            result.replace(slot.start, slot.end, "\"$next\"")
        }
        return result.toString()
    }

    private fun candidate(original: StudioDocument): StudioDocument? {
        val text = rewrite(original.archive.manifestText, true) ?: return null
        // 仅以旧版本已落盘的权威清单为依据，不把新输入的待修源码识别为历史工程。
        if (text == original.archive.manifestText || original.sources.values.any { it.pending }) return null
        val buffers = original.sources.mapValues { (file, buffer) ->
            if (file == original.archive.entry) buffer else {
                val manifest = file == "manifest.json"
                buffer.copy(canonical = rewrite(buffer.canonical, manifest) ?: return null,
                    text = rewrite(buffer.text, manifest) ?: return null)
            }
        }
        val next = original.copy(archive = original.archive.copy(manifestText = text), sources = buffers)
        val manifest = next.archive.checkedBundle().manifest
        for ((file, buffer) in buffers) {
            if (file == "manifest.json") {
                ThemeScriptContract.decodeManifest(buffer.text)
                ThemeScriptContract.decodeManifest(buffer.canonical)
            } else if (file == "theme.json") {
                ThemeScriptContract.decodeResult(buffer.text, manifest)
                ThemeScriptContract.decodeResult(buffer.canonical, manifest)
            }
        }
        return next
    }

    private fun replace(file: File, revision: String, temporary: File) {
        val directory = File(file.parentFile, "theme-upgrade-backups")
        check(directory.isDirectory || directory.mkdirs())
        val backup = File(directory, "$revision.zip")
        if (!backup.exists()) {
            val copy = File.createTempFile("backup-", ".tmp", directory)
            try {
                file.inputStream().use { input -> copy.outputStream().use { out ->
                    input.copyTo(out)
                    out.fd.sync()
                } }
                check(StudioDraftAccess.version(copy) == revision)
                Files.move(copy.toPath(), backup.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally { copy.delete() }
        }
        check(StudioDraftAccess.version(backup) == revision)
        check(StudioDraftAccess.version(file) == revision)
        Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    /** 调用方持有草稿锁；成功后必须返回新版本，防止第一次手动保存被误判为并发编辑。 */
    fun draft(file: File, revision: String, original: StudioDocument): Pair<String, StudioDocument> {
        try {
            val next = candidate(original) ?: return revision to original
            val temp = File.createTempFile("upgrade-", ".zip", file.parentFile)
            try {
                ThemeStudioDraftStore.writeDocument(temp, next)
                check(next.sameContent(ThemeStudioDraftStore.readDocument(temp)))
                val updated = StudioDraftAccess.version(temp)
                replace(file, revision, temp)
                return updated to next
            } finally { temp.delete() }
        } catch (cancel: CancellationException) { throw cancel } catch (failure: Exception) {
            AppLogger.e("ThemeStudio", "草稿迁移未提交，保留原文供手动编辑", failure)
            return revision to original
        }
    }

    /** 只处理已关联的私有资源。外部归档、预览缓存和导入中的临时文件不参与迁移。 */
    fun appliedFile(filesDir: File, reference: String, previewRoot: File? = null): File {
        val file = ThemeScriptBundleStore.fileForReference(filesDir, reference, previewRoot)
        if (file.parentFile == filesDir.canonicalFile) migrateApplied(file)
        return file
    }

    @Synchronized
    internal fun migrateApplied(file: File) {
        try {
            val text = ThemeScriptBundleStore.readManifestText(file)
            if (rewrite(text, true)?.let { it != text } != true) return
            val lockFile = File(file.parentFile, "theme-upgrade.lock")
            RandomAccessFile(lockFile, "rw").use { handle ->
                val lock = handle.channel.lock()
                try {
                    val revision = StudioDraftAccess.version(file)
                    val original = StudioDocument(ThemeScriptBundleStore.readForEditing(file))
                    val next = candidate(original) ?: return
                    val temp = ThemeScriptBundleStore.createArchive(requireNotNull(file.parentFile), next.archive)
                    try {
                        check(next.sameContent(StudioDocument(ThemeScriptBundleStore.readForEditing(temp))))
                        replace(file, revision, temp)
                    } finally { temp.delete() }
                } finally { lock.release() }
            }
        } catch (cancel: CancellationException) { throw cancel } catch (failure: Exception) {
            // 不改变引用；异常仍交给严格读取器或工作室的源码诊断处理。
            AppLogger.e("ThemeStudio", "本地主题迁移未提交", failure)
        }
    }
}
