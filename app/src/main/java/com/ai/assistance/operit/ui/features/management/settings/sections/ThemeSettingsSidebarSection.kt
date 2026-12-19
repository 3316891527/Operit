package com.ai.assistance.operit.ui.features.management.settings.sections

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material3.CardColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemeEditorSession
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemeFieldAnchor
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchCard
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchDivider
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchSwitchRow
import com.ai.assistance.operit.ui.theme.isLiquidGlassSupported
import com.ai.assistance.operit.ui.theme.isWaterGlassSupported

@Composable
internal fun ThemeSettingsSidebarSection(
    cardColors: CardColors,
    editorSession: ThemeEditorSession,
    waterGlass: Boolean,
    buttonGlass: Boolean,
) {
    ThemeFieldAnchor("navigation_drawer_water_glass", "navigation_drawer_button_liquid_glass")
    ThemeWorkbenchCard(
        stringResource(R.string.theme_navigation_drawer_title),
        icon = Icons.AutoMirrored.Filled.ViewSidebar,
    ) {
        ThemeWorkbenchSwitchRow(
            stringResource(R.string.theme_navigation_drawer_water_glass),
            checked = waterGlass,
            enabled = isWaterGlassSupported(),
        ) {
            editorSession.setBoolean("navigation_drawer_water_glass", it)
        }
        ThemeWorkbenchDivider()
        ThemeWorkbenchSwitchRow(
            stringResource(R.string.theme_navigation_drawer_button_liquid_glass),
            checked = buttonGlass,
            enabled = isLiquidGlassSupported(),
        ) {
            editorSession.setBoolean("navigation_drawer_button_liquid_glass", it)
        }
    }
}
