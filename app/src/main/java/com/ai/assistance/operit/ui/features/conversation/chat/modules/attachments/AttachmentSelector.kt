package com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments

import com.ai.assistance.operit.ui.common.composedsl.LocalToolPkgHosts
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgNavigationHost

import com.ai.assistance.operit.ui.common.withLightTap
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DeviceHub
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.path
import com.ai.assistance.operit.api.speech.audio.AudioAttachmentRecorder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.images.ChatImagePickerDialog
import com.ai.assistance.operit.ui.theme.script.ComposerMenuMotion
import com.ai.assistance.operit.ui.theme.script.composerMenuInputGate
import com.ai.assistance.operit.ui.theme.script.ThemeScriptPopupHost
import com.ai.assistance.operit.ui.theme.script.ThemeScriptPopupPanel
import java.io.File
import kotlinx.coroutines.launch
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

internal fun Modifier.attachmentPopupAnchor(motion: ComposerMenuMotion): Modifier = onGloballyPositioned {
    motion.composerTopInScreen.value = it.positionOnScreen().y
}

internal data class AttachmentMenuPlacement(
    val containerColor: Color,
    val embedded: Boolean = false,
    val classic: Boolean = false,
)

private enum class AttachmentMenuPage { Home, DeviceContext, Packages }

@Composable
internal fun AttachmentSelector(
    menuMotion: ComposerMenuMotion,
    placement: AttachmentMenuPlacement,
    onContinueGeneration: () -> Unit,
    continueGenerationEnabled: Boolean,
    onAttachImage: (String) -> Unit,
    onAttachFile: (String) -> Unit,
    onAttachScreenContent: () -> Unit,
    onRecordAudio: (ComposerMenuMotion) -> Unit = {},
    onAttachNotifications: () -> Unit = {},
    onAttachLocation: () -> Unit = {},
    onVoiceCall: () -> Unit = {},
    onAttachMemory: () -> Unit = {},
    onAttachPackage: (String) -> Unit = {},
    onTakePhoto: (Uri) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!menuMotion.mounted) return

    var page by remember { mutableStateOf(AttachmentMenuPage.Home) }
    var showImagePicker by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val launchCamera = rememberCameraCaptureLauncher(onTakePhoto, onDismiss)
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                uris.forEach { uri -> getAttachmentSource(uri)?.let(onAttachFile) }
                onDismiss()
            }
        }
    }
    val onBack: () -> Unit = {
        if (menuMotion.isInteractive) {
            if (page == AttachmentMenuPage.Home) onDismiss() else page = AttachmentMenuPage.Home
        }
    }
    val menuContent: @Composable () -> Unit = {
        when (page) {
            AttachmentMenuPage.Home -> AttachmentMenuHome(
                dismissPicker = onDismiss,
                onFile = { filePicker.launch(arrayOf("*/*")) },
                onPhoto = { showImagePicker = true },
                onCamera = launchCamera,
                onMemory = {
                    onAttachMemory()
                    onDismiss()
                },
                onPackages = { page = AttachmentMenuPage.Packages },
                onDeviceContext = { page = AttachmentMenuPage.DeviceContext },
                continueGenerationEnabled = continueGenerationEnabled,
                onContinueGeneration = {
                    onDismiss()
                    onContinueGeneration()
                },
                onVoiceCall = {
                    onDismiss()
                    onVoiceCall()
                },
            )
            AttachmentMenuPage.DeviceContext -> DeviceContextMenu(
                onBack = onBack,
                onRecordAudio = {
                    onDismiss()
                    onRecordAudio(menuMotion)
                },
                onScreenContent = {
                    onAttachScreenContent()
                    onDismiss()
                },
                onNotifications = {
                    onAttachNotifications()
                    onDismiss()
                },
                onLocation = {
                    onAttachLocation()
                    onDismiss()
                },
            )
            AttachmentMenuPage.Packages -> Column(Modifier.fillMaxWidth().padding(8.dp)) {
                AttachmentSubpageHeader(stringResource(R.string.attachment_menu_tools), onBack)
                AttachmentPackageList(onPackageSelected = { name ->
                    onAttachPackage(name)
                    onDismiss()
                })
            }
        }
    }

    ThemeScriptPopupHost(embedded = placement.embedded, onDismiss = onBack) {
        Box(Modifier.fillMaxSize().imePadding().composerMenuInputGate(menuMotion)) {
            // 面板在遮罩上方，背景点击关闭菜单，子页返回只改变面板内容。
            Spacer(
                Modifier.matchParentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { if (menuMotion.isInteractive) onDismiss() },
                    )
                    .clearAndSetSemantics {},
            )
            ThemeScriptPopupPanel(
                surfaceId = "attachmentMenu",
                containerColor = placement.containerColor,
                // 经典菜单避开整条输入栏；Agent 沿用底部操作行的定位和主题偏移。
                alignStart = placement.classic,
                aboveComposer = placement.classic && !placement.embedded,
                // 保留面板空白区域的命中，触摸事件仍能到达行和搜索框。
                modifier = Modifier.width(272.dp).heightIn(max = 320.dp).pointerInput(Unit) {},
                menuMotion = menuMotion,
                defaultShape = RoundedCornerShape(14.dp),
                content = menuContent,
            )
        }
    }
    if (showImagePicker) {
        ChatImagePickerDialog(
            onDismiss = { showImagePicker = false },
            onImagesSelected = { uris ->
                uris.forEach { onAttachImage(it.toString()) }
                showImagePicker = false
                onDismiss()
            },
        )
    }
}

