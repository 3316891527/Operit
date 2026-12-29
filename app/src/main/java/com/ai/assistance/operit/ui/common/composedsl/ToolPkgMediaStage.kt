package com.ai.assistance.operit.ui.common.composedsl

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.view.TextureView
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
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.javascript.JsEngine
import com.ai.assistance.operit.core.tools.packTool.media.ToolPkgCameraSession
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslRenderResult
import kotlinx.coroutines.launch

private val LocalWindowCamera = staticCompositionLocalOf<ToolPkgCameraSession?> { null }

/** 只有浮窗渲染入口装配相机会话，常规嵌入渲染的签名和调用方式不变。 */
@Composable
internal fun RenderToolPkgComposeDslNode(
    result: ToolPkgComposeDslRenderResult,
    jsEngine: JsEngine,
    onFrame: (suspend () -> Unit)?,
    modifier: Modifier,
    camera: ToolPkgCameraSession,
    imageOwner: String?,
    onAction: (String, Any?) -> Unit,
    onTextInputAction: (String, String) -> Unit,
) {
    RetainToolPkgComposeDslActions(jsEngine, result)
    if (onFrame != null) {
        ObserveToolPkgComposeDslFrames(jsEngine) { requested ->
            if (result.actionSnapshot?.contextId == requested) onFrame()
        }
    }
    val imageHost = rememberToolPkgImageHost(imageOwner, camera)
    CompositionLocalProvider(LocalWindowCamera provides camera, LocalToolPkgImageHost provides imageHost) {
        RenderToolPkgComposeDslNode(
            node = result.tree,
            modifier = modifier,
            onAction = onAction,
            onTextInputAction = onTextInputAction,
        )
    }
}

private class PreviewSurface(
    private val view: TextureView,
    private val camera: ToolPkgCameraSession,
    private val preview: ToolPkgCameraSession.Preview,
) : TextureView.SurfaceTextureListener, ToolPkgCameraSession.Surface {
    override lateinit var texture: SurfaceTexture
        private set
    override val rotationDegrees: Int get() = (view.display?.rotation ?: 0) * 90

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        this.texture = texture
        camera.attach(preview, this)
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        camera.detach(preview, this)
        return true
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    override fun readVisibleFrame(): Bitmap? {
        if (!view.isShown || !view.isAvailable || view.surfaceTexture !== texture) return null
        if (!view.getGlobalVisibleRect(Rect())) return null
        return view.getBitmap(view.width.coerceIn(1, 1024), view.height.coerceIn(1, 1024))
    }
}

@Composable
internal fun renderMediaStage(
    node: ToolPkgComposeDslNode,
    onAction: (String, Any?) -> Unit,
    nodePath: String,
    modifierResolver: ComposeDslModifierResolver,
) {
    val props = node.props
    val scope = rememberCoroutineScope()
    val camera = LocalWindowCamera.current?.takeIf { props["camera"] == true }
    val stage = remember(camera, nodePath, props["key"]) { ToolPkgCameraSession.Stage() }
    val activePreview = camera?.preview?.collectAsState()?.value
    val preview = activePreview?.takeIf { it.stage === stage }
    val members = (props["participants"] as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty()
    val active = props["activeParticipantId"] as? String
    val selected = members.firstOrNull { it["id"] == active }
    val image = selected?.get("imageUri") as? String ?: props["imageUri"] as? String
    val title = selected?.get("title") as? String ?: props["imageTitle"] as? String
    DisposableEffect(camera, stage) { onDispose { camera?.dispose(stage) } }
    Column(
        applyScopedCommonModifier(Modifier, props, modifierResolver),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (camera != null && preview != null) {
            key(preview) {
                AndroidView(
                    factory = { context ->
                        TextureView(context).apply {
                            surfaceTextureListener = PreviewSurface(this, camera, preview)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(160.dp),
                )
            }
            Text(stringResource(R.string.toolpkg_camera_active, camera.owner), color = MaterialTheme.colorScheme.onSurface)
            (props["cameraReadyText"] as? String)?.let { Text(it, color = MaterialTheme.colorScheme.onSurface) }
        } else if (!image.isNullOrBlank()) {
            renderImageNode(
                node.copy(type = "Image", props = mapOf("uri" to image, "contentDescription" to title)),
                onAction, "$nodePath:cover",
            ) { base, _ -> base.size(80.dp) }
        }
        if (members.isEmpty()) {
            if (!title.isNullOrBlank()) Text(title, color = MaterialTheme.colorScheme.onSurface)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (person in members) Text(
                    person["title"]?.toString().orEmpty(),
                    color = if (person["id"] == active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (camera != null) {
            TextButton(
                enabled = activePreview == null || preview != null,
                onClick = { scope.launch { camera.toggle(stage) } },
            ) {
                Text(
                    if (preview != null) stringResource(R.string.toolpkg_camera_stop)
                    else stringResource(R.string.toolpkg_camera_start, camera.owner)
                )
            }
        }
        Box(Modifier.weight(1f, fill = false)) {
            renderSlotChildren(node, "content", onAction, nodePath, fallbackToChildren = true)
        }
    }
}
