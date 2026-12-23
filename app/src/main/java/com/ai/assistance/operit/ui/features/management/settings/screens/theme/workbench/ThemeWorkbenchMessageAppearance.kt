package com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench

import com.ai.assistance.operit.data.preferences.messagestyle.BubbleWideLayoutPreferences
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.data.preferences.glass.GlassRegion
import com.ai.assistance.operit.data.preferences.transparency.ThemeTransparencyPreferences
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.style.bubble.BubbleImageStyleConfig
import com.ai.assistance.operit.ui.features.management.settings.components.ChatStyleOption
import com.ai.assistance.operit.ui.features.management.settings.components.bubble.BubbleImageStyleEditor
import com.ai.assistance.operit.ui.features.management.settings.components.transparency.BackgroundTransparencySlider
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemeEditorSession
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemeFieldAnchor
import com.ai.assistance.operit.ui.features.management.settings.sections.BubbleFontStyleEditor
import com.ai.assistance.operit.ui.features.management.settings.sections.NineSliceSourcePreviewCard
import com.ai.assistance.operit.ui.features.management.settings.sections.glass.GlassParametersEntry
import com.ai.assistance.operit.ui.theme.*
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

@Composable
internal fun ThemeSettingsChatStyleSection(
    cardColors: CardColors,
    editorSession: ThemeEditorSession,
    userChatStyleInput: String,
    aiChatStyleInput: String,
    bubbleShowAvatarInput: Boolean,
    cursorUserBubbleFollowThemeInput: Boolean,
    cursorUserBubbleLiquidGlassInput: Boolean,
    cursorUserBubbleWaterGlassInput: Boolean,
    bubbleUserBubbleLiquidGlassInput: Boolean,
    bubbleUserBubbleWaterGlassInput: Boolean,
    bubbleAiBubbleLiquidGlassInput: Boolean,
    bubbleAiBubbleWaterGlassInput: Boolean,
    cursorUserBubbleColorInput: Int,
    bubbleUserBubbleColorInput: Int,
    bubbleAiBubbleColorInput: Int,
    bubbleUserTextColorInput: Int,
    bubbleAiTextColorInput: Int,
    bubbleUserUseCustomFontInput: Boolean,
    bubbleUserFontTypeInput: String,
    bubbleUserSystemFontNameInput: String,
    bubbleUserCustomFontPathInput: String?,
    onPickBubbleUserFont: () -> Unit,
    bubbleAiUseCustomFontInput: Boolean,
    bubbleAiFontTypeInput: String,
    bubbleAiSystemFontNameInput: String,
    bubbleAiCustomFontPathInput: String?,
    onPickBubbleAiFont: () -> Unit,
    onShowColorPicker: (String) -> Unit,
    bubbleUserUseImageInput: Boolean,
    bubbleAiUseImageInput: Boolean,
    bubbleUserImageUriInput: String?,
    bubbleAiImageUriInput: String?,
    onPickBubbleUserImage: () -> Unit,
    onPickBubbleAiImage: () -> Unit,
    onClearBubbleUserImage: () -> Unit,
    onClearBubbleAiImage: () -> Unit,
    bubbleUserImageCropLeftInput: Float,
    bubbleUserImageCropTopInput: Float,
    bubbleUserImageCropRightInput: Float,
    bubbleUserImageCropBottomInput: Float,
    bubbleUserImageRepeatStartInput: Float,
    bubbleUserImageRepeatEndInput: Float,
    bubbleUserImageRepeatYStartInput: Float,
    bubbleUserImageRepeatYEndInput: Float,
    bubbleUserImageScaleInput: Float,
    bubbleAiImageCropLeftInput: Float,
    bubbleAiImageCropTopInput: Float,
    bubbleAiImageCropRightInput: Float,
    bubbleAiImageCropBottomInput: Float,
    bubbleAiImageRepeatStartInput: Float,
    bubbleAiImageRepeatEndInput: Float,
    bubbleAiImageRepeatYStartInput: Float,
    bubbleAiImageRepeatYEndInput: Float,
    bubbleAiImageScaleInput: Float,
    bubbleImageRenderModeInput: String,
    bubbleUserRoundedCornersEnabledInput: Boolean,
    bubbleAiRoundedCornersEnabledInput: Boolean,
    bubbleUserContentPaddingLeftInput: Float,
    bubbleUserContentPaddingRightInput: Float,
    bubbleAiContentPaddingLeftInput: Float,
    bubbleAiContentPaddingRightInput: Float,
    user: Boolean,
    onUserChange: (Boolean) -> Unit,
) {
    val values by editorSession.values.collectAsState()
    val opened = if (user) "user" else "ai"
    var nested by remember(user) { mutableStateOf<String?>(null) }
    val previewUserImageStyle =
        remember(
            bubbleUserBubbleLiquidGlassInput,
            bubbleUserBubbleWaterGlassInput,
            bubbleUserUseImageInput,
            bubbleUserImageUriInput,
            bubbleUserImageCropLeftInput,
            bubbleUserImageCropTopInput,
            bubbleUserImageCropRightInput,
            bubbleUserImageCropBottomInput,
            bubbleUserImageRepeatStartInput,
            bubbleUserImageRepeatEndInput,
            bubbleUserImageRepeatYStartInput,
            bubbleUserImageRepeatYEndInput,
            bubbleUserImageScaleInput,
            bubbleImageRenderModeInput,
        ) {
            val imageUri = bubbleUserImageUriInput
            if (
                !bubbleUserBubbleLiquidGlassInput &&
                    !bubbleUserBubbleWaterGlassInput &&
                    bubbleUserUseImageInput &&
                    !imageUri.isNullOrBlank()
            ) {
                BubbleImageStyleConfig(
                    imageUri = imageUri,
                    cropLeftRatio = bubbleUserImageCropLeftInput,
                    cropTopRatio = bubbleUserImageCropTopInput,
                    cropRightRatio = bubbleUserImageCropRightInput,
                    cropBottomRatio = bubbleUserImageCropBottomInput,
                    repeatXStartRatio = bubbleUserImageRepeatStartInput,
                    repeatXEndRatio = bubbleUserImageRepeatEndInput,
                    repeatYStartRatio = bubbleUserImageRepeatYStartInput,
                    repeatYEndRatio = bubbleUserImageRepeatYEndInput,
                    imageScale = bubbleUserImageScaleInput,
                    renderMode = bubbleImageRenderModeInput,
                )
            } else {
                null
            }
        }
    val previewAiImageStyle =
        remember(
            bubbleAiBubbleLiquidGlassInput,
            bubbleAiBubbleWaterGlassInput,
            bubbleAiUseImageInput,
            bubbleAiImageUriInput,
            bubbleAiImageCropLeftInput,
            bubbleAiImageCropTopInput,
            bubbleAiImageCropRightInput,
            bubbleAiImageCropBottomInput,
            bubbleAiImageRepeatStartInput,
            bubbleAiImageRepeatEndInput,
            bubbleAiImageRepeatYStartInput,
            bubbleAiImageRepeatYEndInput,
            bubbleAiImageScaleInput,
            bubbleImageRenderModeInput,
        ) {
            val imageUri = bubbleAiImageUriInput
            if (
                !bubbleAiBubbleLiquidGlassInput &&
                    !bubbleAiBubbleWaterGlassInput &&
                    bubbleAiUseImageInput &&
                    !imageUri.isNullOrBlank()
            ) {
                BubbleImageStyleConfig(
                    imageUri = imageUri,
                    cropLeftRatio = bubbleAiImageCropLeftInput,
                    cropTopRatio = bubbleAiImageCropTopInput,
                    cropRightRatio = bubbleAiImageCropRightInput,
                    cropBottomRatio = bubbleAiImageCropBottomInput,
                    repeatXStartRatio = bubbleAiImageRepeatStartInput,
                    repeatXEndRatio = bubbleAiImageRepeatEndInput,
                    repeatYStartRatio = bubbleAiImageRepeatYStartInput,
                    repeatYEndRatio = bubbleAiImageRepeatYEndInput,
                    imageScale = bubbleAiImageScaleInput,
                    renderMode = bubbleImageRenderModeInput,
                )
            } else {
                null
            }
        }
    val userIsCursor = userChatStyleInput == UserPreferencesManager.CHAT_STYLE_CURSOR
    val aiIsCursor = aiChatStyleInput == UserPreferencesManager.CHAT_STYLE_CURSOR
    val userBaseColor = when {
        userIsCursor && cursorUserBubbleFollowThemeInput -> MaterialTheme.colorScheme.primaryContainer
        userIsCursor -> Color(cursorUserBubbleColorInput)
        else -> Color(bubbleUserBubbleColorInput)
    }
    val aiBaseColor = if (aiIsCursor) MaterialTheme.colorScheme.surface else Color(bubbleAiBubbleColorInput)
    val userOpacityKey = if (userIsCursor) ThemeTransparencyPreferences.CURSOR_USER else ThemeTransparencyPreferences.BUBBLE_USER
    val aiOpacityKey = if (aiIsCursor) ThemeTransparencyPreferences.CURSOR_AI else ThemeTransparencyPreferences.BUBBLE_AI
    val userGlassEnabled = if (userIsCursor) {
        (cursorUserBubbleWaterGlassInput && isWaterGlassSupported()) ||
            (cursorUserBubbleLiquidGlassInput && isLiquidGlassSupported())
    } else {
        (bubbleUserBubbleWaterGlassInput && isWaterGlassSupported()) ||
            (bubbleUserBubbleLiquidGlassInput && isLiquidGlassSupported())
    }
    val aiGlassEnabled = !aiIsCursor &&
        ((bubbleAiBubbleWaterGlassInput && isWaterGlassSupported()) ||
            (bubbleAiBubbleLiquidGlassInput && isLiquidGlassSupported()))
    val legacyUserOpacity = when {
        userGlassEnabled -> values.requiredFloat("glass_tint_opacity")
        !userIsCursor && previewUserImageStyle != null -> 1f
        else -> userBaseColor.alpha
    }
    val legacyAiOpacity = when {
        aiIsCursor -> 0f
        aiGlassEnabled -> values.requiredFloat("glass_tint_opacity")
        previewAiImageStyle != null -> 1f
        else -> aiBaseColor.alpha
    }
    val userOpacity = ThemeTransparencyPreferences.opacity(values, userOpacityKey, legacyUserOpacity)
    val aiOpacity = ThemeTransparencyPreferences.opacity(values, aiOpacityKey, legacyAiOpacity)
    ThemeWorkbenchSegments(
        options = listOf(
            "user" to stringResource(R.string.theme_workbench_user_message),
            "ai" to stringResource(R.string.theme_workbench_ai_message),
        ),
        selected = opened,
    ) { onUserChange(it == "user") }
    ThemeFieldAnchor("user_chat_style", "ai_chat_style", "chat_style")
    ThemeMessageStyleSelector(
        stringResource(R.string.chat_style_title),
        if (user) userChatStyleInput else aiChatStyleInput,
    ) { editorSession.setString(if (user) "user_chat_style" else "ai_chat_style", it) }
    if (user) {
            ThemeWorkbenchCard(
                stringResource(R.string.theme_workbench_colors_text),
                icon = Icons.Default.Palette,
            ) {
                if (!userIsCursor) {
                    ThemeFieldAnchor("bubble_user_bubble_color")
                    ThemeWorkbenchColorRow(
                        stringResource(R.string.theme_workbench_background_color),
                        Color(bubbleUserBubbleColorInput),
                    ) {
                        onShowColorPicker("bubbleUserBubble")
                    }
                    ThemeWorkbenchDivider()
                    ThemeFieldAnchor("bubble_user_text_color")
                    ThemeWorkbenchColorRow(
                        stringResource(R.string.theme_workbench_text_color),
                        Color(bubbleUserTextColorInput),
                    ) {
                        onShowColorPicker("bubbleUserText")
                    }
                    ThemeWorkbenchDivider()
                    ThemeFieldAnchor("bubble_user_use_custom_font", "bubble_user_font_type",
                        "bubble_user_system_font_name", "bubble_user_custom_font_path")
                    ThemeWorkbenchRow(
                        stringResource(R.string.theme_workbench_message_font),
                        value =
                            themeWorkbenchFontLabel(
                                bubbleUserUseCustomFontInput,
                                bubbleUserFontTypeInput,
                                bubbleUserSystemFontNameInput,
                                bubbleUserCustomFontPathInput,
                                message = true,
                            ),
                    ) {
                        nested = "font"
                    }
                    ThemeWorkbenchDivider()
                    ThemeFieldAnchor("bubble_rounded_corners_enabled")
                    ThemeWorkbenchSwitchRow(
                        stringResource(R.string.chat_style_bubble_rounded_corners),
                        bubbleUserRoundedCornersEnabledInput,
                    ) {
                        editorSession.setBoolean("bubble_rounded_corners_enabled", it)
                    }
                    ThemeWorkbenchDivider()
                    ThemeWideBubbleSwitch(user, values) { key, checked -> editorSession.setBoolean(key, checked) }
                }
                if (userIsCursor) {
                    ThemeFieldAnchor("cursor_user_bubble_follow_theme", "cursor_user_bubble_color")
                    ThemeWorkbenchSwitchRow(
                        stringResource(R.string.chat_style_cursor_user_follow_theme),
                        cursorUserBubbleFollowThemeInput,
                    ) {
                        editorSession.setBoolean("cursor_user_bubble_follow_theme", it)
                    }
                    if (!cursorUserBubbleFollowThemeInput)
                        ThemeWorkbenchColorRow(
                            stringResource(R.string.chat_style_cursor_user_bubble_color),
                            Color(cursorUserBubbleColorInput),
                        ) {
                            onShowColorPicker("cursorUserBubble")
                        }
                }
                ThemeFieldAnchor(userOpacityKey)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    BackgroundTransparencySlider(
                        stringResource(R.string.theme_user_background_transparency),
                        userOpacity,
                    ) {
                        editorSession.setFloat(userOpacityKey, it)
                    }
                }
            }
            ThemeWorkbenchCard(
                stringResource(R.string.theme_workbench_background_texture),
                icon = Icons.Default.BlurOn,
            ) {
                ThemeWorkbenchTextureEditor(
                    editorSession,
                    (if (userIsCursor) "cursor_user_bubble" else "bubble_user_bubble"),
                    (if (userIsCursor) cursorUserBubbleLiquidGlassInput
                    else bubbleUserBubbleLiquidGlassInput),
                    (if (userIsCursor) cursorUserBubbleWaterGlassInput
                    else bubbleUserBubbleWaterGlassInput),
                )
                ThemeWorkbenchDivider()
                GlassParametersEntry(editorSession, GlassRegion.USER_MESSAGE)
            }
            if (!userIsCursor)
                ThemeWorkbenchCard(
                    stringResource(R.string.theme_workbench_image_bubble),
                    icon = Icons.Default.Image,
                ) {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        ThemeFieldAnchor("bubble_image_render_mode", "bubble_${opened}_image_uri", "bubble_${opened}_use_image")
                        BubbleImageStyleEditor(
                            title =
                                stringResource(id = R.string.chat_style_bubble_user_image_title),
                            enabled =
                                !bubbleUserBubbleLiquidGlassInput &&
                                    !bubbleUserBubbleWaterGlassInput &&
                                    bubbleUserUseImageInput,
                            switchEnabled =
                                !bubbleUserBubbleLiquidGlassInput &&
                                    !bubbleUserBubbleWaterGlassInput,
                            description =
                                stringResource(id = R.string.chat_style_bubble_image_desc),
                            onEnabledChange = {
                                editorSession.setBoolean("bubble_user_use_image", it)
                            },
                            imageUri = bubbleUserImageUriInput,
                            onPickImage = onPickBubbleUserImage,
                            onClearImage = onClearBubbleUserImage,
                            cropLeft = bubbleUserImageCropLeftInput,
                            onCropLeftChange = {
                                editorSession.setFloat(
                                    "bubble_user_image_crop_left",
                                    it.coerceIn(0f, 0.45f),
                                )
                            },
                            cropTop = bubbleUserImageCropTopInput,
                            onCropTopChange = {
                                editorSession.setFloat(
                                    "bubble_user_image_crop_top",
                                    it.coerceIn(0f, 0.45f),
                                )
                            },
                            cropRight = bubbleUserImageCropRightInput,
                            onCropRightChange = {
                                editorSession.setFloat(
                                    "bubble_user_image_crop_right",
                                    it.coerceIn(0f, 0.45f),
                                )
                            },
                            cropBottom = bubbleUserImageCropBottomInput,
                            onCropBottomChange = {
                                editorSession.setFloat(
                                    "bubble_user_image_crop_bottom",
                                    it.coerceIn(0f, 0.45f),
                                )
                            },
                            repeatXStart = bubbleUserImageRepeatStartInput,
                            repeatXEnd = bubbleUserImageRepeatEndInput,
                            repeatYStart = bubbleUserImageRepeatYStartInput,
                            repeatYEnd = bubbleUserImageRepeatYEndInput,
                            onStretchRegionChange = { horizontal, vertical ->
                                editorSession.update { values ->
                                    values
                                        .withFloat(
                                            "bubble_user_image_repeat_start",
                                            horizontal.start,
                                        )
                                        .withFloat(
                                            "bubble_user_image_repeat_end",
                                            horizontal.endInclusive,
                                        )
                                        .withFloat(
                                            "bubble_user_image_repeat_y_start",
                                            vertical.start,
                                        )
                                        .withFloat(
                                            "bubble_user_image_repeat_y_end",
                                            vertical.endInclusive,
                                        )
                                }
                            },
                            imageScale = bubbleUserImageScaleInput,
                            onImageScaleChange = {
                                editorSession.setFloat(
                                    "bubble_user_image_scale",
                                    it.coerceIn(0.2f, 3f),
                                )
                            },
                            contentPaddingLeft = bubbleUserContentPaddingLeftInput,
                            contentPaddingRight = bubbleUserContentPaddingRightInput,
                            onContentPaddingChange = { left, right ->
                                editorSession.update { values ->
                                    values
                                        .withFloat("bubble_content_padding_left", left)
                                        .withFloat("bubble_content_padding_right", right)
                                }
                            },
                        )
                        if (previewUserImageStyle != null)
                            NineSliceSourcePreviewCard(
                                stringResource(R.string.chat_style_preview_user_source_title),
                                previewUserImageStyle,
                            )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                    R.string.chat_style_bubble_image_render_mode_nine_patch to
                                        UserPreferencesManager.BUBBLE_IMAGE_RENDER_MODE_NINE_PATCH,
                                    R.string.chat_style_bubble_image_render_mode_tiled to
                                        UserPreferencesManager
                                            .BUBBLE_IMAGE_RENDER_MODE_TILED_NINE_SLICE,
                                )
                                .forEach { (label, mode) ->
                                    ChatStyleOption(
                                        stringResource(label),
                                        bubbleImageRenderModeInput == mode,
                                        Modifier.weight(1f),
                                    ) {
                                        editorSession.setString("bubble_image_render_mode", mode)
                                    }
                                }
                        }
                    }
                }
        }
    if (user && nested == "font")
        ThemeWorkbenchDialog(stringResource(R.string.theme_font_settings), { nested = null }) {
            Column {
                BubbleFontStyleEditor(
                    title = stringResource(id = R.string.chat_style_bubble_user_font_title),
                    useCustomFont = bubbleUserUseCustomFontInput,
                    onUseCustomFontChange = {
                        editorSession.setBoolean("bubble_user_use_custom_font", it)
                    },
                    fontType = bubbleUserFontTypeInput,
                    onFontTypeChange = { editorSession.setString("bubble_user_font_type", it) },
                    systemFontName = bubbleUserSystemFontNameInput,
                    onSystemFontNameChange = {
                        editorSession.setString("bubble_user_system_font_name", it)
                    },
                    customFontPath = bubbleUserCustomFontPathInput,
                    onPickFont = onPickBubbleUserFont,
                    onClearFont = {
                        editorSession.setOptionalString("bubble_user_custom_font_path", null)
                    },
                )
            }
        }
    if (!user) {
            ThemeWorkbenchCard(
                stringResource(R.string.theme_workbench_colors_text),
                icon = Icons.Default.Palette,
            ) {
                if (!aiIsCursor) {
                    ThemeFieldAnchor("bubble_ai_bubble_color")
                    ThemeWorkbenchColorRow(
                        stringResource(R.string.theme_workbench_background_color),
                        Color(bubbleAiBubbleColorInput),
                    ) {
                        onShowColorPicker("bubbleAiBubble")
                    }
                    ThemeWorkbenchDivider()
                    ThemeFieldAnchor("bubble_ai_text_color")
                    ThemeWorkbenchColorRow(
                        stringResource(R.string.theme_workbench_text_color),
                        Color(bubbleAiTextColorInput),
                    ) {
                        onShowColorPicker("bubbleAiText")
                    }
                    ThemeWorkbenchDivider()
                    ThemeFieldAnchor("bubble_ai_use_custom_font", "bubble_ai_font_type",
                        "bubble_ai_system_font_name", "bubble_ai_custom_font_path")
                    ThemeWorkbenchRow(
                        stringResource(R.string.theme_workbench_message_font),
                        value =
                            themeWorkbenchFontLabel(
                                bubbleAiUseCustomFontInput,
                                bubbleAiFontTypeInput,
                                bubbleAiSystemFontNameInput,
                                bubbleAiCustomFontPathInput,
                                message = true,
                            ),
                    ) {
                        nested = "font"
                    }
                    ThemeWorkbenchDivider()
                    ThemeFieldAnchor("bubble_ai_rounded_corners_enabled")
                    ThemeWorkbenchSwitchRow(
                        stringResource(R.string.chat_style_bubble_rounded_corners),
                        bubbleAiRoundedCornersEnabledInput,
                    ) {
                        editorSession.setBoolean("bubble_ai_rounded_corners_enabled", it)
                    }
                    ThemeWorkbenchDivider()
                    ThemeWideBubbleSwitch(user, values) { key, checked -> editorSession.setBoolean(key, checked) }
                }
                ThemeFieldAnchor(aiOpacityKey)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    BackgroundTransparencySlider(
                        stringResource(R.string.theme_ai_background_transparency),
                        aiOpacity,
                    ) {
                        editorSession.setFloat(aiOpacityKey, it)
                    }
                }
            }
            if (!aiIsCursor) {
                ThemeWorkbenchCard(
                    stringResource(R.string.theme_workbench_background_texture),
                    icon = Icons.Default.BlurOn,
                ) {
                    ThemeWorkbenchTextureEditor(
                        editorSession,
                        "bubble_ai_bubble",
                        bubbleAiBubbleLiquidGlassInput,
                        bubbleAiBubbleWaterGlassInput,
                    )
                    ThemeWorkbenchDivider()
                    GlassParametersEntry(editorSession, GlassRegion.AI_MESSAGE)
                }
            }
            if (!aiIsCursor)
                ThemeWorkbenchCard(
                    stringResource(R.string.theme_workbench_image_bubble),
                    icon = Icons.Default.Image,
                ) {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        ThemeFieldAnchor("bubble_image_render_mode", "bubble_${opened}_image_uri", "bubble_${opened}_use_image")
                        BubbleImageStyleEditor(
                            title = stringResource(id = R.string.chat_style_bubble_ai_image_title),
                            enabled =
                                !bubbleAiBubbleLiquidGlassInput &&
                                    !bubbleAiBubbleWaterGlassInput &&
                                    bubbleAiUseImageInput,
                            switchEnabled =
                                !bubbleAiBubbleLiquidGlassInput && !bubbleAiBubbleWaterGlassInput,
                            description =
                                if (
                                    bubbleAiBubbleLiquidGlassInput || bubbleAiBubbleWaterGlassInput
                                ) {
                                    stringResource(
                                        id = R.string.chat_style_bubble_ai_image_disabled_by_glass
                                    )
                                } else {
                                    stringResource(id = R.string.chat_style_bubble_image_desc)
                                },
                            onEnabledChange = {
                                editorSession.setBoolean("bubble_ai_use_image", it)
                            },
                            imageUri = bubbleAiImageUriInput,
                            onPickImage = onPickBubbleAiImage,
                            onClearImage = onClearBubbleAiImage,
                            cropLeft = bubbleAiImageCropLeftInput,
                            onCropLeftChange = {
                                editorSession.setFloat(
                                    "bubble_ai_image_crop_left",
                                    it.coerceIn(0f, 0.45f),
                                )
                            },
                            cropTop = bubbleAiImageCropTopInput,
                            onCropTopChange = {
                                editorSession.setFloat(
                                    "bubble_ai_image_crop_top",
                                    it.coerceIn(0f, 0.45f),
                                )
                            },
                            cropRight = bubbleAiImageCropRightInput,
                            onCropRightChange = {
                                editorSession.setFloat(
                                    "bubble_ai_image_crop_right",
                                    it.coerceIn(0f, 0.45f),
                                )
                            },
                            cropBottom = bubbleAiImageCropBottomInput,
                            onCropBottomChange = {
                                editorSession.setFloat(
                                    "bubble_ai_image_crop_bottom",
                                    it.coerceIn(0f, 0.45f),
                                )
                            },
                            repeatXStart = bubbleAiImageRepeatStartInput,
                            repeatXEnd = bubbleAiImageRepeatEndInput,
                            repeatYStart = bubbleAiImageRepeatYStartInput,
                            repeatYEnd = bubbleAiImageRepeatYEndInput,
                            onStretchRegionChange = { horizontal, vertical ->
                                editorSession.update { values ->
                                    values
                                        .withFloat("bubble_ai_image_repeat_start", horizontal.start)
                                        .withFloat(
                                            "bubble_ai_image_repeat_end",
                                            horizontal.endInclusive,
                                        )
                                        .withFloat("bubble_ai_image_repeat_y_start", vertical.start)
                                        .withFloat(
                                            "bubble_ai_image_repeat_y_end",
                                            vertical.endInclusive,
                                        )
                                }
                            },
                            imageScale = bubbleAiImageScaleInput,
                            onImageScaleChange = {
                                editorSession.setFloat(
                                    "bubble_ai_image_scale",
                                    it.coerceIn(0.2f, 3f),
                                )
                            },
                            contentPaddingLeft = bubbleAiContentPaddingLeftInput,
                            contentPaddingRight = bubbleAiContentPaddingRightInput,
                            onContentPaddingChange = { left, right ->
                                editorSession.update { values ->
                                    values
                                        .withFloat("bubble_ai_content_padding_left", left)
                                        .withFloat("bubble_ai_content_padding_right", right)
                                }
                            },
                        )
                        if (previewAiImageStyle != null)
                            NineSliceSourcePreviewCard(
                                stringResource(R.string.chat_style_preview_ai_source_title),
                                previewAiImageStyle,
                            )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                    R.string.chat_style_bubble_image_render_mode_nine_patch to
                                        UserPreferencesManager.BUBBLE_IMAGE_RENDER_MODE_NINE_PATCH,
                                    R.string.chat_style_bubble_image_render_mode_tiled to
                                        UserPreferencesManager
                                            .BUBBLE_IMAGE_RENDER_MODE_TILED_NINE_SLICE,
                                )
                                .forEach { (label, mode) ->
                                    ChatStyleOption(
                                        stringResource(label),
                                        bubbleImageRenderModeInput == mode,
                                        Modifier.weight(1f),
                                    ) {
                                        editorSession.setString("bubble_image_render_mode", mode)
                                    }
                                }
                        }
                    }
                }
        }
    if (!user && nested == "font")
        ThemeWorkbenchDialog(stringResource(R.string.theme_font_settings), { nested = null }) {
            Column {
                BubbleFontStyleEditor(
                    title = stringResource(id = R.string.chat_style_bubble_ai_font_title),
                    useCustomFont = bubbleAiUseCustomFontInput,
                    onUseCustomFontChange = {
                        editorSession.setBoolean("bubble_ai_use_custom_font", it)
                    },
                    fontType = bubbleAiFontTypeInput,
                    onFontTypeChange = { editorSession.setString("bubble_ai_font_type", it) },
                    systemFontName = bubbleAiSystemFontNameInput,
                    onSystemFontNameChange = {
                        editorSession.setString("bubble_ai_system_font_name", it)
                    },
                    customFontPath = bubbleAiCustomFontPathInput,
                    onPickFont = onPickBubbleAiFont,
                    onClearFont = {
                        editorSession.setOptionalString("bubble_ai_custom_font_path", null)
                    },
                )
            }
        }
    Column {
        if (!userIsCursor || !aiIsCursor) {
            ThemeWorkbenchDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.theme_message_bubble_options), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(stringResource(when {
                    !userIsCursor && !aiIsCursor -> R.string.theme_message_bubble_scope_both
                    !userIsCursor -> R.string.theme_message_bubble_scope_user
                    else -> R.string.theme_message_bubble_scope_ai
                }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ThemeFieldAnchor("bubble_show_avatar")
            ThemeWorkbenchSwitchRow(stringResource(R.string.chat_style_bubble_show_avatar), bubbleShowAvatarInput) {
                editorSession.setBoolean("bubble_show_avatar", it)
            }
        }
    }
}

/** 宽度只属于当前消息侧，不放在「显示头像」的双侧共用区域。 */
@Composable
internal fun ThemeWideBubbleSwitch(
    user: Boolean,
    values: ThemePreferenceValues,
    onChange: (String, Boolean) -> Unit,
) {
    val key = if (user) BubbleWideLayoutPreferences.USER else BubbleWideLayoutPreferences.AI
    ThemeFieldAnchor(key)
    ThemeWorkbenchSwitchRow(
        title = stringResource(R.string.chat_style_bubble_wide_layout),
        checked = values.requiredBoolean(key),
        subtitle = stringResource(R.string.theme_workbench_wide_hint),
    ) { onChange(key, it) }
}
