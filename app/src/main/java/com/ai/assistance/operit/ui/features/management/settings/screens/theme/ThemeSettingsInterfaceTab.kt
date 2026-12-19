package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import androidx.compose.material3.CardColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.ai.assistance.operit.ui.features.management.settings.sections.ThemeSettingsSidebarSection
import com.ai.assistance.operit.ui.features.management.settings.sections.glass.GlassSettingsSection

@Composable
internal fun ThemeGlassChapter(shared: ThemeSettingsShared, cardColors: CardColors, region: com.ai.assistance.operit.data.preferences.glass.GlassRegion, onRegion: (com.ai.assistance.operit.data.preferences.glass.GlassRegion) -> Unit) {
    val values by shared.editorSession.values.collectAsState()
    GlassSettingsSection(shared.editorSession, region, onRegion)
    ThemeSettingsSidebarSection(
        cardColors = cardColors,
        editorSession = shared.editorSession,
        waterGlass = values.requiredBoolean("navigation_drawer_water_glass"),
        buttonGlass = values.requiredBoolean("navigation_drawer_button_liquid_glass"),
    )
}
