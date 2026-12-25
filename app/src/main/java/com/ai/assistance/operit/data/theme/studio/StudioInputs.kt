package com.ai.assistance.operit.data.theme.studio

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.os.Process
import com.ai.assistance.operit.core.theme.studio.*
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.ThemeResourceLimit
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import kotlinx.serialization.json.JsonObject

/** 只从授权来源复制原件。Android 路径在公共存储范围内解析，不读取应用私有目录。 */
internal class StudioInputs(private val context: Context, private val authorize: (String) -> Boolean) {
    private fun file(raw: String): File {
        val input = File(raw)
        if (!input.isAbsolute || raw.contains('\u0000') || raw.split('/').any { it == ".." }) {
            reject("INVALID_ARGUMENT", "Expected absolute storage path")
        }
        val root = Environment.getExternalStorageDirectory().canonicalFile.toPath()
        val path = input.canonicalFile.toPath()
        if (!path.startsWith(root) || root.relativize(path).firstOrNull()?.toString().equals("Android", true) || Files.isSymbolicLink(input.toPath()) ||
            !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) reject("SOURCE_UNAVAILABLE", "Select a public storage file")
        return path.toFile()
    }

    private fun content(raw: String): Uri {
        val uri = Uri.parse(raw)
        if (uri.scheme != "content" || uri.authority.isNullOrBlank() || uri.fragment != null || uri.userInfo != null) {
            reject("INVALID_ARGUMENT", "Expected a document URI")
        }
        val grant = context.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (grant != PackageManager.PERMISSION_GRANTED) reject("PERMISSION_DENIED", "No document read grant")
        return uri
    }

    fun read(input: JsonObject, budget: ThemeResourceLimit, remaining: Long = budget.maximum): ByteArray {
        if (remaining <= 0) reject("RESOURCE_LIMIT", "No remaining project space")
        val max = minOf(remaining, budget.maximum).toInt()
        try {
            val source = when (input.text("kind")) {
                "android" -> {
                    val file = file(requireNotNull(input.text("path")))
                    if (!authorize(file.path)) reject("PERMISSION_DENIED", "File read denied")
                    Files.newInputStream(file.toPath(), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)
                }
                "content" -> {
                    val uri = content(requireNotNull(input.text("uri")))
                    if (!authorize(uri.toString())) reject("PERMISSION_DENIED", "Document read denied")
                    context.contentResolver.openInputStream(uri) ?: reject("SOURCE_UNAVAILABLE", "Cannot open document")
                }
                "image" -> reject("ORIGINAL_UNAVAILABLE", "A pooled preview is not an authorized original")
                else -> reject("SOURCE_UNAVAILABLE", "Source not available in this host")
            }
            return source.use { ThemeScriptBundleStore.readLimited(it, max,
                if (remaining < budget.maximum) ThemeResourceLimit.BundleBytes else budget) }
        } catch (e: SecurityException) { reject("PERMISSION_DENIED", "Read permission denied") }
        catch (e: IOException) { reject("SOURCE_UNAVAILABLE", "Could not read source") }
    }
}
