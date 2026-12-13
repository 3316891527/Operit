package com.ai.assistance.operit.ui.features.management.settings.model

import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton

import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R

/** 页面状态和呈现单独收纳，业务编辑器继续使用原有配置与保存流程。 */
enum class ModelWorkspaceTab { CONNECTION, PARAMETERS, SUMMARY, SUBAGENTS, FUNCTIONS, DIRECTORY }

@Composable
fun ModelWorkspaceDialog(
    title: String,
    onDismiss: () -> Unit,
    scrollable: Boolean = true,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.86f
    // 所有工作区窗口使用居中 Dialog，统一限制高度并给键盘和小屏留出空间。
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        if (onBack != null) BackHandler { onBack() }
        Surface(
            modifier = Modifier.imePadding().widthIn(max = 560.dp).fillMaxWidth(0.94f).heightIn(max = maxHeight),
            shape = RoundedCornerShape(17.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f)),
        ) {
            Column(Modifier.padding(18.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.mw_back))
                        }
                    }
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, stringResource(R.string.common_close))
                    }
                }
                Spacer(Modifier.height(8.dp))
                val bodyModifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                Column(
                    modifier = if (scrollable) bodyModifier.verticalScroll(rememberScrollState()) else bodyModifier,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
fun ModelWorkspaceChoiceDialog(
    title: String,
    value: String,
    choices: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit,
) {
    ModelWorkspaceDialog(title = title, onDismiss = onDismiss) {
        choices.forEach { (choice, label) ->
            Surface(
                modifier = Modifier.fillMaxWidth().clickable { onSelected(choice) },
                shape = RoundedCornerShape(10.dp),
                color = if (choice == value) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    if (choice == value) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/** 行菜单也统一居中，操作项继续使用现有的点击回调。 */
@Composable
fun ModelWorkspaceMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (expanded) {
        ModelWorkspaceDialog(title = stringResource(R.string.model_workspace_choose), onDismiss = onDismissRequest) {
            Column(modifier.fillMaxWidth(), content = content)
        }
    }
}
