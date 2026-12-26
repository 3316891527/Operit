package com.ai.assistance.operit.data.theme.studio

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import androidx.core.content.FileProvider
import com.ai.assistance.operit.core.theme.studio.*
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.layout.ChatLayoutSettings
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.themesharing.*
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

/** 完整主题包仅作为传输容器；导入工作室不会读取包内偏好作为目标设置。 */
internal class StudioPackages(private val context: Context, private val inputs: StudioInputs) {
    private val cache get() = File(context.cacheDir, "theme-transfer").also {
        if (!it.isDirectory && !it.mkdirs()) reject("SAVE_FAILED", "Transfer directory unavailable")
    }
    private fun read(file: File): ThemeScriptBundle {
        val unpacked = ThemeArchive.read(file, File(cache, UUID.randomUUID().toString()))
        return unpacked.use { data ->
            val manifest = data.document.script ?: reject("NO_STUDIO_PROJECT", "No script project in this package")
            ThemeScriptBundleStore.fromFiles(manifest, data.assets)
        }
    }
    fun importProject(source: JsonObject): ThemeStudioDraft {
        val archive = File.createTempFile("studio-import-", ".oktheme", cache)
        try {
            inputs.open(source).use { input -> archive.outputStream().use { ThemeArchive.copyLimited(input, it, ThemeArchive.MAX_ARCHIVE_BYTES) } }
            return ThemeStudioDraft(read(archive))
        } catch (e: StudioFailure) { throw e }
        catch (e: SecurityException) { reject("PERMISSION_DENIED", "Read grant missing") }
        catch (e: ThemeTransferException) {
            if (e.error == ThemeTransferError.TOO_LARGE) reject("RESOURCE_LIMIT", "Theme archive too large")
            reject("SOURCE_INVALID", "Cannot read theme package")
        } catch (e: java.io.IOException) { reject("SOURCE_UNAVAILABLE", "Archive not readable") }
        finally { archive.delete() }
    }

    private fun document(raw: String): Uri {
        val uri = Uri.parse(raw)
        if (uri.scheme != "content" || uri.authority.isNullOrBlank() || uri.userInfo != null || uri.fragment != null ||
            uri.authority == context.packageName + ".fileprovider") reject("INVALID_ARGUMENT", "Select an external document")
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        if (context.checkUriPermission(uri, Process.myPid(), Process.myUid(), flags) != PackageManager.PERMISSION_GRANTED) {
            reject("PERMISSION_DENIED", "Read and write grants required for verified export")
        }
        return uri
    }

    private fun verify(file: File, input: InputStream) {
        val matches = input.buffered().use { actual -> file.inputStream().buffered().use { expected ->
            val a = ByteArray(32768); val b = ByteArray(a.size)
            val left = java.io.DataInputStream(expected); val right = java.io.DataInputStream(actual)
            var remaining = file.length()
            while (remaining > 0) {
                val count = minOf(remaining, a.size.toLong()).toInt()
                left.readFully(a, 0, count); right.readFully(b, 0, count)
                if (!a.contentEquals(b)) break
                remaining -= count
            }
            remaining == 0L && right.read() == -1
        } }
        if (!matches) reject("VERIFY_FAILED", "Export readback differs")
    }

    suspend fun export(args: JsonObject, bundle: ThemeScriptBundle, target: ThemePreferenceValues, targetLayout: ChatLayoutSettings,
        avatar: String?, dry: Boolean, checkTarget: suspend () -> Unit): JsonObject {
        val profile = args.text("profile") ?: "neutral"
        val personal = profile == "target"
        val name = requireNotNull(args.text("name"))
        val author = requireNotNull(args.text("author"))
        if (name.isBlank() || name.trim().length > 80 || author.trim().length > 80 || (name + author).any { it.isISOControl() }) {
            reject("INVALID_ARGUMENT", "Invalid archive name or author")
        }
        val destination = args.getValue("destination").jsonObject
        val document = if (destination.text("kind") == "content") document(requireNotNull(destination.text("uri"))) else null
        val filename = if (document == null) requireNotNull(destination.text("filename")) else null
        if (filename != null && (!filename.matches(Regex("[\\p{L}\\p{N}_-][\\p{L}\\p{N} ._-]{0,95}\\.oktheme")) || filename.toByteArray().size > 220)) {
            reject("INVALID_ARGUMENT", "Expected one .oktheme filename")
        }
        val values = if (personal) target else ThemePreferenceValues.defaultVisual()
        val layout = if (personal) targetLayout else ChatLayoutSettings()
        val privateKeys = if (personal) buildSet {
            addAll(target.strings.keys.intersect(ThemeTransferSchema.assetKeys))
            if (avatar != null && target.string("custom_user_avatar_uri") == null) add("custom_user_avatar_uri")
        } else emptySet()
        val report = buildJsonObject {
            put("format", "oktheme"); put("profile", profile); put("exported", !dry); put("verified", !dry)
            put("included", (listOf("script", "assets", if (personal) "target_preferences" else "standard_preferences",
                if (personal) "target_layout" else "standard_layout") + privateKeys.sorted()).strings())
            put("private_resources", privateKeys.sorted().strings())
            put("excluded", (if (personal) listOf("chat_history") else listOf("target_preferences", "target_layout", "avatars", "chat_history")).strings())
        }
        if (dry) return report
        val repository = ThemeTransferRepository(context)
        val source = ThemeTransferSource(name, values, layout, if (personal) avatar else null)
        var partial = false
        var artifact: File? = null
        var complete = false
        try {
            val archive = repository.createArchive(source, name, author, cache, scriptBundle = bundle)
            try {
                if (!bundle.sameContent(read(archive))) reject("VERIFY_FAILED", "Packaged project changed")
                checkTarget()
                val output = if (document == null) {
                    val id = UUID.randomUUID().toString()
                    val folder = File(context.filesDir, "theme-studio/artifacts/$id")
                    if (!folder.mkdirs()) reject("SAVE_FAILED", "Cannot create output directory")
                    artifact = folder
                    val file = File(folder, checkNotNull(filename))
                    archive.copyTo(file, overwrite = false)
                    verify(archive, file.inputStream())
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                    buildJsonObject { put("artifact_id", id); put("uri", uri.toString()); put("filename", filename) }
                } else {
                    partial = true
                    repository.saveArchive(archive, document)
                    verify(archive, requireNotNull(context.contentResolver.openInputStream(document)))
                    buildJsonObject { put("uri", document.toString()) }
                }
                complete = true
                return JsonObject(report + output + ("bytes" to JsonPrimitive(archive.length())))
            } finally { archive.delete() }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (partial) reject("SAVE_FAILED", "Document may be partially written") { put("partial_output", true) }
            if (e is StudioFailure) throw e
            if (e is ThemeTransferException && e.error == ThemeTransferError.TOO_LARGE) reject("RESOURCE_LIMIT", "Archive exceeds budget")
            reject("SAVE_FAILED", "Cannot export theme package")
        } finally { if (!complete) artifact?.deleteRecursively() }
    }
}
