package com.ai.assistance.operit.ui.features.support.demo.permissions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.ai.assistance.operit.data.preferences.ApiPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** 目录授权只代表所选树，不等价于 Shell，也不从父目录推断受限子目录可读。 */
private fun readableTreeName(context: Context, uri: Uri): String? = try {
    val resolver = context.contentResolver
    val id = DocumentsContract.getTreeDocumentId(uri)
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, id)
    val root = DocumentsContract.buildDocumentUriUsingTree(uri, id)
    val listed = resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
        ?.use { cursor ->
            cursor.moveToFirst()
            cursor.extras.getString(DocumentsContract.EXTRA_ERROR) == null &&
                !cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING)
        } == true
    if (!listed) null else resolver.query(root, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
} catch (_: RuntimeException) {
    null
}

internal suspend fun readableWorkspaceTrees(context: Context): List<String> = withContext(Dispatchers.IO) {
    val grants = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }.toSet()
    ApiPreferences.getInstance(context).safBookmarksFlow.first().mapNotNull { bookmark ->
        val uri = Uri.parse(bookmark.uri)
        bookmark.name.takeIf { uri in grants && readableTreeName(context, uri) != null }
    }
}

internal suspend fun grantWorkspaceTree(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
    require(DocumentsContract.isTreeUri(uri))
    val resolver = context.contentResolver
    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
    val existing = resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    resolver.takePersistableUriPermission(uri, flags)
    try {
        check(resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission })
        val name = checkNotNull(readableTreeName(context, uri)).trim().filterNot { it.isISOControl() || it in ":/\\" }
            .take(80).ifBlank { "SAF" }
        val preferences = ApiPreferences.getInstance(context)
        val bookmarks = preferences.safBookmarksFlow.first()
        if (bookmarks.none { it.uri == uri.toString() }) {
            val label = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name ($it)" }
                .first { candidate -> bookmarks.none { it.name.equals(candidate, true) } }
            preferences.addSafBookmark(uri.toString(), label)
        }
    } catch (failure: Exception) {
        if (!existing) runCatching { resolver.releasePersistableUriPermission(uri, flags) }
        throw failure
    }
}
