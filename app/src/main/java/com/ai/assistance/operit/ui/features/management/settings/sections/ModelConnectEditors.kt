package com.ai.assistance.operit.ui.features.management.settings.sections

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.model.ModelFetchErrorHelper
import com.ai.assistance.operit.api.chat.transport.EndpointCompleter
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelOption
import com.ai.assistance.operit.data.config.model.applySavedModelOrder
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.ui.common.icons.rememberProviderLogoPainter
import com.ai.assistance.operit.ui.common.input.bringIntoViewOnImeFocus
import com.ai.assistance.operit.ui.features.management.settings.model.ModelLinkSwitch
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.coroutines.coroutineContext

internal fun resolvedModelEndpoint(endpoint: String, provider: ApiProviderType?): String =
    if (provider == null || endpoint.isBlank()) endpoint else EndpointCompleter.completeEndpoint(endpoint, provider)

internal fun editableModelEndpoint(text: String, autoComplete: Boolean): String =
    text.trim().removeSuffix("#").let { url -> if (autoComplete || url.isBlank()) url else "$url#" }

internal fun isValidModelEndpoint(value: String): Boolean {
    val url = value.trim().removeSuffix("#")
    return url.none(Char::isWhitespace) && url.toHttpUrlOrNull() != null
}

@Composable
internal fun ModelEndpointEditor(
    endpoint: String,
    provider: ApiProviderType?,
    presets: List<Pair<String, String>>,
    fixedNote: String?,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
) {
    var draft by remember(endpoint) { mutableStateOf(endpoint.removeSuffix("#")) }
    var autoComplete by remember(endpoint) { mutableStateOf(!endpoint.endsWith("#")) }
    val isBuiltIn = provider != null
    val effectiveEndpoint = if (isBuiltIn) editableModelEndpoint(draft, autoComplete) else draft.trim()
    val valid = isValidModelEndpoint(effectiveEndpoint)
    ModelWorkspaceDialog(title = stringResource(R.string.model_link_endpoint), onDismiss = onDismiss) {
        if (fixedNote == null) {
            OutlinedTextField(
                value = draft,
                onValueChange = { value ->
                    draft = value
                    if (isBuiltIn && value.endsWith("#")) autoComplete = false
                },
                label = { Text(stringResource(R.string.model_link_endpoint_address)) },
                placeholder = { Text("https://…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().bringIntoViewOnImeFocus(),
                shape = RoundedCornerShape(8.dp),
                isError = draft.isNotBlank() && !valid,
            )
            presets.forEach { (url, label) ->
                TextButton(onClick = {
                    draft = url.removeSuffix("#")
                    autoComplete = !url.endsWith("#")
                }) {
                    Text(if (label == url) url else "$label · $url", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (isBuiltIn) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(value = autoComplete, role = Role.Switch, onValueChange = { autoComplete = it }),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Link, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.model_link_endpoint_autocomplete), Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium)
                    ModelLinkSwitch(autoComplete)
                }
                Text(stringResource(R.string.model_link_endpoint_autocomplete_note),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Text(fixedNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.model_link_endpoint_preview), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = when {
                        effectiveEndpoint.isBlank() -> stringResource(R.string.not_set)
                        !valid && fixedNote == null -> stringResource(R.string.model_link_endpoint_invalid)
                        else -> resolvedModelEndpoint(effectiveEndpoint, provider)
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = if (!valid && effectiveEndpoint.isNotBlank() && fixedNote == null) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (fixedNote == null) {
            ModelConnectActions(stringResource(R.string.done), onDismiss, { onApply(effectiveEndpoint) }, enabled = valid)
        } else {
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.close)) }
        }
    }
}

@Composable
internal fun ModelConnectActions(
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    enabled: Boolean = true,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val shape = RoundedCornerShape(10.dp)
        OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(2f), shape = shape) {
            Text(stringResource(R.string.cancel))
        }
        Button(onClick = onConfirm, modifier = Modifier.weight(3f), shape = shape, enabled = enabled) {
            Text(confirmLabel)
        }
    }
}

