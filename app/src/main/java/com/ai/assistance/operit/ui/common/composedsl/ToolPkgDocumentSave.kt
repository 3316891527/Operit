package com.ai.assistance.operit.ui.common.composedsl

import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ai.assistance.operit.core.application.ActivityLifecycleManager
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 仅写入用户在系统新建文档界面选择的 URI，不解析传入路径，也不授予持久权限。 */
internal object ToolPkgDocumentSave {
    private val serial = Mutex()
    suspend fun save(options: JSONObject): JSONObject = serial.withLock {
        val name = options.getString("suggestedName")
        require(name.isNotBlank() && '/' !in name && '\\' !in name && name.none { it.isISOControl() })
        val mime = options.getString("mimeType").also { require('/' in it) }
        val extensions = options.getJSONArray("extensions")
        val suffixes = List(extensions.length()) { extensions.getString(it).removePrefix(".") }
        require(suffixes.all { it.matches(Regex("[A-Za-z0-9_-]+")) })
        val title = if (suffixes.isEmpty() || suffixes.any { name.endsWith(".$it", true) }) name else "$name.${suffixes.first()}"
        require(options.isNull("content") != options.isNull("contentBase64"))
        val bytes = if (options.isNull("content")) Base64.getDecoder().decode(options.getString("contentBase64"))
            else options.getString("content").toByteArray(Charsets.UTF_8)
        val activity = ActivityLifecycleManager.getCurrentActivity() as? ComponentActivity ?: error("No foreground activity")
        val uri = withContext(Dispatchers.Main.immediate) {
            check(activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            val result = CompletableDeferred<android.net.Uri?>()
            val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_DESTROY) result.complete(null) }
            val launcher = activity.activityResultRegistry.register("toolpkg-save-${UUID.randomUUID()}",
                ActivityResultContracts.CreateDocument(mime)) { result.complete(it) }
            try {
                activity.lifecycle.addObserver(observer)
                launcher.launch(title)
                result.await()
            } finally {
                launcher.unregister()
                activity.lifecycle.removeObserver(observer)
            }
        }
        if (uri == null) return@withLock JSONObject().put("cancelled", true).put("path", JSONObject.NULL)
        require(uri.scheme == "content")
        withContext(Dispatchers.IO) { checkNotNull(activity.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) } }
        JSONObject().put("cancelled", false).put("path", uri.toString())
    }
}
