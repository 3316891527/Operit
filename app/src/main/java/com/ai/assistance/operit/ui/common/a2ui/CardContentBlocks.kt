package com.ai.assistance.operit.ui.common.a2ui

import com.ai.assistance.operit.core.chat.a2ui.protocol.A2uiProtocol

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import java.net.URI

// 按钮或可点容器内的代码只是展示内容，不能另建复制或换行触点。
internal val LocalCardCodeActions = compositionLocalOf { true }

@Composable
internal fun CardCodeBlock(source: String, modifier: Modifier, onCopy: (String) -> Unit) {
    var wrap by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val actions = LocalCardCodeActions.current && LocalCardBrowse.current
    Surface(modifier, color = colors.surfaceContainerHigh, shape = CardControlShape) {
        Column {
            if (actions) Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Code, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                IconToggleButton(checked = wrap, onCheckedChange = { wrap = it }) {
                    Icon(Icons.AutoMirrored.Filled.WrapText, stringResource(R.string.workspace_browser_word_wrap),
                        Modifier.size(19.dp), tint = if (wrap) colors.primary else colors.onSurfaceVariant)
                }
                IconButton(onClick = { onCopy(source) }) {
                    Icon(Icons.Outlined.ContentCopy, stringResource(R.string.a2ui_copy), Modifier.size(18.dp),
                        tint = colors.onSurfaceVariant)
                }
            }
            val wrapped = wrap && actions
            val scroll = rememberScrollState()
            Text(source, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp, top = if (actions) 0.dp else 12.dp)
                .then(if (wrapped) Modifier else Modifier.horizontalScroll(scroll)),
                color = colors.onSurface, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall, softWrap = wrapped)
        }
    }
}

@Composable
internal fun CardResourceLink(
    title: String, description: String, url: String, isFile: Boolean, enabled: Boolean,
    modifier: Modifier, onOpen: () -> Unit,
) {
    val host = remember(url) { if (A2uiProtocol.safeUrl(url)) URI(url).host else null }
    val action = stringResource(if (isFile) R.string.a2ui_open_file else R.string.a2ui_open_link)
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), color = colors.surfaceContainerHigh, shape = CardControlShape) {
        Row(
            Modifier.then(if (host == null) Modifier else Modifier.clickable(
                enabled = enabled, onClickLabel = action, role = Role.Button, onClick = onOpen,
            )).heightIn(min = 48.dp).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (isFile) Icons.Outlined.Description else Icons.Outlined.Link, null,
                Modifier.size(22.dp), tint = colors.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (title.isNotBlank()) Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant)
                if (host != null) Text(host, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                else Text(stringResource(R.string.a2ui_bad_url), style = MaterialTheme.typography.bodySmall, color = colors.error)
            }
            if (host != null) Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        }
    }
}
