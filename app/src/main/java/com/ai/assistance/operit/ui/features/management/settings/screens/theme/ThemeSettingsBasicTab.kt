package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import com.ai.assistance.operit.ui.components.slider.WorkbenchSlider
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CardColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.management.settings.components.ColorPickerDialog
import com.ai.assistance.operit.ui.features.management.settings.language.ThemeLanguageSection
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.*
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchDialog
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchRow
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.themeWorkbenchFontLabel
import com.ai.assistance.operit.ui.features.management.settings.sections.ThemeSettingsColorCustomizationSection
import com.ai.assistance.operit.ui.features.management.settings.sections.ThemeSettingsFontSection
import com.ai.assistance.operit.ui.features.management.settings.sections.withPair
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.files.FileUtils
import com.ai.assistance.operit.util.logging.AppLogger
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun ThemeAppearanceChapter(shared: ThemeSettingsShared, cardColors: CardColors) {
    val session = shared.editorSession
    val values by session.values.collectAsState()
    ThemeSettingsBasicColorPanel(shared, cardColors, values)
    ThemeFieldAnchor(ThemePreferenceValues.SCRIPT_URI_KEY)
    com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio.ThemeStudioEntry(
        session, shared.projectKey, shared.targetName,
    )
}

@Composable
internal fun ThemeFontChapter(
    shared: ThemeSettingsShared,
    pickGlobalFont: () -> Unit,
    cardColors: CardColors,
    languageChangeEnabled: Boolean,
    onLanguageSelected: (String) -> Unit,
) {
    val session = shared.editorSession
    val values by session.values.collectAsState()
    var showFont by remember { mutableStateOf(false) }
    ThemeWorkbenchRow(
        title = stringResource(R.string.theme_font_settings),
        value = themeWorkbenchFontLabel(values.requiredBoolean("use_custom_font"),
            values.requiredString("font_type"), values.requiredString("system_font_name"),
            values.string("custom_font_path")),
        onClick = { showFont = true },
    )
    ThemeFieldAnchor("font_scale")
    val scale = values.requiredFloat("font_scale")
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.theme_workbench_font_size), style = MaterialTheme.typography.bodyMedium)
        WorkbenchSlider(scale, { session.setFloat("font_scale", it) }, Modifier.weight(1f),
            valueRange = 0.8f..1.5f, steps = 6)
        Text("${(scale * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
    }
    if (showFont) ThemeWorkbenchDialog(stringResource(R.string.theme_font_settings), { showFont = false }) {
        ThemeSettingsFontSection(cardColors, shared.context, session,
            values.requiredBoolean("use_custom_font"), values.requiredString("font_type"),
            values.requiredString("system_font_name"), values.string("custom_font_path"), scale, pickGlobalFont)
    }
    ThemeLanguageSection(cardColors, languageChangeEnabled, onLanguageSelected)
}

@Composable
internal fun rememberGlobalFontPicker(context: Context, shared: ThemeSettingsShared): () -> Unit {
    val editorSession = shared.editorSession
    val fontPickerLauncher =
        rememberLauncherForActivityResult(contract = ActivityResultContracts.GetContent()) {
            uri: Uri? ->
            if (uri != null) {
                val request = editorSession.startImport("custom_font_path")
                shared.scope.launchThemeImport {
                    val extension = FileUtils.getFileExtension(context, uri)?.lowercase()
                    if (
                        extension != null &&
                            (extension == "ttf" || extension == "otf" || extension == "ttc")
                    ) {
                        val internalUri =
                            FileUtils.copyFileToInternalStorage(context, uri, "custom_font")
                        if (internalUri != null) {
                            AppLogger.d("ThemeSettings", "Font file saved to: $internalUri")
                            val internalUriString = internalUri.toString()
                            if (!editorSession.acceptImport("custom_font_path", request, internalUriString)) return@launchThemeImport
                            editorSession.update { current ->
                                current
                                    .withString("custom_font_path", internalUriString)
                                    .withString("font_type", UserPreferencesManager.FONT_TYPE_FILE)
                                    .withBoolean("use_custom_font", true)
                            }
                            OKToast.success(
                                    context,
                                    context.getString(R.string.font_file_saved, extension),
                                    OKToast.LENGTH_SHORT,
                                )
                                .show()
                        } else {
                            OKToast.error(
                                    context,
                                    context.getString(R.string.font_file_save_failed),
                                    OKToast.LENGTH_LONG,
                                )
                                .show()
                        }
                    } else {
                        OKToast.warning(
                                context,
                                context.getString(R.string.unsupported_font_format),
                                OKToast.LENGTH_LONG,
                            )
                            .show()
                    }
                }
            }
        }
    return { fontPickerLauncher.launch("*/*") }
}

