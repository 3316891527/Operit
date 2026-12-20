package com.ai.assistance.operit.ui.features.extensions.packages.dialogs

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.packTool.install.PackageTemplateKind
import com.ai.assistance.operit.ui.features.extensions.packages.management.*

@Composable
fun PackageAddActionDialog(
    isPluginTab: Boolean,
    onImport: () -> Unit,
    onImportBuiltIn: () -> Unit,
    onCreateTemplate: (PackageTemplateKind) -> Unit,
    onQuickCreate: () -> Unit,
    onDismiss: () -> Unit,
) {
    HubDialog(stringResource(if (isPluginTab) R.string.package_add_dialog_title_plugin else R.string.package_add_dialog_title_package), onDismiss) {
        HubChoice(stringResource(if (isPluginTab) R.string.package_add_import_existing_plugin else R.string.package_add_import_existing_package),
            Icons.Default.FileOpen, detail = stringResource(if (isPluginTab) R.string.package_add_import_existing_plugin_hint
                else R.string.package_add_import_existing_package_hint), onClick = onImport)
        HubChoice(stringResource(R.string.builtin_resource_import), hubIcon("archive"),
            detail = stringResource(R.string.builtin_resource_import_hint), onClick = onImportBuiltIn)
        HubDivider(Modifier.padding(8.dp))
        HubChoice(stringResource(if (isPluginTab) R.string.package_add_create_js_plugin else R.string.package_add_create_js_package),
            hubIcon("code-xml"), detail = stringResource(if (isPluginTab) R.string.package_add_create_js_plugin_hint
                else R.string.package_add_create_js_package_hint)) {
            onCreateTemplate(if (isPluginTab) PackageTemplateKind.PLUGIN_JS else PackageTemplateKind.SANDBOX_JS)
        }
        if (isPluginTab) {
            HubChoice(stringResource(R.string.package_add_create_ts_plugin), Icons.Default.DataObject,
                detail = stringResource(R.string.package_add_create_ts_plugin_hint)) { onCreateTemplate(PackageTemplateKind.PLUGIN_TS) }
        } else {
            HubChoice(stringResource(R.string.quick_plugin_creator_title), hubIcon("sparkles"),
                detail = stringResource(R.string.quick_plugin_creator_desc), onClick = onQuickCreate)
        }
    }
}
