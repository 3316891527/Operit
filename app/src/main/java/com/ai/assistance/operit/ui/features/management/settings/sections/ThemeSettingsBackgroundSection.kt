package com.ai.assistance.operit.ui.features.management.settings.sections

import com.ai.assistance.operit.ui.components.slider.WorkbenchSlider
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.ui.features.management.settings.components.transparency.BackgroundTransparencySlider
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.*
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.*
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

@Composable
internal fun ThemeSettingsBackgroundSection(session: ThemeEditorSession, runtime: ThemeSettingsBackgroundRuntime) {
    val values by session.values.collectAsState()
    val uri = values.string("background_image_uri")
    val enabled = values.requiredBoolean("use_background_image")
    val video = values.requiredString("background_media_type") == UserPreferencesManager.MEDIA_TYPE_VIDEO
    val muted = values.requiredBoolean("video_background_muted")
    val loop = values.requiredBoolean("video_background_loop")
    val blur = values.requiredBoolean("use_background_blur")
    val radius = values.requiredFloat("background_blur_radius")
    val opacity = values.requiredFloat("background_image_opacity")
    var picking by remember(uri, video) { mutableStateOf(false) }
    var audition by remember(uri, video, enabled) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(false, true).forEach { movie ->
            OutlinedButton(onClick = { runtime.mediaPickerLauncher.launch(arrayOf(if (movie) "video/*" else "image/*")) },
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(9.dp)) {
                Icon(if (movie) Icons.Default.Videocam else Icons.Default.Image, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (movie) R.string.theme_select_video else R.string.theme_select_image))
            }
        }
    }
    if (uri.isNullOrBlank()) return
    ThemeWorkbenchSwitchRow(stringResource(R.string.theme_use_custom_bg), enabled) {
        session.setBoolean("use_background_image", it)
    }
    if (enabled) {
        ThemeSampleAnchor(EditBlock.BACKGROUND) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(155.dp).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.background)) {
                val panel = Modifier.fillMaxSize().alpha(opacity).blur(if (blur) radius.dp else 0.dp)
                if (video) ThemePoster(uri, panel)
                else AsyncImage(model = uri, contentDescription = stringResource(R.string.theme_background_preview),
                    modifier = panel, contentScale = ContentScale.Crop)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        if (enabled) {
            TextButton(modifier = Modifier.weight(1f), onClick = { if (video) audition = true else runtime.launchImageCrop(Uri.parse(uri)) }) {
                Text(stringResource(if (video) R.string.theme_media_video else R.string.theme_crop_image))
            }
            TextButton(modifier = Modifier.weight(1f), onClick = { picking = true }) { Text(stringResource(R.string.inline_sample)) }
        }
        TextButton(modifier = Modifier.weight(1f), onClick = session::removeBackground) { Text(stringResource(R.string.inline_remove)) }
    }
    if (picking) ThemeSampleDialog(session, uri, video) { picking = false }
    if (!enabled) return
    ThemeFieldAnchor("video_background_loop", "video_background_muted")
    if (video) {
        VideoSettings(session, muted, loop)
        if (audition) ThemeWorkbenchDialog(stringResource(R.string.theme_media_video), { audition = false }) {
            ThemePreviewVideo(uri, muted, loop, Modifier.fillMaxWidth().height(236.dp).alpha(opacity)
                .blur(if (blur) radius.dp else 0.dp))
            VideoSettings(session, muted, loop)
        }
    }
    ThemeFieldAnchor("background_image_opacity")
    Column(Modifier.padding(horizontal = 16.dp)) {
        BackgroundTransparencySlider(stringResource(R.string.theme_workbench_background_opacity), opacity) {
            session.setFloat("background_image_opacity", it)
        }
    }
    ThemeFieldAnchor("use_background_blur", "background_blur_radius")
    ThemeWorkbenchSwitchRow(stringResource(R.string.theme_background_blur), blur) {
        session.setBoolean("use_background_blur", it)
    }
    if (blur) Column(Modifier.padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.theme_background_blur_radius) + " · " + stringResource(R.string.glass_value_dp, radius),
            style = MaterialTheme.typography.labelMedium)
        WorkbenchSlider(radius.coerceIn(0f, 25f), { session.setFloat("background_blur_radius", it) }, valueRange = 0f..25f)
    }
}

@Composable
private fun VideoSettings(session: ThemeEditorSession, muted: Boolean, loop: Boolean) {
    ThemeWorkbenchSwitchRow(stringResource(R.string.theme_mute), muted) { session.setBoolean("video_background_muted", it) }
    ThemeWorkbenchSwitchRow(stringResource(R.string.inline_loop), loop) { session.setBoolean("video_background_loop", it) }
}