@Composable
private fun ThemeSettingsBasicColorPanel(
    shared: ThemeSettingsShared,
    cardColors: CardColors,
    values: ThemePreferenceValues,
) {
    val editorSession = shared.editorSession
    val colors = com.ai.assistance.operit.ui.theme.resolveThemeColorScheme(
        shared.context, com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot.current.copy(values = values),
    )
    val defaultPrimaryColor = colors.primary.toArgb()
    val defaultSecondaryColor = colors.secondary.toArgb()
    val useCustomColorsInput = values.requiredBoolean("use_custom_colors")
    val primaryColorInput = values.int("custom_primary_color") ?: defaultPrimaryColor
    val secondaryColorInput = values.int("custom_secondary_color") ?: defaultSecondaryColor
    val onColorModeInput = values.requiredString("on_color_mode")
    val recentColors by editorSession.recentColorsFlow.collectAsState(initial = emptyList())
    var showColorPicker by remember { mutableStateOf(false) }
    var currentColorPickerMode by remember { mutableStateOf("primary") }

    ThemeSettingsColorCustomizationSection(
        cardColors = cardColors,
        editorSession = editorSession,
        useCustomColorsInput = useCustomColorsInput,
        primaryColorInput = primaryColorInput,
        secondaryColorInput = secondaryColorInput,
        onColorModeInput = onColorModeInput,
        onShowColorPicker = {
            currentColorPickerMode = it
            showColorPicker = true
        },
    )

    if (showColorPicker) {
        ColorPickerDialog(
            showColorPicker = showColorPicker,
            currentColorPickerMode = currentColorPickerMode,
            primaryColorInput = primaryColorInput,
            secondaryColorInput = secondaryColorInput,
            cursorUserBubbleColorInput = MaterialTheme.colorScheme.primaryContainer.toArgb(),
            bubbleUserBubbleColorInput = MaterialTheme.colorScheme.primaryContainer.toArgb(),
            bubbleAiBubbleColorInput = MaterialTheme.colorScheme.surface.toArgb(),
            bubbleUserTextColorInput = MaterialTheme.colorScheme.onPrimaryContainer.toArgb(),
            bubbleAiTextColorInput = MaterialTheme.colorScheme.onSurface.toArgb(),
            recentColors = recentColors,
            onColorSelected = { primary, secondary, _, _, _, _, _ ->
                updateDraftThemeColor(
                    shared = shared,
                    currentColorPickerMode = currentColorPickerMode,
                    primaryColor = primary,
                    secondaryColor = secondary,
                    base = primaryColorInput to secondaryColorInput,
                )
            },
            onDismiss = { showColorPicker = false },
        )
    }
}

private fun updateDraftThemeColor(
    shared: ThemeSettingsShared,
    currentColorPickerMode: String,
    primaryColor: Int?,
    secondaryColor: Int?,
    base: Pair<Int, Int>,
) {
    val selected = (if (currentColorPickerMode == "primary") primaryColor else secondaryColor) ?: return
    val editorSession = shared.editorSession
    editorSession.update { current ->
        val pair = if (currentColorPickerMode == "primary") selected to base.second else base.first to selected
        current.withPair(pair)
    }
    shared.scope.launch { editorSession.addRecentColor(selected) }
}
