package com.ai.assistance.operit.ui.features.extensions.packages.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.components.CustomScaffold
import com.ai.assistance.operit.ui.features.extensions.packages.management.HubDivider
import com.ai.assistance.operit.ui.features.extensions.packages.management.hubIcon
import com.ai.assistance.operit.ui.features.extensions.packages.market.CreatorPublication
import com.ai.assistance.operit.ui.features.extensions.packages.market.CreatorStatus
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketReviewState
import com.ai.assistance.operit.ui.features.extensions.packages.market.labelResId
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MarketManageScaffold(
    state: LazyListState,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    embedded: Boolean,
    content: LazyListScope.() -> Unit,
) {
    val body: @Composable (PaddingValues) -> Unit = { paddingValues ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(paddingValues),
        ) {
            LazyColumn(
                state = state, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
    if (embedded) body(PaddingValues(0.dp)) else CustomScaffold { body(it) }
}

@Composable
internal fun MarketManageItemCard(
    publication: CreatorPublication,
    description: String,
    icon: String,
    onOpen: () -> Unit,
    onReview: () -> Unit,
    onEdit: () -> Unit,
    onVersion: () -> Unit,
    onRevise: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val entry = publication.entry
    val review = publication.review
    val feedback = buildList {
        if (review.reasons.isNotEmpty()) {
            add(review.reasons.map { stringResource(it.labelResId()) }.joinToString(" · "))
        }
        entry.reviewDetail?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
    }.joinToString("\n")
    CreatorPanel {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen)
            .padding(start = 14.dp, end = 14.dp, top = 15.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(40.dp).background(colors.primaryContainer, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center) {
                Icon(hubIcon(icon), null, Modifier.size(21.dp), tint = colors.onPrimaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top) {
                    Text(entry.title, Modifier.weight(1f), color = colors.onSurface, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (publication.published) {
                        CreatorBlueBadge(stringResource(R.string.published),
                            Modifier.widthIn(max = 112.dp).testTag("creator-published"), checked = true)
                    } else {
                        Icon(hubIcon("chevron-right"), null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                    }
                }
                Text(description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(Modifier.fillMaxWidth().clickable(role = Role.Button,
            onClickLabel = stringResource(R.string.market_manage_review_dialog_title), onClick = onReview)
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)) {
            MarketManageReviewFlow(publication)
            if (feedback.isNotBlank()) {
                val attention = publication.canRevise || review.state == MarketReviewState.REJECTED
                val tint = if (attention) colors.error else colors.onSurfaceVariant
                val bg = tint.copy(alpha = 0.09f).compositeOver(colors.surfaceContainer)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().background(bg, RoundedCornerShape(10.dp)).padding(11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(hubIcon("message-square-text"), null, Modifier.size(15.dp), tint = tint)
                    Text(feedback, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = tint,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Icon(hubIcon("chevron-right"), null, Modifier.size(14.dp), tint = tint)
                }
            }
        }
        if (publication.canPublishVersion || publication.canRevise || publication.canRemove ||
            publication.status == CreatorStatus.PENDING) {
            HubDivider(Modifier.padding(horizontal = 14.dp))
            CreatorActions(publication, onEdit, onVersion, onRevise, onRemove, onReview)
        }
    }
}

/** 文本与节点共用等宽列；布局方向变化时连接线也随进度方向翻转。 */
@Composable
internal fun MarketManageReviewFlow(publication: CreatorPublication) {
    val colors = MaterialTheme.colorScheme
    val status = publication.status
    val review = publication.review.state
    val approved = review == MarketReviewState.APPROVED
    val middle = when (review) {
        MarketReviewState.APPROVED -> colors.primary
        MarketReviewState.PENDING -> colors.tertiary
        MarketReviewState.CHANGES_REQUESTED, MarketReviewState.REJECTED -> colors.error
        MarketReviewState.WITHDRAWN -> colors.onSurfaceVariant
    }
    val last = when (status) {
        CreatorStatus.PUBLISHED -> R.string.published
        CreatorStatus.SCHEDULED -> R.string.market_review_step_scheduled
        else -> R.string.market_review_step_unlisted
    }
    val label = if (publication.canRevise) R.string.market_creator_needs_changes else review.labelResId()
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(18.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val direction = if (layoutDirection == LayoutDirection.Rtl) -1 else 1
                val space = size.width / 3f
                val gap = 11.dp.toPx()
                for (i in 0..1) {
                    val start = center.x + (i - 1) * space * direction
                    val completed = if (i == 0) approved else publication.published
                    drawLine(
                        if (completed) colors.primary.copy(alpha = 0.64f) else colors.outlineVariant,
                        Offset(start + gap * direction, center.y), Offset(start + (space - gap) * direction, center.y),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = if (completed) null else PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StepMarker(true, "check", colors.primary)
                StepMarker(approved, status.icon, middle)
                StepMarker(publication.published, "circle", colors.outline)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 5.dp)) {
            listOf(R.string.market_review_step_submitted to colors.primary, label to middle,
                last to if (publication.published) colors.primary else colors.onSurfaceVariant).forEach { (res, tint) ->
                Text(stringResource(res), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                    color = tint, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun RowScope.StepMarker(complete: Boolean, icon: String, color: Color) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
        if (complete) {
            Box(Modifier.size(15.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                Icon(hubIcon("check"), null, Modifier.size(11.dp), tint = colors.onPrimary)
            }
        } else {
            Icon(hubIcon(icon), null, Modifier.size(16.dp), tint = color)
        }
    }
}

/** 移除始终单独靠末端，窄屏或长译文仅让常用操作换行，不把它们折进菜单。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreatorActions(
    publication: CreatorPublication, onEdit: () -> Unit, onVersion: () -> Unit, onRevise: () -> Unit,
    onRemove: () -> Unit, onReview: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (publication.canEdit) CreatorAction(R.string.edit, "pencil", onEdit)
            if (publication.canPublishVersion) CreatorAction(R.string.market_publish_new_version, "upload", onVersion, primary = true)
            if (publication.canRevise) CreatorAction(R.string.creator_revise, "send", onRevise, primary = true)
            if (publication.status == CreatorStatus.PENDING) CreatorAction(R.string.market_manage_review_dialog_title, "clock-3", onReview)
        }
        if (publication.canRemove) {
            CreatorAction(R.string.remove, "trash-2", onRemove, Modifier.widthIn(max = 108.dp), tint = colors.error)
        }
    }
}

@Composable
private fun CreatorAction(
    label: Int, icon: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    primary: Boolean = false, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val colors = MaterialTheme.colorScheme
    val ink = if (primary) colors.primary else tint
    val base = colors.surfaceContainer.copy(alpha = 1f)
    val fill = if (primary) colors.primary.copy(alpha = 0.13f).compositeOver(base) else base
    Surface(onClick = onClick, modifier = modifier.testTag("creator-action-$icon"), shape = RoundedCornerShape(10.dp),
        color = fill, contentColor = ink) {
        Row(Modifier.heightIn(min = 34.dp).padding(horizontal = if (primary) 10.dp else 7.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(hubIcon(icon), null, Modifier.size(15.dp))
            Text(stringResource(label), color = ink, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun MarketManageDeleteDialog(
    text: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    titleText: String = stringResource(R.string.confirm_delete),
    confirmText: String = stringResource(R.string.confirm_delete_action),
    dismissText: String = stringResource(R.string.cancel)
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titleText) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissText)
            }
        }
    )
}

@Composable
fun MarketManageErrorCard(message: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Error,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
fun MarketManageLoadingState(message: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Spacer(modifier = Modifier.height(8.dp))
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun MarketManageEmptyState(title: String) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
