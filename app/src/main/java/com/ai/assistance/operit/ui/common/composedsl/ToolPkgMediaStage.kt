@file:Suppress("DEPRECATION")
package com.ai.assistance.operit.ui.common.composedsl

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.application.ActivityLifecycleManager
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import com.ai.assistance.operit.util.logging.AppLogger
import java.util.UUID
import kotlinx.coroutines.*

/** 组件只持有当前窗口的预览；声明 camera 仅显示控制，不能自动开启。 */
internal val LocalToolPkgMedia = staticCompositionLocalOf<ToolPkgCameraPreview?> { null }

internal suspend fun requestPluginMediaPermission(permission: String): Boolean = withContext(Dispatchers.Main.immediate) {
    val activity = ActivityLifecycleManager.getCurrentActivity() as? ComponentActivity ?: return@withContext false
    if (activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return@withContext true
    if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@withContext false
    val result = CompletableDeferred<Boolean>()
    val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_DESTROY) result.complete(false) }
    val launcher = activity.activityResultRegistry.register("toolpkg-media-${UUID.randomUUID()}",
        ActivityResultContracts.RequestPermission()) { result.complete(it) }
    try {
        activity.lifecycle.addObserver(observer)
        launcher.launch(permission)
        result.await()
    } finally {
        launcher.unregister()
        activity.lifecycle.removeObserver(observer)
    }
}

internal class ToolPkgCameraPreview(val owner: String) {
    var enabled by mutableStateOf(false)
        private set
    @Volatile private var visible = true
    @Volatile private var epoch = 0L
    private var view: TextureView? = null
    private var camera: Camera? = null
    fun show() { visible = true }
    fun hide() {
        visible = false
        epoch++
        android.os.Handler(android.os.Looper.getMainLooper()).post { disable() }
    }
    suspend fun toggle() {
        if (enabled) { disable(); return }
        val version = epoch
        if (requestPluginMediaPermission(Manifest.permission.CAMERA) && version == epoch && visible) enabled = true
    }
    fun disable() {
        enabled = false
        epoch++
        view = null
        camera?.release()
        camera = null
    }
    fun attach(target: TextureView) {
        target.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                if (!enabled || !visible || camera != null) return
                try {
                    val info = Camera.CameraInfo()
                    val index = (0 until Camera.getNumberOfCameras()).firstOrNull {
                        Camera.getCameraInfo(it, info)
                        info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                    } ?: 0
                    Camera.getCameraInfo(index, info)
                    val active = Camera.open(index)
                    camera = active
                    active.setPreviewTexture(texture)
                    val degrees = (target.display?.rotation ?: 0) * 90
                    val rotation = if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT)
                        (360 - (info.orientation + degrees) % 360) % 360 else (info.orientation - degrees + 360) % 360
                    active.setDisplayOrientation(rotation)
                    active.startPreview()
                    view = target
                } catch (e: Exception) {
                    disable()
                    AppLogger.w("ToolPkgCamera", e.javaClass.simpleName)
                }
            }
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                if (view === target) disable()
                return true
            }
            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
        }
    }
    suspend fun snapshot(): Bitmap? = withContext(Dispatchers.Main.immediate) {
        val source = view ?: return@withContext null
        if (!enabled || !visible || !source.isShown || !source.isAvailable || camera == null) return@withContext null
        val bounds = android.graphics.Rect()
        if (!source.getGlobalVisibleRect(bounds)) return@withContext null
        source.getBitmap(source.width.coerceIn(1, 1024), source.height.coerceIn(1, 1024))
    }
}

@Composable
internal fun renderMediaStage(node: ToolPkgComposeDslNode, onAction: (String, Any?) -> Unit, nodePath: String,
    modifierResolver: ComposeDslModifierResolver) {
    val props = node.props
    val scope = rememberCoroutineScope()
    val camera = LocalToolPkgMedia.current?.takeIf { props["camera"] == true }
    val members = (props["participants"] as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty()
    val active = props["activeParticipantId"] as? String
    val selected = members.firstOrNull { it["id"] == active }
    val image = selected?.get("imageUri") as? String ?: props["imageUri"] as? String
    val title = selected?.get("title") as? String ?: props["imageTitle"] as? String
    DisposableEffect(camera) { onDispose { camera?.disable() } }
    Column(applyScopedCommonModifier(Modifier, props, modifierResolver), horizontalAlignment = Alignment.CenterHorizontally) {
        if (camera?.enabled == true) {
            AndroidView(factory = { TextureView(it).also(camera::attach) }, modifier = Modifier.fillMaxWidth().height(160.dp))
            Text(stringResource(R.string.toolpkg_camera_active, camera.owner), color = MaterialTheme.colorScheme.onSurface)
            (props["cameraReadyText"] as? String)?.let { Text(it, color = MaterialTheme.colorScheme.onSurface) }
        } else if (!image.isNullOrBlank()) {
            renderImageNode(node.copy(type = "Image", props = mapOf("uri" to image, "contentDescription" to title)),
                onAction, "$nodePath:cover") { base, _ -> base.size(80.dp) }
        }
        if (members.isEmpty()) {
            if (!title.isNullOrBlank()) Text(title, color = MaterialTheme.colorScheme.onSurface)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (person in members) Text(person["title"]?.toString().orEmpty(),
                    color = if (person["id"] == active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        }
        if (camera != null) TextButton(onClick = { scope.launch { camera.toggle() } }) {
            Text(if (camera.enabled) stringResource(R.string.toolpkg_camera_stop) else stringResource(R.string.toolpkg_camera_start, camera.owner))
        }
        Box(Modifier.weight(1f, fill = false)) { renderSlotChildren(node, "content", onAction, nodePath, fallbackToChildren = true) }
    }
}