@Composable
internal fun ModelConnectSearchField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    onSubmit: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
        trailingIcon = if (value.isEmpty()) null else {
            { IconButton(onClick = { onChange("") }) { Icon(Icons.Default.Clear, stringResource(R.string.clear)) } }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = if (onSubmit != null) ImeAction.Done else ImeAction.Search),
        keyboardActions = if (onSubmit == null) KeyboardActions.Default else KeyboardActions(onDone = { onSubmit() }),
        shape = RoundedCornerShape(9.dp),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = colors.outlineVariant,
            unfocusedContainerColor = colors.surfaceContainerHigh,
            focusedContainerColor = colors.surfaceContainerHigh,
        ),
        modifier = Modifier.fillMaxWidth().bringIntoViewOnImeFocus(),
    )
}

/** 接收多个逗号分隔的名称，仅将新增项加入草稿目录。 */
internal fun manualModelNames(input: String, existing: Set<String>): List<String> =
    getModelList(input).distinct().filterNot(existing::contains)

internal fun modelRemovalUsage(
    original: List<String>,
    selected: Set<String>,
    usage: Map<String, List<String>>,
): List<Pair<String, List<String>>> = original.filterNot(selected::contains).mapNotNull { model ->
    usage[model]?.takeIf(List<String>::isNotEmpty)?.let { model to it }
}

