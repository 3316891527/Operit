package com.ai.assistance.operit.data.theme.studio

import com.ai.assistance.operit.core.theme.studio.reject
import com.ai.assistance.operit.core.theme.studio.StudioFailure
import kotlinx.coroutines.NonCancellable
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import com.ai.assistance.operit.data.theme.script.ThemeScriptManifest
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject

internal data class StudioAssetSummary(val path: String, val blob: String, val size: Long)
internal data class StudioHistorySide(
    val revision: String, val manifest: ThemeScriptManifest, val source: String,
    val buffers: Map<String, ThemeStudioSourceBuffer>,
    val assets: Map<String, StudioAssetSummary>,
)

@Serializable
internal data class StudioNode(
    val revision: String,
    val parent: String?,
    val snapshot: String,
    val timestamp: Long,
    val kind: String,
    val files: List<String> = emptyList(),
    val assets: List<String> = emptyList(),
    val label: String? = null,
    val checkpointId: String? = null,
)

@Serializable
internal data class StudioProject(
    val id: String,
    val targetType: String,
    val targetId: String,
    val name: String,
    val origin: String,
    val openedTargetRevision: String,
    val nodes: List<StudioNode>,
    val saved: String? = null,
    val archivedUntil: Long? = null,
) {
    val head get() = nodes.last { it.kind != "save" }
    fun revision(id: String): StudioNode = nodes.lastOrNull { it.revision == id && it.kind != "save" }
        ?: reject("HISTORY_EXPIRED", "Revision is not restorable")

    fun add(node: StudioNode): StudioProject {
        val events = nodes + node
        val protected = events.filter { it.kind == "save" }.mapTo(mutableSetOf()) { it.revision }
        val recent = events.filterNot { it.kind == "save" }.takeLast(21).map { it.revision }
        return copy(nodes = events.filter { it.revision in protected || it.revision in recent })
    }
}

@Serializable
internal data class StudioReceipt(val signature: String, val timestamp: Long, val body: JsonObject)

@Serializable
internal data class StudioRollback(
    val project: String, val target: String, val after: String, val snapshot: String?, val expires: Long,
)

@Serializable
internal data class StudioIntent(val signature: String, val timestamp: Long, val after: String?, val planned: JsonObject?)

@Serializable
internal data class StudioIndex(
    val version: Int = 1,
    val projects: Map<String, StudioProject> = emptyMap(),
    val receipts: Map<String, StudioReceipt> = emptyMap(),
    val rollbacks: Map<String, StudioRollback> = emptyMap(),
    val intents: Map<String, StudioIntent> = emptyMap(),
)

/** 不把素材字节嵌入每一版的草稿。索引和成功回执在同一次原子替换中可见。 */
internal class StudioVault(filesDir: File, owner: String) {
    private val directory = File(filesDir, "theme-studio/projects/$owner")
    private val index = File(directory, "index.json")
    private val objects = File(directory, "objects")
    private val json = ThemeScriptContract.json
    init { require(owner.matches(Regex("[0-9a-f]{64}"))) }

    @Serializable private data class Snapshot(
        val manifest: ThemeScriptManifest, val source: String, val file: String,
        val buffers: Map<String, ThemeStudioSourceBuffer>, val assets: Map<String, String>,
    )

