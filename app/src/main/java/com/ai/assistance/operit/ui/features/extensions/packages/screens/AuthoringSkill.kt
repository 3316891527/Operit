package com.ai.assistance.operit.ui.features.extensions.packages.screens

import androidx.annotation.StringRes
import com.ai.assistance.operit.R

/** 仅这两个技能由 APK 提供安装器和图标，不给第三方技能增加清单字段。 */
internal enum class AuthoringSkill(
    val id: String,
    val repository: String,
    val installer: String,
    val logo: String,
    @StringRes val title: Int,
    @StringRes val description: Int,
    @StringRes val successMessage: Int,
    @StringRes val failureMessage: Int,
) {
    PLUGIN(
        "SandboxPackage_DEV", "3316891527/OperitAI-Toolpkg-Dev-Docs",
        QUICK_PLUGIN_CREATOR_INSTALL_ASSET, "authoring-skills/plugin-dev.svg",
        R.string.authoring_plugin_title, R.string.authoring_plugin_description,
        R.string.quick_plugin_creator_setup_success, R.string.quick_plugin_creator_setup_failed,
    ),
    THEME(
        "Operit_Theme_DEV", "3316891527/OperitAI-Theme-Dev-Docs",
        "theme-dev/scripts/install_or_update.js", "authoring-skills/theme-dev.svg",
        R.string.authoring_theme_title, R.string.authoring_theme_description,
        R.string.authoring_theme_success, R.string.authoring_theme_failed,
    );

    val route: String get() = "builtin-skill:$id"

    fun matches(type: String, query: String, displayName: String, detail: String): Boolean {
        if (type.isNotEmpty() && type != "skill") return false
        val term = query.trim()
        return term.isEmpty() || listOf(id, displayName, detail, repository).any { it.contains(term, true) }
    }
}
