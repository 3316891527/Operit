package com.ai.assistance.operit.ui.features.management.settings.sections.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.glass.GlassRegion
import com.ai.assistance.operit.ui.features.extensions.packages.management.packageAddButtonDefault
import com.ai.assistance.operit.ui.features.extensions.packages.management.packageMarketButtonDefault
import com.ai.assistance.operit.ui.features.management.settings.components.ColorPickerDialog
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemeEditorSession
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemeFieldAnchor
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchCard
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchDivider
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchSwitchRow
import com.ai.assistance.operit.ui.theme.isLiquidGlassSupported
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.launch

/** 参数、区域开关和按钮配色共同进入主题编辑会话，保存前不会写入持久配置。 */
@Composable
internal fun GlassSettingsSection(editorSession: ThemeEditorSession, region: GlassRegion, onRegion: (GlassRegion) -> Unit) {
    val values by editorSession.values.collectAsState()
    val supported = isLiquidGlassSupported()
    val scope = rememberCoroutineScope()
    var colorTarget by remember { mutableStateOf<String?>(null) }
    val recentColors by editorSession.recentColorsFlow.collectAsState(initial = emptyList())
    val colors = MaterialTheme.colorScheme
    val colorRows =
        listOf(
            Triple(
                "custom_navigation_drawer_background_color",
                R.string.glass_sidebar_background,
                colors.surface.toArgb(),
            ),
            Triple(
                "custom_navigation_drawer_accent_color",
                R.string.glass_sidebar_accent,
                colors.surfaceContainerHigh.toArgb(),
            ),
            Triple(
                "package_market_button_color",
                R.string.glass_market_button_color,
                colors.packageMarketButtonDefault.toArgb(),
            ),
            Triple(
                "package_add_button_color",
                R.string.glass_add_button_color,
                colors.packageAddButtonDefault.toArgb(),
            ),
        )
    val legacyColorFlags =
        mapOf(
            "custom_navigation_drawer_background_color" to
                "use_custom_navigation_drawer_background_color",
            "custom_navigation_drawer_accent_color" to "use_custom_navigation_drawer_accent_color",
        )

    com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemeRegionGrid(region, values, onRegion)
    GlassInlineParameters(editorSession, region)
    Column {
        listOf(
                GlassRegion.CONVERSATION_LIST to "glass_conversation_list",
                GlassRegion.SETTINGS_CARDS to "glass_settings_cards",
                GlassRegion.PACKAGE_CARDS to "glass_package_cards",
            )
            .forEach { (region, key) ->
                ThemeFieldAnchor(key)
                ThemeWorkbenchDivider()
                ThemeWorkbenchSwitchRow(
                    stringResource(region.titleRes),
                    checked = values.requiredBoolean(key),
                    enabled = supported,
                    onCheckedChange = { editorSession.setBoolean(key, it) },
                )
            }
    }
    ThemeWorkbenchCard(stringResource(R.string.glass_button_colors), icon = Icons.Default.Palette) {
            Column(Modifier.padding(16.dp)) {
                colorRows.forEachIndexed { index, (key, label, defaultColor) ->
                    ThemeFieldAnchor(key, "use_$key")
                    if (index != 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(label),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(
                            onClick = {
                                editorSession.update { current ->
                                    val cleared = current.withInt(key, null)
                                    val flag = legacyColorFlags[key]
                                    if (flag == null) cleared else cleared.withBoolean(flag, false)
                                }
                            },
                            enabled = values.int(key) != null,
                        ) {
                            Text(stringResource(R.string.glass_default_color))
                        }
                        TextButton(onClick = { colorTarget = key }) {
                            Box(
                                Modifier.size(22.dp)
                                    .background(Color(values.int(key) ?: defaultColor), CircleShape)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.glass_choose_color))
                        }
                    }
                }
            }
        }
    colorTarget?.let { key ->
        val row = colorRows.first { it.first == key }
        val selected = values.int(key) ?: row.third
        ColorPickerDialog(
            showColorPicker = true,
            currentColorPickerMode = "primary",
            primaryColorInput = selected,
            secondaryColorInput = selected,
            cursorUserBubbleColorInput = selected,
            bubbleUserBubbleColorInput = selected,
            bubbleAiBubbleColorInput = selected,
            bubbleUserTextColorInput = selected,
            bubbleAiTextColorInput = selected,
            recentColors = recentColors,
            onColorSelected = { primary, _, _, _, _, _, _ ->
                primary?.let { color ->
                    editorSession.update { current ->
                        val colored = current.withInt(key, color)
                        val flag = legacyColorFlags[key]
                        if (flag == null) colored else colored.withBoolean(flag, true)
                    }
                    scope.launch { editorSession.addRecentColor(color) }
                }
                colorTarget = null
            },
            onDismiss = { colorTarget = null },
            titleOverride = stringResource(row.second),
        )
    }
}