private data class AttachmentInputTile(val icon: ImageVector, val label: String, val onClick: () -> Unit)

@Composable
private fun AttachmentMenuHome(
    dismissPicker: () -> Unit,
    onFile: () -> Unit,
    onPhoto: () -> Unit,
    onCamera: () -> Unit,
    onMemory: () -> Unit,
    onPackages: () -> Unit,
    onDeviceContext: () -> Unit,
    continueGenerationEnabled: Boolean,
    onContinueGeneration: () -> Unit,
    onVoiceCall: () -> Unit,
) {
    val picker = LocalPluginAttachmentPicker.current
    val extra = if (picker == null) emptyList() else LocalToolPkgHosts.current[ToolPkgNavigationHost.ATTACHMENTS].map { item ->
        AttachmentInputTile(item.icon, item.title, { picker(item); dismissPicker() })
    }
    val file = AttachmentInputTile(Icons.Default.Description, stringResource(R.string.attachment_file), onFile)
    val photo = AttachmentInputTile(Icons.Default.Image, stringResource(R.string.attachment_photo), onPhoto)
    val camera = AttachmentInputTile(Icons.Default.PhotoCamera, stringResource(R.string.attachment_camera), onCamera)
    val memory = AttachmentInputTile(Icons.Default.Memory, stringResource(R.string.attachment_memory), onMemory)

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AttachmentSectionLabel(stringResource(R.string.attachment_menu_direct_input))
        val inputTiles = listOf(file, photo, camera, memory) + extra
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 窄窗口分成两行，给每个卡片保留足够的触控宽度。
            val columnCount = if (maxWidth >= 210.dp) 4 else 2
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                inputTiles.chunked(columnCount).forEach { tiles ->
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tiles.forEach { tile ->
                            AttachmentInputCard(tile, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        AttachmentSectionLabel(stringResource(R.string.attachment_menu_context_capabilities))
        AttachmentMenuRow(
            icon = Icons.Default.AutoAwesome,
            title = stringResource(R.string.attachment_menu_tools),
            subtitle = "${stringResource(R.string.attachment_package)} · ${stringResource(R.string.package_tab_skills)} · MCP",
            accented = true,
            onClick = onPackages,
            trailing = { AttachmentChevron() },
        )
        AttachmentMenuRow(
            icon = Icons.Default.DeviceHub,
            title = stringResource(R.string.attachment_menu_device_perception),
            subtitle = stringResource(R.string.attachment_device_summary),
            onClick = onDeviceContext,
            trailing = {
                val colors = MaterialTheme.colorScheme
                Text(
                    text = "4",
                    modifier = Modifier.background(colors.primary.copy(alpha = .12f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    color = colors.primary,
                    style = MaterialTheme.typography.labelSmall,
                )
                AttachmentChevron()
            },
        )
        HorizontalDivider(Modifier.padding(horizontal = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AttachmentQuickAction(
                icon = Icons.Default.PlayArrow,
                title = stringResource(R.string.chat_continue_generation),
                modifier = Modifier.weight(1f),
                enabled = continueGenerationEnabled,
                onClick = onContinueGeneration,
            )
            AttachmentQuickAction(
                icon = Icons.Default.Call,
                title = stringResource(R.string.floating_voice_call),
                modifier = Modifier.weight(1f),
                enabled = true,
                onClick = onVoiceCall,
            )
        }
    }
}

@Composable
private fun AttachmentSectionLabel(title: String) {
    Text(
        text = title,
        modifier = Modifier.padding(start = 6.dp, top = 2.dp, bottom = 2.dp).semantics { heading() },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AttachmentInputCard(tile: AttachmentInputTile, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.heightIn(min = 64.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.onSurface.copy(alpha = 0.05f))
            .clickable(role = Role.Button, onClick = withLightTap(tile.onClick))
            .padding(horizontal = 3.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Icon(tile.icon, contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(22.dp))
        Text(
            text = tile.label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AttachmentQuickAction(
    icon: ImageVector,
    title: String,
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val labelColor = if (enabled) colors.onSurfaceVariant else colors.onSurface.copy(alpha = 0.38f)
    Row(
        modifier.heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = withLightTap(onClick))
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = labelColor, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(title, style = MaterialTheme.typography.labelMedium, color = labelColor)
    }
}

// 五根波形线区分录制素材与听写，不引入完整的扩展图标库。
private val recordAudioIcon by lazy {
    ImageVector.Builder("RecordAudio", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round) {
            moveTo(3f, 10f); lineTo(3f, 14f)
            moveTo(7.5f, 6f); lineTo(7.5f, 18f)
            moveTo(12f, 3f); lineTo(12f, 21f)
            moveTo(16.5f, 7f); lineTo(16.5f, 17f)
            moveTo(21f, 10f); lineTo(21f, 14f)
        }
    }.build()
}

@Composable
private fun DeviceContextMenu(
    onBack: () -> Unit,
    onRecordAudio: () -> Unit,
    onScreenContent: () -> Unit,
    onNotifications: () -> Unit,
    onLocation: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(8.dp)) {
        AttachmentSubpageHeader(stringResource(R.string.attachment_menu_device_perception), onBack)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            AttachmentMenuRow(
                icon = recordAudioIcon,
                title = stringResource(R.string.attachment_record_audio),
                subtitle = stringResource(R.string.attachment_record_description,
                    AudioAttachmentRecorder.MAX_DURATION_MS / 60_000L),
                accented = true,
                onClick = onRecordAudio,
            )
            AttachmentMenuRow(
                icon = Icons.Default.ScreenshotMonitor,
                title = stringResource(R.string.attachment_screen_content),
                subtitle = stringResource(R.string.attachment_menu_screen_description),
                onClick = onScreenContent,
            )
            AttachmentMenuRow(
                icon = Icons.Default.Notifications,
                title = stringResource(R.string.attachment_notifications),
                subtitle = stringResource(R.string.attachment_menu_notifications_description),
                onClick = onNotifications,
            )
            AttachmentMenuRow(
                icon = Icons.Default.LocationOn,
                title = stringResource(R.string.attachment_location),
                subtitle = stringResource(R.string.attachment_menu_location_description),
                onClick = onLocation,
            )
        }
    }
}

@Composable
private fun AttachmentSubpageHeader(title: String, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = withLightTap(onBack))
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = colors.primary,
                modifier = Modifier.size(16.dp))
            Text(stringResource(R.string.back), style = MaterialTheme.typography.labelLarge, color = colors.primary)
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun AttachmentChevron() {
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun AttachmentMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    accented: Boolean = false,
    titleMaxLines: Int = 2,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = withLightTap(onClick))
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(
                if (accented) colors.primary.copy(alpha = 0.14f) else colors.onSurface.copy(alpha = 0.08f),
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp),
                tint = if (accented) colors.primary else colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface,
                maxLines = titleMaxLines, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun rememberCameraCaptureLauncher(
        onTakePhoto: (Uri) -> Unit,
        onDismiss: () -> Unit
): () -> Unit {
    val context = LocalContext.current
    val latestOnTakePhoto by rememberUpdatedState(onTakePhoto)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    var tempCameraUri by remember { mutableStateOf<Uri?>(null) }

    val takePictureLauncher =
            rememberLauncherForActivityResult(contract = ActivityResultContracts.TakePicture()) { success ->
                val capturedUri = tempCameraUri
                tempCameraUri = null
                if (success && capturedUri != null) {
                    latestOnTakePhoto(capturedUri)
                    latestOnDismiss()
                }
            }

    fun launchCameraCapture() {
        val uri = createTempCameraUri(context)
        tempCameraUri = uri
        takePictureLauncher.launch(uri)
    }

    val requestCameraPermissionLauncher =
            rememberLauncherForActivityResult(contract = ActivityResultContracts.RequestPermission()) { isGranted ->
                if (isGranted) {
                    launchCameraCapture()
                } else {
                    OKToast.warning(
                                    context,
                                    context.getString(R.string.camera_permission_denied_toast),
                                    OKToast.LENGTH_SHORT
                            )
                            .show()
                }
            }

    return {
        val hasCameraPermission =
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
        if (hasCameraPermission) {
            launchCameraCapture()
        } else {
            requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
}

private fun createTempCameraUri(context: Context): Uri {
    val authority = "${context.applicationContext.packageName}.fileprovider"
    val tmpFile =
            File.createTempFile("temp_image_", ".jpg", context.cacheDir).apply {
                createNewFile()
                deleteOnExit()
            }
    return FileProvider.getUriForFile(context, authority, tmpFile)
}

private fun getAttachmentSource(uri: Uri): String? {
    return when (uri.scheme) {
        "file" -> uri.path
        "content" -> uri.toString()
        else -> null
    }
}
