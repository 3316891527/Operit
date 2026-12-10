package com.ai.assistance.operit.ui.features.support.demo.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.permissions.AndroidPermissionLevel
import com.ai.assistance.operit.core.tools.permissions.PermissionCapabilities
import com.ai.assistance.operit.ui.features.support.demo.presentation.BasicPermission
import com.ai.assistance.operit.ui.features.support.demo.presentation.PermissionAbility
import com.ai.assistance.operit.ui.features.support.demo.presentation.PermissionService
import com.ai.assistance.operit.ui.features.support.demo.presentation.visiblePermissionServices
import com.ai.assistance.operit.ui.features.support.demo.state.PermissionGrantState
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

private val PanelShape = RoundedCornerShape(18.dp)

@Composable
internal fun PermissionModeCard(
    mode: AndroidPermissionLevel?,
    state: PermissionGrantState,
    onRefresh: () -> Unit,
    onSwitchMode: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = PanelShape,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
    ) {
        Column(Modifier.padding(start = 16.dp, top = 4.dp, end = 12.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.permission_grant_current_mode),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                )
                IconButton(onClick = onRefresh, enabled = !state.refreshing) {
                    val refresh = stringResource(R.string.refresh)
                    if (state.refreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = refresh, modifier = Modifier.size(20.dp))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(mode?.modeLabel() ?: R.string.permission_grant_checking),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (mode != null) {
                    OutlinedButton(onClick = onSwitchMode, enabled = !state.applyingMode) {
                        Text(stringResource(R.string.permission_grant_switch_mode))
                        PermissionChevron()
                    }
                }
            }
            if (mode != null) {
                val note = mode.statusNote(state)
                Text(
                    stringResource(note),
                    modifier = Modifier.padding(top = 8.dp, end = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@StringRes
private fun AndroidPermissionLevel.statusNote(state: PermissionGrantState): Int {
    val capabilities = state.capabilities(this)
    return when {
        this == AndroidPermissionLevel.STANDARD -> R.string.permission_grant_standard_active
        capabilities.canUseRoot -> R.string.permission_grant_root_active
        (state.refreshFailed || (this == AndroidPermissionLevel.ROOT && state.rootCheckFailed)) ->
            R.string.permission_grant_read_failed
        state.device == null || (this == AndroidPermissionLevel.ROOT && state.root == null) ->
            R.string.permission_grant_checking
        capabilities.canUseShizuku && capabilities.canUseAccessibility -> R.string.permission_grant_admin_both_active
        capabilities.canUseShizuku -> R.string.shizuku_demo_shizuku_permission_granted
        capabilities.canUseAccessibility -> R.string.permission_grant_accessibility_active
        else -> R.string.permission_grant_standard_active
    }
}

@Composable
internal fun PermissionServicesSection(
    mode: AndroidPermissionLevel,
    state: PermissionGrantState,
    onService: (PermissionService) -> Unit,
) {
    val services = visiblePermissionServices(mode)
    val badges = services.map { it.badge(state) }
    val pending = badges.count { it.tone == BadgeTone.PENDING }
    val summary = when {
        mode == AndroidPermissionLevel.STANDARD -> stringResource(R.string.permission_grant_services_unused)
        badges.any { it == CheckingPermissionBadge } -> stringResource(R.string.permission_grant_checking)
        badges.any { it == UnavailablePermissionBadge } -> stringResource(R.string.permission_grant_unknown)
        pending > 0 -> stringResource(R.string.permission_grant_services_pending, pending)
        else -> stringResource(R.string.permission_grant_services_ready)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PermissionSectionHeading(stringResource(R.string.permission_grant_services), summary)
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            services.forEach { service ->
                PermissionServiceCard(
                    service = service,
                    state = state,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = { onService(service) },
                )
            }
        }
    }
}

@Composable
private fun PermissionServiceCard(
    service: PermissionService,
    state: PermissionGrantState,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = PanelShape,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PermissionServiceIcon(service)
                PermissionChevron()
            }
            Text(
                stringResource(service.title()),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            PermissionStatusBadge(service.badge(state))
            if (service.availableUpdate(state) != null) {
                Text(
                    stringResource(R.string.permission_grant_update_available),
                    color = colors.primary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
internal fun PermissionAbilitiesPanel(
    capabilities: PermissionCapabilities,
    state: PermissionGrantState,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAbility: (PermissionAbility) -> Unit,
) {
    val abilities = PermissionAbility.entries
    val standard = abilities.filterNot(PermissionAbility::needsEnhancedMode)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PermissionSectionHeading(
            stringResource(R.string.permission_grant_abilities),
            stringResource(R.string.permission_grant_ability_count, state.readyAbilityCount(capabilities), abilities.size),
        )
        PermissionPanel {
            abilities.filter(PermissionAbility::needsEnhancedMode).forEach { ability ->
                PermissionAbilityRow(ability, capabilities, state, onClick = { onAbility(ability) })
                PermissionDivider()
            }
            PermissionDisclosure(R.string.permission_grant_standard_abilities, standard.size, expanded, onToggle)
            if (expanded) {
                standard.forEach { ability ->
                    PermissionDivider()
                    PermissionAbilityRow(ability, capabilities, state, onClick = { onAbility(ability) })
                }
            }
        }
    }
}

@Composable
internal fun PermissionBasicsPanel(
    state: PermissionGrantState,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPermission: (BasicPermission) -> Unit,
) {
    PermissionPanel {
        PermissionDisclosure(R.string.permission_grant_basics, BasicPermission.entries.size, expanded, onToggle) {
            PermissionImageVector(BasicPermissionsIcon)
        }
        if (expanded) {
            BasicPermission.entries.forEach { permission ->
                PermissionDivider()
                PermissionRow(stringResource(permission.title()), permission.badge(state), { onPermission(permission) }) {
                    PermissionImageVector(permission.icon())
                }
            }
        }
    }
}

@Composable
private fun PermissionAbilityRow(
    ability: PermissionAbility,
    capabilities: PermissionCapabilities,
    state: PermissionGrantState,
    onClick: () -> Unit,
) {
    PermissionRow(ability.title(), ability.badge(capabilities, state), onClick) {
        PermissionImageVector(ability.icon())
    }
}

@Composable
private fun PermissionSectionHeading(title: String, summary: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f).semantics { heading() },
            color = colors.onBackground,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            summary,
            modifier = Modifier.widthIn(max = 160.dp),
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun PermissionPanel(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = PanelShape,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column { content() }
    }
}

@Composable
private fun PermissionDisclosure(
    @StringRes title: Int,
    count: Int,
    expanded: Boolean,
    onClick: () -> Unit,
    icon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.invoke()
        Text(
            stringResource(title),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            stringResource(R.string.permission_grant_item_count, count),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
        )
        Icon(
            Icons.Default.ExpandMore,
            contentDescription = stringResource(if (expanded) R.string.wizard_collapse else R.string.wizard_expand),
            modifier = Modifier.size(20.dp).rotate(if (expanded) 180f else 0f),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PermissionRow(title: String, badge: PermissionBadge, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        PermissionStatusBadge(badge, modifier = Modifier.weight(0.6f, fill = false))
        PermissionChevron()
    }
}

@Composable
internal fun PermissionStatusBadge(badge: PermissionBadge, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val (background, foreground) = when (badge.tone) {
        BadgeTone.READY -> if (dark) Color(0xFF203C31) to Color(0xFFB2E2C7) else Color(0xFFE9F3EB) to Color(0xFF1E6549)
        BadgeTone.PENDING -> if (dark) Color(0xFF43351E) to Color(0xFFF3D29C) else Color(0xFFF7EEDB) to Color(0xFF835109)
        BadgeTone.SELECTED -> colors.primaryContainer to colors.onPrimaryContainer
        BadgeTone.NEUTRAL -> colors.surfaceContainerHigh to colors.onSurfaceVariant
    }
    Surface(modifier = modifier, shape = CircleShape, color = background, contentColor = foreground) {
        Text(
            stringResource(badge.label),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun PermissionDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun PermissionChevron() {
    Icon(
        Icons.Default.ChevronRight,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
