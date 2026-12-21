package com.ai.assistance.operit.ui.features.extensions.packages.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.GitHubUser
import com.ai.assistance.operit.ui.features.extensions.packages.management.HubDivider
import com.ai.assistance.operit.ui.features.extensions.packages.management.hubIcon
import com.ai.assistance.operit.ui.features.extensions.packages.market.CreatorStatus
import com.ai.assistance.operit.ui.features.extensions.packages.market.CreatorType
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketNotificationBadge
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

/** 整个工作区使用不透明的主题表面，避免自定义壁纸降低标题和进度文字的对比度。 */
@Composable
internal fun CreatorPanel(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(17.dp),
        color = colors.surfaceContainer.copy(alpha = 1f), contentColor = colors.onSurface,
        border = BorderStroke(0.6.dp, colors.outlineVariant.copy(alpha = 0.55f)),
    ) { Column(Modifier.fillMaxWidth(), content = content) }
}

/** 蓝色专用于已连接、已发布这两个确定状态，不跟随用户选择的强调色。 */
@Composable
internal fun CreatorBlueBadge(label: String, modifier: Modifier = Modifier, checked: Boolean = false) {
    val dark = MaterialTheme.colorScheme.surfaceContainer.luminance() < 0.45f
    Surface(
        modifier = modifier, shape = RoundedCornerShape(8.dp),
        color = if (dark) Color(0xFF193654) else Color(0xFFE1EFFF),
        contentColor = if (dark) Color(0xFF9ACBFF) else Color(0xFF175A9B),
    ) {
        Row(Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (checked) Icon(hubIcon("circle-check"), null, Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = LocalContentColor.current,
                fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun CreatorAvatar(user: GitHubUser, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(52.dp).clickable(role = Role.Button, onClick = onClick)) {
        Box(Modifier.fillMaxSize().border(1.5.dp, colors.primary, CircleShape).padding(3.dp).clip(CircleShape)) {
            if (user.avatarUrl.isNotBlank()) {
                Image(rememberAsyncImagePainter(user.avatarUrl), stringResource(R.string.user_avatar),
                    Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Icon(hubIcon("circle-user-round"), null, Modifier.fillMaxSize(), tint = colors.primary)
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).size(19.dp)
            .background(colors.surfaceContainer, CircleShape).padding(2.dp)
            .background(Color(0xFF2176DC), CircleShape), contentAlignment = Alignment.Center) {
            Icon(hubIcon("check"), null, Modifier.size(12.dp), tint = Color.White)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreatorAccountHeader(
    user: GitHubUser?,
    counts: Map<CreatorStatus, Int>?,
    selectedStatus: CreatorStatus,
    unreadCount: Int,
    onLogin: () -> Unit,
    onOpenAccount: () -> Unit,
    onLogout: () -> Unit,
    onFilter: (CreatorStatus) -> Unit,
    onNotifications: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    CreatorPanel {
        if (user == null) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.github_account_not_logged_in), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.github_account_not_logged_in_desc), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                Button(onClick = onLogin, shape = RoundedCornerShape(10.dp)) {
                    Icon(hubIcon("github"), null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.login_github))
                }
            }
            return@CreatorPanel
        }
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            CreatorAvatar(user, onOpenAccount)
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(user.name?.takeIf { it.isNotBlank() } ?: user.login,
                        Modifier.weight(1f).clickable(role = Role.Button, onClick = onOpenAccount).padding(vertical = 9.dp),
                        style = MaterialTheme.typography.titleMedium, color = colors.onSurface,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = onOpenAccount) {
                        Icon(hubIcon("circle-user-round"), stringResource(R.string.github_account), Modifier.size(21.dp))
                    }
                    IconButton(onClick = onLogout) {
                        Icon(hubIcon("log-out"), stringResource(R.string.logout), Modifier.size(19.dp), tint = colors.onSurfaceVariant)
                    }
                }
                // 身份行独占昵称下方的宽度，长账号或大字号时允许连接标签整体换行。
                FlowRow(Modifier.fillMaxWidth().padding(end = 10.dp), horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(hubIcon("github"), null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                        Text("@${user.login}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    CreatorBlueBadge(stringResource(R.string.creator_connected), Modifier.testTag("creator-connected"))
                }
            }
        }
        HubDivider(Modifier.padding(horizontal = 15.dp))
        Row(Modifier.fillMaxWidth().padding(7.dp), verticalAlignment = Alignment.Top) {
            listOf(CreatorStatus.PUBLISHED, CreatorStatus.PENDING, CreatorStatus.CHANGES).forEach { status ->
                val count = counts?.getOrDefault(status, 0)
                val selected = selectedStatus == status
                val needsChanges = status == CreatorStatus.CHANGES && count != null && count > 0
                CreatorStatCell(stringResource(status.label), Modifier.weight(1f).semantics { this.selected = selected },
                    selected, enabled = counts != null, onClick = { onFilter(status) }) {
                    Text(count?.toString() ?: "—", style = MaterialTheme.typography.titleLarge,
                        color = if (needsChanges) colors.error else colors.onSurface,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                VerticalDivider(Modifier.padding(top = 20.dp).height(24.dp), thickness = 0.5.dp, color = colors.outlineVariant)
            }
            CreatorStatCell(stringResource(R.string.market_notifications_title),
                Modifier.weight(1f).testTag("creator-notifications"), onClick = onNotifications) {
                MarketNotificationBadge(unreadCount) {
                    Icon(hubIcon("bell"), null, Modifier.size(21.dp), tint = colors.onSurface)
                }
            }
        }
    }
}

@Composable
private fun CreatorStatCell(
    label: String, modifier: Modifier, active: Boolean = false, enabled: Boolean = true,
    onClick: () -> Unit, content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.clip(RoundedCornerShape(11.dp))
        .background(if (active) colors.surfaceContainerHighest else colors.surfaceContainer)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.heightIn(min = 28.dp), contentAlignment = Alignment.Center) { content() }
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
            color = if (active) colors.primary else colors.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun CreatorPublishSection(onArtifact: () -> Unit, onSkill: () -> Unit, onMcp: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surfaceContainer.luminance() < 0.45f
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.publish_to_market), modifier = Modifier.padding(start = 3.dp, top = 7.dp, bottom = 12.dp),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.onBackground)
        CreatorPanel {
            PublishRow(R.string.creator_artifact, R.string.creator_local, "boxes",
                colors.primaryContainer, colors.onPrimaryContainer, onArtifact)
            HubDivider(Modifier.padding(start = 66.dp, end = 15.dp))
            PublishRow(R.string.market_category_type_skill, R.string.creator_skill_repo, "sparkles",
                if (dark) Color(0xFF1D364D) else Color(0xFFE1F0FF),
                if (dark) Color(0xFF8ECDFF) else Color(0xFF2566A3), onSkill)
            HubDivider(Modifier.padding(start = 66.dp, end = 15.dp))
            PublishRow(R.string.creator_mcp, R.string.creator_mcp_repo, "waypoints",
                if (dark) Color(0xFF163C37) else Color(0xFFE0F5EF),
                if (dark) Color(0xFF8ADFC9) else Color(0xFF1D7565), onMcp)
        }
    }
}