@Composable
internal fun ModelListEditor(
    providerId: String,
    initialModels: List<String>,
    initialOrder: List<String>,
    manualAllowed: Boolean,
    modelUsage: Map<String, List<String>>,
    fetchBlocked: String?,
    onFetch: suspend () -> Result<List<ModelOption>>,
    onDismiss: () -> Unit,
    onApply: (List<String>, List<String>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(initialModels.toSet()) }
    var manuallyAdded by remember { mutableStateOf<List<String>>(emptyList()) }
    var order by remember { mutableStateOf(initialOrder) }
    var fetched by remember { mutableStateOf<List<ModelOption>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var requested by remember { mutableStateOf(false) }
    var confirmRemoval by remember { mutableStateOf<List<Pair<String, List<String>>>?>(null) }
    // 打开窗口和凭据状态变化均不触发请求，只有明确点击刷新才加载目录。
    fun refresh() {
        if (loading) return
        if (fetchBlocked != null) {
            error = fetchBlocked
            return
        }
        requested = true
        loading = true
        error = null
        scope.launch {
            try {
                val result = onFetch()
                coroutineContext.ensureActive()
                fetched = result.getOrThrow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = ModelFetchErrorHelper.formatError(context, e)
            } finally {
                loading = false
            }
        }
    }
    val options = remember(initialModels, manuallyAdded, fetched, order) {
        val byId = (fetched + (initialModels + manuallyAdded).map { ModelOption(id = it, name = it) })
            .distinctBy(ModelOption::id).associateBy(ModelOption::id)
        applySavedModelOrder(byId.keys.toList(), order).map(byId::getValue)
    }
    val optionsIds = options.map(ModelOption::id)
    val visible = remember(options, query) {
        val term = query.trim()
        options.filter { it.id.contains(term, ignoreCase = true) || it.name.contains(term, ignoreCase = true) }
    }
    val newIds = if (manualAllowed) manualModelNames(query, optionsIds.toSet()) else emptyList()
    fun addManual() {
        manuallyAdded = manuallyAdded + newIds
        selected = selected + newIds
        query = ""
    }
    fun applySelection() {
        onApply(optionsIds.filter(selected::contains), (optionsIds + order).distinct())
    }
    val affected = confirmRemoval
    if (affected != null) {
        ModelWorkspaceDialog(title = stringResource(R.string.model_link_remove_assigned), onDismiss = { confirmRemoval = null }) {
            Text(stringResource(R.string.model_link_remove_assigned_note), style = MaterialTheme.typography.bodyMedium)
            affected.forEach { (name, usage) ->
                Text("$name · ${usage.joinToString()}", style = MaterialTheme.typography.bodySmall)
            }
            ModelConnectActions(
                stringResource(R.string.model_link_confirm_removal), { confirmRemoval = null }, ::applySelection,
            )
        }
        return
    }
    ModelWorkspaceDialog(title = stringResource(R.string.model_link_edit_models), onDismiss = onDismiss, scrollable = false) {
        val allSelected = visible.isNotEmpty() && visible.all { it.id in selected }
        ModelConnectSearchField(
            value = query,
            onChange = { query = it },
            placeholder = stringResource(if (manualAllowed) R.string.model_link_model_query else R.string.search_models),
            onSubmit = if (newIds.isNotEmpty()) ::addManual else null,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.model_link_model_selected, selected.size, options.size), Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(enabled = visible.isNotEmpty(), onClick = {
                val visibleIds = visible.map(ModelOption::id).toSet()
                selected = if (allSelected) selected - visibleIds else selected + visibleIds
            }) {
                Text(stringResource(if (allSelected) R.string.model_link_deselect_all else R.string.model_link_select_all))
            }
            IconButton(onClick = ::refresh, enabled = !loading) {
                if (loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Refresh, stringResource(R.string.refresh_models_list), Modifier.size(18.dp))
            }
        }
        error?.let { message ->
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        val listState = rememberLazyListState()
        val reorderState = rememberReorderableLazyListState(listState) { from, to ->
            if (query.isBlank() && from.index in optionsIds.indices && to.index in optionsIds.indices) {
                val reordered = optionsIds.toMutableList().apply { add(to.index, removeAt(from.index)) }
                order = (reordered + order).distinct()
            }
        }
        LaunchedEffect(query) {
            if (visible.isNotEmpty() || newIds.isNotEmpty()) listState.scrollToItem(0)
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (newIds.isNotEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClick = ::addManual).padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Add, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.model_link_add_models), color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (visible.isEmpty() && newIds.isEmpty() && !loading && error == null) {
                item {
                    val hint = when {
                        query.isNotBlank() -> R.string.model_link_no_matching_models
                        !requested -> R.string.model_link_refresh_hint
                        else -> R.string.no_models_found
                    }
                    Text(stringResource(hint),
                        modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            items(visible, key = ModelOption::id) { option ->
                ReorderableItem(state = reorderState, key = option.id) { dragging ->
                    val checked = option.id in selected
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = if (checked || dragging) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(checked, role = Role.Checkbox) { value ->
                                    selected = if (value) selected + option.id else selected - option.id
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val logo = rememberProviderLogoPainter(providerId, 18.dp)
                            if (logo != null) Image(logo, null, Modifier.size(18.dp))
                            else Icon(Icons.Default.Api, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Column(Modifier.weight(1f)) {
                                Text(option.id, style = MaterialTheme.typography.bodyMedium)
                                if (option.name != option.id) {
                                    Text(option.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (query.isBlank()) {
                                Icon(Icons.Default.DragHandle, stringResource(R.string.model_link_reorder_model),
                                    Modifier.size(32.dp).longPressDraggableHandle().padding(7.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Checkbox(checked = checked, onCheckedChange = null)
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        Text(stringResource(if (manualAllowed) R.string.model_link_models_help else R.string.model_link_local_models_help),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ModelConnectActions(
            confirmLabel = stringResource(R.string.model_link_done_models, selected.size),
            onDismiss = onDismiss,
            onConfirm = {
                val removals = modelRemovalUsage(initialModels, selected, modelUsage)
                if (removals.isEmpty()) applySelection() else confirmRemoval = removals
            },
            enabled = selected.isNotEmpty(),
        )
    }
}
