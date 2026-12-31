package com.ai.assistance.operit.data.theme.studio

import com.ai.assistance.operit.data.resources.theme.ThemeScriptArchive
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.ThemeResourceLimit
import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal data class ThemeStudioSourceBuffer(val canonical: String, val text: String, val pending: Boolean = false)

internal data class ThemeStudioDraft(
    val bundle: ThemeScriptBundle,
    val sourceFile: String = "theme.json",
    val sources: Map<String, ThemeStudioSourceBuffer> = emptyMap(),
)

/** 清单尚未通过校验时，保存的是原始工程和待同步的文本，不构造默认主题覆盖用户数据。 */
internal data class StudioDocument(
    val archive: ThemeScriptArchive,
    val sourceFile: String = "theme.json",
    val sources: Map<String, ThemeStudioSourceBuffer> = emptyMap(),
) {
    fun checked() = ThemeStudioDraft(archive.checkedBundle(), sourceFile, sources)

    fun sameContent(other: StudioDocument): Boolean = sourceFile == other.sourceFile && sources == other.sources &&
        archive.manifestText == other.archive.manifestText && archive.source == other.archive.source &&
        archive.entry == other.archive.entry && archive.assets.keys == other.archive.assets.keys &&
        archive.assets.all { (key, bytes) -> bytes.contentEquals(other.archive.assets[key]) }
}

/** 本机草稿保存原文和已同步工程，源码尚未完成时也能恢复；公开主题包仍只接收已同步工程。 */
internal object ThemeStudioDraftStore {
    fun idFor(key: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    fun fileFor(filesDir: File, key: String) = File(filesDir, "theme-studio/draft_${idFor(key)}.zip")

    @Serializable
    private data class Sources(val version: Int = 1, val file: String, val buffers: Map<String, ThemeStudioSourceBuffer>)

    private const val PROJECT = "project.zip"
    private const val SOURCES = "sources.json"
    private val json = ThemeScriptContract.json

    fun write(file: File, draft: ThemeStudioDraft) = write(file, draft.bundle.manifest.entry,
        Sources(file = draft.sourceFile, buffers = draft.sources)) { ThemeScriptBundleStore.create(it, draft.bundle) }

    fun writeDocument(file: File, document: StudioDocument) = write(file, document.archive.entry,
        Sources(file = document.sourceFile, buffers = document.sources)) { ThemeScriptBundleStore.createArchive(it, document.archive) }

    private fun write(file: File, entry: String, sources: Sources, create: (File) -> File) {
        val directory = requireNotNull(file.parentFile)
        require(directory.isDirectory || directory.mkdirs()) { "Cannot create theme draft storage" }
        validateFiles(entry, sources)
        val bytes = json.encodeToString(sources).toByteArray(Charsets.UTF_8)
        ThemeResourceLimit.BundleBytes.check(bytes.size.toLong(), resource = SOURCES)
        val project = create(directory)
        try {
            val temporary = File.createTempFile("studio-draft-", ".zip", directory)
            try {
                ZipOutputStream(temporary.outputStream()).use { output ->
                    output.putNextEntry(ZipEntry(PROJECT))
                    project.inputStream().use { it.copyTo(output) }
                    output.closeEntry()
                    output.putNextEntry(ZipEntry(SOURCES))
                    output.write(bytes)
                    output.closeEntry()
                }
                // 两份内容在同一次替换中落盘，写入失败时保留之前完整的草稿。
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally { temporary.delete() }
        } finally { project.delete() }
    }

    fun read(file: File): ThemeStudioDraft = read(file) { project, sources ->
        val bundle = ThemeScriptBundleStore.read(project)
        validateFiles(bundle.manifest.entry, sources)
        ThemeStudioDraft(bundle, sources.file, sources.buffers)
    }

    fun readDocument(file: File): StudioDocument = read(file) { project, sources ->
        val archive = ThemeScriptBundleStore.readForEditing(project)
        validateFiles(archive.entry, sources)
        StudioDocument(archive, sources.file, sources.buffers)
    }

    private fun <T> read(file: File, decode: (File, Sources) -> T): T = ZipFile(file).use { zip ->
        val metadata = zip.getEntry(SOURCES)
        // 旧版草稿本身是完整工程 ZIP，按明确的文件结构读取旧格式。
        if (metadata == null) return@use decode(file, Sources(file = "theme.json", buffers = emptyMap()))
        val entries = zip.entries().toList()
        require(entries.size == 2 && entries.map { it.name }.toSet() == setOf(PROJECT, SOURCES) && entries.none { it.isDirectory }) {
            "Invalid theme draft entries"
        }
        val sourceBytes = zip.getInputStream(metadata).use {
            ThemeScriptBundleStore.readLimited(it, ThemeScriptContract.MAX_BUNDLE_BYTES, ThemeResourceLimit.BundleBytes,
                knownSize = metadata.size.takeIf { size -> size >= 0L }, resource = SOURCES)
        }
        val sources = json.decodeFromString(Sources.serializer(), Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(sourceBytes)).toString())
        require(sources.version == 1) { "Unsupported theme draft version" }
        val project = File.createTempFile("studio-project-", ".zip", requireNotNull(file.parentFile))
        try {
            val entry = requireNotNull(zip.getEntry(PROJECT))
            val bytes = zip.getInputStream(entry).use {
                ThemeScriptBundleStore.readLimited(it, ThemeResourceLimit.ArchiveBytes.maximum.toInt(), ThemeResourceLimit.ArchiveBytes,
                    knownSize = entry.size.takeIf { size -> size >= 0L }, resource = PROJECT)
            }
            project.writeBytes(bytes)
            decode(project, sources)
        } finally { project.delete() }
    }

    private fun validateFiles(entry: String, sources: Sources) {
        val files = setOf("theme.json", "manifest.json", entry)
        require(sources.file in files && sources.buffers.keys.all { it in files }) { "Invalid theme draft source file" }
    }
}