    private fun hash(data: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(data)
        .joinToString("") { (256 + (it.toInt() and 255)).toString(16).substring(1) }

    private fun replace(file: File, bytes: ByteArray) {
        val temp = File.createTempFile("pending-", ".tmp", requireNotNull(file.parentFile))
        try {
            temp.outputStream().use { it.write(bytes); it.fd.sync() }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }

    private fun objectFile(key: String): File {
        require(key.matches(Regex("[0-9a-f]{64}")))
        return File(objects, key)
    }

    private fun readObject(key: String, maxBytes: Long): ByteArray {
        val file = objectFile(key)
        if (!file.isFile || file.length() > maxBytes) reject("VERIFY_FAILED", "Missing or oversized project object")
        return file.readBytes().also { if (hash(it) != key) reject("VERIFY_FAILED", "Project content changed") }
    }

    private fun snapshot(key: String): Snapshot = json.decodeFromString(Snapshot.serializer(),
        readObject(key, MAX_SNAPSHOT).decodeToString(throwOnInvalidSequence = true))

    inner class Transaction internal constructor(var state: StudioIndex) {
        private val staged = linkedMapOf<String, ByteArray>()
        var completed = false
            private set

        /** 写外部目标前固定恢复记录和旧脚本。结果不明时保留记录，不能在重试时重复写入。 */
        suspend fun external(request: String, signature: String, now: Long, next: StudioProject,
            after: String? = null, planned: JsonObject? = null, backup: Pair<String, StudioRollback>? = null,
            effect: suspend () -> JsonObject): JsonObject {
            currentCoroutineContext().ensureActive()
            val original = state
            val intent = StudioIntent(signature, now, after, planned)
            state = state.copy(intents = state.intents + (request to intent),
                rollbacks = if (backup == null) state.rollbacks else state.rollbacks + backup)
            collectUnreferenced(original, reused)
            publish(now)
            staged.clear()
            return withContext(NonCancellable) {
                val result = try { effect() } catch (e: StudioFailure) {
                    if (e.code != "COMMIT_UNKNOWN") {
                        state = original
                        publish(now)
                    }
                    throw e
                } catch (e: Exception) {
                    reject("COMMIT_UNKNOWN", "External write needs readback")
                }
                state = state.copy(projects = state.projects + (next.id to next), intents = state.intents - request,
                    receipts = state.receipts + (request to StudioReceipt(signature, now, result)))
                try { publish(now) } catch (e: Exception) { reject("COMMIT_UNKNOWN", "Receipt needs readback") }
                completed = true
                result
            }
        }
        internal val reused = mutableSetOf<String>()
        private fun stage(bytes: ByteArray): String {
            val key = hash(bytes)
            if (!objectFile(key).exists()) staged[key] = bytes
            else { readObject(key, bytes.size.toLong()); reused.add(key) }
            return key
        }

        fun store(draft: ThemeStudioDraft): String {
            ThemeScriptBundleStore.validate(draft.bundle)
            val data = Snapshot(draft.bundle.manifest, draft.bundle.source, draft.sourceFile, draft.sources,
                draft.bundle.assets.mapValues { stage(it.value) })
            val bytes = json.encodeToString(data).toByteArray()
            if (bytes.size > MAX_SNAPSHOT) reject("RESOURCE_LIMIT", "Project source buffers too large")
            return stage(bytes)
        }

        fun sourceState(node: StudioNode): String = if (snapshot(node.snapshot).buffers.values.any { it.pending }) "pending" else "synced"

        fun describe(node: StudioNode): StudioHistorySide {
            val data = snapshot(node.snapshot)
            val assets = data.manifest.assets.mapValues { (_, path) ->
                val key = data.assets.getValue(path)
                val blob = objectFile(key)
                if (!blob.isFile) reject("VERIFY_FAILED", "Historical object missing")
                StudioAssetSummary(path, key, blob.length())
            }
            return StudioHistorySide(node.revision, data.manifest, data.source, data.buffers, assets)
        }

        fun read(node: StudioNode): ThemeStudioDraft {
            val data = snapshot(node.snapshot)
            val bundle = ThemeScriptBundle(data.manifest, data.source,
                data.assets.mapValues { readObject(it.value, ThemeScriptContract.MAX_ASSET_BYTES.toLong()) })
            ThemeScriptBundleStore.validate(bundle)
            return ThemeStudioDraft(bundle, data.file, data.buffers)
        }

        internal fun publish(now: Long) {
            val compact = state.copy(
                rollbacks = state.rollbacks.filterValues { it.expires > now },
                receipts = state.receipts.filterValues { now - it.timestamp < RECEIPT_TTL },
                projects = state.projects.filterValues { it.archivedUntil == null || it.archivedUntil > now },
            )
            val bytes = json.encodeToString(compact).toByteArray()
            if (bytes.size > MAX_INDEX) reject("RESOURCE_LIMIT", "Project index is full")
            val folder = objects.listFiles() ?: reject("SAVE_FAILED", "Project directory unavailable")
            if (folder.sumOf { it.length() } + staged.values.sumOf { it.size.toLong() } > MAX_VAULT) {
                reject("RESOURCE_LIMIT", "Project storage budget exceeded") { put("maximum", kotlinx.serialization.json.JsonPrimitive(MAX_VAULT)) }
            }
            val created = mutableListOf<File>()
            try {
                for ((key, blob) in staged) {
                    val file = objectFile(key)
                    replace(file, blob); created.add(file)
                    readObject(key, blob.size.toLong())
                }
                replace(index, bytes)
            } catch (e: Exception) {
                created.forEach { it.delete() }
                throw e
            }
            val verified = try { index.readBytes().contentEquals(bytes) } catch (e: java.io.IOException) { false }
            if (!verified) reject("COMMIT_UNKNOWN", "Read receipt before retrying")
        }
    }

    /** 同一目录的命令在进程内和跨进程都串行；不在层外先比版本再另行写盘。 */
    suspend fun <T> transaction(now: Long, block: suspend Transaction.() -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!objects.isDirectory && !objects.mkdirs()) reject("SAVE_FAILED", "Cannot initialize project storage")
            RandomAccessFile(File(directory, "write.lock"), "rw").use { handle ->
                val fileLock = handle.channel.lock()
                try {
                    if (index.length() > MAX_INDEX) reject("VERIFY_FAILED", "Project index exceeds budget")
                    val before = if (index.exists()) json.decodeFromString(StudioIndex.serializer(), index.readText()) else StudioIndex()
                    if (before.version != 1) reject("VERIFY_FAILED", "Unsupported project index")
                    val transaction = Transaction(before)
                    val output = transaction.block()
                    if (!transaction.completed) currentCoroutineContext().ensureActive()
                    if (!transaction.completed && transaction.state !== before) {
                        collectUnreferenced(before, transaction.reused)
                        transaction.publish(now)
                    }
                    output
                } finally { fileLock.release() }
            }
        }
    }

    // 只回收旧索引已不再引用的内容；断电留下的暂存对象也在下次写入前处理。
    private fun collectUnreferenced(before: StudioIndex, reused: Set<String>) {
        val snapshots = before.projects.values.flatMap { it.nodes }.mapTo(mutableSetOf()) { it.snapshot }
        before.rollbacks.values.mapNotNullTo(snapshots) { it.snapshot }
        val retained = (snapshots + reused).toMutableSet()
        snapshots.forEach { retained.addAll(snapshot(it).assets.values) }
        objects.listFiles()?.filterNot { it.name in retained }?.forEach { it.delete() }
    }

    companion object {
        private val lock = Mutex()
        const val RECEIPT_TTL = 24 * 60 * 60 * 1000L
        private const val MAX_INDEX = 8 * 1024 * 1024L
        private const val MAX_SNAPSHOT = 4 * 1024 * 1024L
        private const val MAX_VAULT = 256 * 1024 * 1024L
    }
}
