package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import android.content.Context
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.util.files.FileUtils
import com.ai.assistance.operit.util.logging.AppLogger
import com.canhub.cropper.CropImageContract
import com.canhub.cropper.CropImageContractOptions
import com.canhub.cropper.CropImageOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal data class ThemeSettingsBackgroundRuntime(
    val launchImageCrop: (Uri) -> Unit,
    val mediaPickerLauncher: ManagedActivityResultLauncher<Array<String>, Uri?>,
)

@Composable
internal fun rememberThemeSettingsBackgroundRuntime(
    context: Context,
    scope: CoroutineScope,
    editorSession: ThemeEditorSession,
): ThemeSettingsBackgroundRuntime {
    val cropImageLauncher =
        rememberLauncherForActivityResult(CropImageContract()) { result ->
            if (result.isSuccessful) {
                val croppedUri = result.uriContent
                if (croppedUri != null) {
                    val request = editorSession.startImport("background_image_uri")
                    scope.launchThemeImport {
                        val internalUri =
                            FileUtils.copyFileToInternalStorage(context, croppedUri, "background")
                        if (internalUri != null) {
                            AppLogger.d("ThemeSettings", "Background image saved to: $internalUri")
                            if (!editorSession.acceptBackground(request, internalUri.toString(),
                                    UserPreferencesManager.MEDIA_TYPE_IMAGE)) return@launchThemeImport
                            OKToast.success(
                                    context,
                                    context.getString(R.string.theme_image_saved),
                                    OKToast.LENGTH_SHORT,
                                )
                                .show()
                        } else {
                            OKToast.error(
                                    context,
                                    context.getString(R.string.theme_copy_failed),
                                    OKToast.LENGTH_LONG,
                                )
                                .show()
                        }
                    }
                }
            } else if (result.error != null) {
                OKToast.error(
                        context,
                        context.getString(R.string.theme_image_crop_failed, result.error!!.message),
                        OKToast.LENGTH_LONG,
                    )
                    .show()
            }
        }

    fun launchImageCrop(uri: Uri) {
        var primaryColor: Int
        var onPrimaryColor: Int
        var surfaceColor: Int
        var statusBarColor: Int

        val isNightMode =
            context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES

        try {
            val typedValue = android.util.TypedValue()
            context.theme.resolveAttribute(android.R.attr.colorPrimary, typedValue, true)
            primaryColor = typedValue.data

            try {
                context.theme.resolveAttribute(android.R.attr.colorPrimaryDark, typedValue, true)
                statusBarColor = typedValue.data
            } catch (e: Exception) {
                statusBarColor = primaryColor
            }

            context.theme.resolveAttribute(android.R.attr.colorBackground, typedValue, true)
            surfaceColor = typedValue.data

            onPrimaryColor =
                if (isNightMode) android.graphics.Color.WHITE else android.graphics.Color.BLACK
        } catch (e: Exception) {
            primaryColor = if (isNightMode) 0xFF9C27B0.toInt() else 0xFF6200EE.toInt()
            statusBarColor = if (isNightMode) 0xFF7B1FA2.toInt() else 0xFF3700B3.toInt()
            surfaceColor =
                if (isNightMode) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            onPrimaryColor =
                if (isNightMode) android.graphics.Color.WHITE else android.graphics.Color.BLACK
        }

        val cropOptions =
            CropImageContractOptions(
                uri,
                CropImageOptions().apply {
                    guidelines = com.canhub.cropper.CropImageView.Guidelines.ON
                    outputCompressFormat = android.graphics.Bitmap.CompressFormat.JPEG
                    outputCompressQuality = 90
                    fixAspectRatio = false
                    cropMenuCropButtonTitle = context.getString(R.string.theme_crop_done)
                    activityTitle = context.getString(R.string.theme_crop_image)
                    toolbarColor = primaryColor
                    toolbarBackButtonColor = onPrimaryColor
                    toolbarTitleColor = onPrimaryColor
                    activityBackgroundColor = surfaceColor
                    backgroundColor = surfaceColor
                    statusBarColor = statusBarColor
                    activityMenuIconColor = onPrimaryColor
                    showCropOverlay = true
                    showProgressBar = true
                    multiTouchEnabled = true
                    autoZoomEnabled = true
                },
            )
        cropImageLauncher.launch(cropOptions)
    }

    // 保留系统文档选择器的相册目录与单文件授权。
    val mediaPickerLauncher =
        rememberLauncherForActivityResult(contract = ActivityResultContracts.OpenDocument()) {
            uri: Uri? ->
            if (uri != null) {
                val isVideo = FileUtils.isVideoFile(context, uri)

                if (isVideo) {
                    val isVideoSizeAcceptable = FileUtils.checkVideoSize(context, uri, 30)

                    if (!isVideoSizeAcceptable) {
                        OKToast.warning(
                                context,
                                context.getString(R.string.theme_video_too_large),
                                OKToast.LENGTH_LONG,
                            )
                            .show()
                        return@rememberLauncherForActivityResult
                    }

                    val request = editorSession.startImport("background_image_uri")
                    scope.launchThemeImport {
                        val internalUri =
                            FileUtils.copyFileToInternalStorage(context, uri, "background_video")

                        if (internalUri != null) {
                            AppLogger.d("ThemeSettings", "Background video saved to: $internalUri")
                            if (!editorSession.acceptBackground(request, internalUri.toString(),
                                    UserPreferencesManager.MEDIA_TYPE_VIDEO)) return@launchThemeImport
                            OKToast.success(
                                    context,
                                    context.getString(R.string.theme_video_saved),
                                    OKToast.LENGTH_SHORT,
                                )
                                .show()
                        } else {
                            OKToast.error(
                                    context,
                                    context.getString(R.string.theme_copy_failed),
                                    OKToast.LENGTH_LONG,
                                )
                                .show()
                        }
                    }
                } else {
                    launchImageCrop(uri)
                }
            }
        }

    return ThemeSettingsBackgroundRuntime(
        launchImageCrop = { launchImageCrop(it) },
        mediaPickerLauncher = mediaPickerLauncher,
    )
}
