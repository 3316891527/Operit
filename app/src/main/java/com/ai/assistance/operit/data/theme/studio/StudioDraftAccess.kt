package com.ai.assistance.operit.data.theme.studio

import com.ai.assistance.operit.core.theme.studio.StudioEditors
import com.ai.assistance.operit.core.theme.studio.reject
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put

internal fun ThemeScriptBundle.sameContent(other: ThemeScriptBundle) = manifest == other.manifest &&
    source == other.source && assets.keys == other.assets.keys && assets.all { (key, bytes) -> bytes.contentEquals(other.assets[key]) }

/** 人工保存、转入角色草稿与命令保存共用同一版本门。大文件打包与读回在主线程外完成。 */
internal object StudioDraftAccess {
    private val serial = Mutex()
    fun version(file: File): String {
        if (!file.exists()) return "absent"
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(32768)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { (256 + (it.toInt() and 255)).toString(16).substring(1) }
    }
    private suspend fun <T> locked(file: File, action: suspend () -> T): T = withContext(Dispatchers.IO) {
        serial.withLock {
            val directory = requireNotNull(file.parentFile)
            if (!directory.isDirectory && !directory.mkdirs()) reject("SAVE_FAILED", "Draft directory unavailable")
            RandomAccessFile(File(directory, "studio-draft.lock"), "rw").use { handle ->
                val lock = handle.channel.lock()
                try { action() } finally { lock.release() }
            }
        }
    }
    private fun compare(file: File, expected: String) {
        val current = version(file)
        if (current != expected) reject("STUDIO_CONFLICT", "Stored draft changed; reopen it before saving") {
            put("studio_revision", current); put("expected_studio_revision", expected)
        }
    }
    suspend fun load(file: File): Pair<String, ThemeStudioDraft?> = locked(file) {
        val revision = version(file)
        revision to if (revision == "absent") null else ThemeStudioDraftStore.read(file)
    }
    suspend fun loadDocument(file: File): Pair<String, StudioDocument?> = locked(file) {
        val revision = version(file)
        if (revision == "absent") revision to null
        else LocalThemeUpgrade.draft(file, revision, ThemeStudioDraftStore.readDocument(file))
    }

    suspend fun saveDocument(file: File, expected: String, document: StudioDocument): String =
        writeVerified(file, expected, { temporary ->
            ThemeStudioDraftStore.writeDocument(temporary, document)
            document.sameContent(ThemeStudioDraftStore.readDocument(temporary))
        }) { replace -> replace() }

    // 手动保存仅核对文件版本；不能为未使用的默认参数初始化在线编辑器。
    suspend fun save(file: File, expected: String, draft: ThemeStudioDraft): String =
        write(file, expected, draft) { replace -> replace() }

    suspend fun save(file: File, expected: String, draft: ThemeStudioDraft, key: String,
        editors: StudioEditors = StudioEditors.live): String =
        write(file, expected, draft) { replace -> editors.publish(key, replace) }

    private suspend fun write(file: File, expected: String, draft: ThemeStudioDraft,
        commit: suspend (() -> Unit) -> Unit): String = writeVerified(file, expected, { temporary ->
            ThemeStudioDraftStore.write(temporary, draft)
            val copy = ThemeStudioDraftStore.read(temporary)
            copy.sources == draft.sources && copy.sourceFile == draft.sourceFile && draft.bundle.sameContent(copy.bundle)
        }, commit)

    private suspend fun writeVerified(file: File, expected: String, prepare: (File) -> Boolean,
        commit: suspend (() -> Unit) -> Unit): String = locked(file) {
        compare(file, expected)
        val temporary = File.createTempFile("candidate-", ".zip", requireNotNull(file.parentFile))
        try {
            if (!prepare(temporary)) reject("VERIFY_FAILED", "Draft failed readback")
            val revision = version(temporary)
            commit {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }
            if (version(file) != revision) reject("COMMIT_UNKNOWN", "Draft readback changed")
            revision
        } finally { temporary.delete() }
    }
    suspend fun remove(file: File, expected: String) = locked(file) {
        compare(file, expected)
        Files.deleteIfExists(file.toPath())
        Unit
    }
}
