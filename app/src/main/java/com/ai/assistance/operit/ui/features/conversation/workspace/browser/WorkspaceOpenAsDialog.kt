package com.ai.assistance.operit.ui.features.conversation.workspace.browser

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.ThemeScriptAlertDialog as AlertDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

private val WorkspaceOpenAs.appearance: Pair<Int, Int?>
    get() = when (this) {
        WorkspaceOpenAs.TEXT -> R.string.workspace_as_text to R.drawable.workspace_file_document
        WorkspaceOpenAs.ARCHIVE -> R.string.workspace_as_archive to R.drawable.workspace_file_zip
        WorkspaceOpenAs.IMAGE -> R.string.workspace_as_image to R.drawable.workspace_file_image
        WorkspaceOpenAs.AUDIO -> R.string.workspace_as_audio to R.drawable.workspace_file_audio
        WorkspaceOpenAs.VIDEO -> R.string.workspace_as_video to R.drawable.workspace_file_video
        WorkspaceOpenAs.XML -> R.string.workspace_as_xml to R.drawable.workspace_file_xml
        WorkspaceOpenAs.APK -> R.string.workspace_as_apk to R.drawable.workspace_file_android
        WorkspaceOpenAs.FONT -> R.string.workspace_as_font to R.drawable.workspace_file_font
        WorkspaceOpenAs.HTML -> R.string.workspace_as_html to R.drawable.workspace_file_html
        WorkspaceOpenAs.SVG -> R.string.workspace_as_svg to null
        WorkspaceOpenAs.SQLITE -> R.string.workspace_as_sqlite to R.drawable.workspace_file_database
    }

/** 外部应用仍从长按菜单进入。网格只列出工作区已有的处理器。 */
@Composable
internal fun WorkspaceOpenAsDialog(name: String, onDismiss: () -> Unit, onChoose: (WorkspaceOpenAs) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.workspace_open_with))
                Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                for (row in WorkspaceOpenAs.entries.chunked(3)) {
                    Row(Modifier.fillMaxWidth()) {
                        for (choice in row) {
                            val (label, drawable) = choice.appearance
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                    .clickable(role = Role.Button) { onChoose(choice) }
                                    .padding(horizontal = 2.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (drawable == null) Icon(Icons.Default.Code, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                                else Image(painterResource(drawable), null, Modifier.size(36.dp))
                                Text(stringResource(label), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (row.size < 3) Spacer(Modifier.weight((3 - row.size).toFloat()))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
