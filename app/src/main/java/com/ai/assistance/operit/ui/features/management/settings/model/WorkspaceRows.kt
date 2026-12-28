package com.ai.assistance.operit.ui.features.management.settings.model

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration

@Composable
internal fun WorkspaceDivider() {
    HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .56f))
}

@Composable
internal fun WorkspaceSectionLabel(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null) {
            Text(actionLabel, (if (onAction != null) Modifier.clickable(onClick = onAction) else Modifier).padding(vertical = 12.dp),
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun WorkspaceGroupButton(name: String, onClick: () -> Unit) {
    Row(Modifier.clickable(onClick = onClick).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Icon(Icons.Outlined.Folder, null, Modifier.size(17.dp))
        Text(name, Modifier.weight(1f, fill = false), fontWeight = FontWeight.Medium, fontSize = 14.sp,
            overflow = TextOverflow.Ellipsis, maxLines = 1)
        Icon(Icons.Default.ExpandMore, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun WorkspaceProperty(
    label: String,
    value: String,
    trailingIcon: ImageVector = Icons.Default.ExpandMore,
    pluginProvider: String? = null,
    onClick: () -> Unit,
) {
    val narrow = LocalConfiguration.current.screenWidthDp <= 375
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 45.dp).padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(if (narrow) 7.dp else 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(if (narrow) 69.dp else 82.dp), color = muted, fontSize = 13.5.sp)
        if (pluginProvider != null) {
            com.ai.assistance.operit.ui.common.icons.ProviderLogo(pluginProvider, size = 18.dp)
        }
        Text(value, Modifier.weight(1f), fontWeight = FontWeight.Medium, fontSize = if (narrow) 13.sp else 14.sp)
        Icon(trailingIcon, null, Modifier.size(16.dp), tint = muted)
    }
}

@Composable
internal fun WorkspaceLine(label: String, value: String, icon: ImageVector? = null, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = muted)
        Text(label, Modifier.weight(1f), fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
        if (value.isNotBlank()) Text(value, Modifier.widthIn(max = 148.dp), color = muted, fontSize = 13.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = muted)
    }
}

@Composable
internal fun WorkspaceModelRow(
    name: String, usage: List<String>, capabilities: Int,
    branch: Boolean = false, last: Boolean = false, onClick: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val line = MaterialTheme.colorScheme.outlineVariant
    val active = usage.firstOrNull() == stringResource(R.string.mw_chat)
    // 每行自行绘制枝干，长型号、放大字体换行时仍能连续连接到下一行。
    val stem = if (branch) Modifier.drawBehind {
        val x = 14.dp.toPx()
        val y = size.height / 2
        val r = 5.dp.toPx()
        val path = Path().apply {
            moveTo(x, 0f); lineTo(x, y - r); quadraticBezierTo(x, y, x + r, y); lineTo(x + 13.dp.toPx(), y)
        }
        drawPath(path, line, style = Stroke(.8.dp.toPx()))
        if (!last) drawLine(line, Offset(x, y - r), Offset(x, size.height), .8.dp.toPx())
    }.padding(start = 41.dp) else Modifier
    Row(stem.fillMaxWidth().clickable(onClick = onClick).heightIn(min = if (branch) 42.dp else 46.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!branch) Icon(Icons.Outlined.Inventory2, null, Modifier.size(16.dp), tint = muted)
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = if (branch) 13.5.sp else 14.sp,
                fontWeight = if (branch) FontWeight.Normal else FontWeight.Medium)
            ModelCapabilityIcons(capabilities)
        }
        if (usage.isEmpty()) {
            Text(stringResource(R.string.mw_free), color = muted, fontSize = 12.sp)
        } else {
            val color = if (active) MaterialTheme.colorScheme.primary else muted
            Surface(shape = RoundedCornerShape(6.dp), color = color.copy(alpha = if (active) .14f else .065f),
                border = BorderStroke(.5.dp, color.copy(alpha = .14f))) {
                Text(usage.first() + if (usage.size > 1) "  +${usage.size - 1}" else "",
                    Modifier.widthIn(max = 124.dp).padding(horizontal = 8.dp, vertical = 3.dp), color = color,
                    fontSize = 12.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.Default.ChevronRight, null, Modifier.size(15.dp), tint = muted)
    }
}