@Composable
private fun PublishRow(title: Int, subtitle: Int, icon: String, background: Color, tint: Color, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().testTag("creator-publish-$icon").clickable(role = Role.Button, onClick = onClick).heightIn(min = 67.dp)
        .padding(horizontal = 15.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Box(Modifier.size(38.dp).background(background, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Icon(hubIcon(icon), null, Modifier.size(21.dp), tint = tint)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                color = colors.onSurface)
            Text(stringResource(subtitle), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Icon(hubIcon("chevron-right"), null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreatorPublicationFilters(
    status: CreatorStatus, type: CreatorType, counts: Map<CreatorType, Int>,
    onChooseStatus: () -> Unit, onType: (CreatorType) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.market_creator_my_publications), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.onBackground)
            TextButton(onClick = onChooseStatus, modifier = Modifier.widthIn(max = 164.dp),
                contentPadding = PaddingValues(horizontal = 4.dp)) {
                Icon(hubIcon("list-filter"), null, Modifier.size(15.dp))
                Text(stringResource(status.label), Modifier.weight(1f, fill = false).padding(horizontal = 5.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (status == CreatorStatus.ALL) colors.onSurfaceVariant else colors.primary)
                Icon(hubIcon("chevron-down"), null, Modifier.size(13.dp))
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            counts.forEach { (tab, count) ->
                val active = type == tab
                val ink = if (active) colors.onPrimary else colors.onSurfaceVariant
                Box(Modifier.heightIn(min = 44.dp).semantics { selected = active }
                    .clickable(role = Role.Button) { onType(tab) }, contentAlignment = Alignment.Center) {
                    Row(Modifier.background(if (active) colors.primary else colors.surfaceContainerHigh, CircleShape)
                        .padding(horizontal = 13.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(tab.label), color = ink, style = MaterialTheme.typography.labelMedium)
                        Text(count.toString(), color = ink, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
