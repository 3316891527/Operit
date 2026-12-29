package com.ai.assistance.operit.ui.features.management.settings.sections

import androidx.compose.runtime.collectAsState
import com.ai.assistance.operit.data.config.model.getBuiltInProviderDisplayName
import com.ai.assistance.operit.data.config.model.getProviderDisplayName

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgAiProviderRegistry
import com.ai.assistance.operit.ui.common.icons.rememberProviderLogoPainter
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

internal data class ProviderSelectionOption(
    val id: String,
    val displayName: String,
    val subtitle: String = "",
)

private val providerCaption = Regex("^(.+?)[（(]([^）)]+)[）)]$")
internal fun providerShortName(displayName: String): String =
    providerCaption.matchEntire(displayName)?.groupValues?.get(1)?.trimEnd() ?: displayName

internal data class ProviderSelectionGroup(
    @StringRes val titleResId: Int,
    val providers: List<ProviderSelectionOption>,
    @StringRes val emptyMessageResId: Int? = null,
)

internal fun providerSelectionGroups(
    context: Context,
    pluginProviders: List<ProviderSelectionOption>,
): List<ProviderSelectionGroup> {
    val generic = listOf(
        ApiProviderType.OPENAI_GENERIC,
        ApiProviderType.OPENAI_RESPONSES_GENERIC,
        ApiProviderType.GEMINI_GENERIC,
        ApiProviderType.ANTHROPIC_GENERIC,
    )
    val aggregation = listOf(
        ApiProviderType.SILICONFLOW,
        ApiProviderType.OPENROUTER,
        ApiProviderType.OPENCODE,
        ApiProviderType.FOUR_ROUTER,
        ApiProviderType.NVIDIA,
        ApiProviderType.PPINFRA,
        ApiProviderType.NOVITA,
    )
    val local = listOf(
        ApiProviderType.LMSTUDIO,
        ApiProviderType.OLLAMA,
        ApiProviderType.OPENAI_LOCAL,
        ApiProviderType.MNN,
        ApiProviderType.LLAMA_CPP,
    )
    val grouped = (generic + aggregation + local).toSet()
    val dedicated = ApiProviderType.entries.filterNot(grouped::contains)

    fun options(types: List<ApiProviderType>) = types.map { type ->
        val display = getBuiltInProviderDisplayName(type, context)
        val caption = providerCaption.matchEntire(display)?.groupValues?.get(2)?.trim().orEmpty()
        ProviderSelectionOption(type.name, providerShortName(display), caption)
    }

    return listOf(
        ProviderSelectionGroup(R.string.provider_section_generic_compatible, options(generic)),
        ProviderSelectionGroup(R.string.provider_section_plugin, pluginProviders, R.string.provider_section_plugin_empty),
        ProviderSelectionGroup(R.string.provider_section_proprietary, options(dedicated)),
        ProviderSelectionGroup(R.string.provider_section_aggregation, options(aggregation)),
        ProviderSelectionGroup(R.string.provider_section_local, options(local)),
    )
}

@Composable
internal fun ApiProviderDialog(
    selectedProviderTypeId: String,
    onDismissRequest: () -> Unit,
    confirmCredentialRemoval: Boolean = false,
    onProviderSelected: (String) -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val installed by ToolPkgAiProviderRegistry.active.collectAsState()
    val groups = remember(context, configuration, installed) {
        providerSelectionGroups(
            context,
            installed.values.map { ProviderSelectionOption(it.providerId, it.localizedName(context)) },
        )
    }

    var pending by remember(selectedProviderTypeId, confirmCredentialRemoval) { mutableStateOf<String?>(null) }
    val target = pending
    ModelWorkspaceDialog(
        title = stringResource(R.string.select_api_provider_title),
        onDismiss = onDismissRequest,
        scrollable = false,
    ) {
        ApiProviderPicker(
            groups = groups,
            selectedProviderTypeId = target ?: selectedProviderTypeId,
            onProviderSelected = { id ->
                when {
                    id.equals(selectedProviderTypeId, ignoreCase = true) -> onDismissRequest()
                    confirmCredentialRemoval -> pending = id
                    else -> onProviderSelected(id)
                }
            },
            modifier = Modifier.weight(1f, fill = false),
        )
        if (target == null) {
            TextButton(onClick = onDismissRequest, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.cancel))
            }
        } else {
            // 在原选择器内确认，避免叠加弹窗；确认前不修改表单或触发自动保存。
            Text(
                stringResource(R.string.model_link_switch_service_title, providerShortName(getProviderDisplayName(target, context))),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                stringResource(R.string.model_link_switch_service_message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            ModelConnectActions(stringResource(R.string.model_link_switch_service), onDismissRequest, { onProviderSelected(target) })
        }
    }
}

@Composable
internal fun ApiProviderPicker(
    groups: List<ProviderSelectionGroup>,
    selectedProviderTypeId: String,
    onProviderSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    val query = searchQuery.trim()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val filteredGroups = remember(groups, query, configuration) {
        if (query.isEmpty()) groups else groups.mapNotNull { group ->
            val matches = group.providers.filter {
                val protocol = when (it.id) {
                    ApiProviderType.OPENAI_GENERIC.name, ApiProviderType.OPENAI.name -> "Chat Completions"
                    ApiProviderType.OPENAI_RESPONSES.name -> "OpenAI Responses"
                    else -> ""
                }
                listOf(it.displayName, it.subtitle, it.id, context.getString(group.titleResId), protocol)
                    .any { term -> term.contains(query, ignoreCase = true) }
            }
            if (matches.isEmpty()) null else group.copy(providers = matches)
        }
    }
    val gridState = rememberLazyGridState()
    LaunchedEffect(query) { gridState.scrollToItem(0) }

    Column(modifier) {
        ModelConnectSearchField(
            value = searchQuery,
            onChange = { searchQuery = it },
            placeholder = stringResource(R.string.model_link_search_providers),
        )
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            // 随字体放大减少列数，给完整的供应商名称留出换行空间。
            val effectiveWidth = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
            val columns = when {
                effectiveWidth >= 306.dp -> 3
                effectiveWidth >= 215.dp -> 2
                else -> 1
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (filteredGroups.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = stringResource(R.string.provider_search_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 16.dp),
                        )
                    }
                }
                filteredGroups.forEachIndexed { index, group ->
                    item(key = "section-${group.titleResId}", span = { GridItemSpan(maxLineSpan) }) {
                        Column {
                            if (index != 0) HorizontalDivider(
                                modifier = Modifier.padding(top = 9.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                            )
                            Text(
                                text = stringResource(group.titleResId),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp).semantics { heading() },
                            )
                        }
                    }
                    val emptyMessageResId = group.emptyMessageResId
                    if (group.providers.isEmpty() && emptyMessageResId != null) {
                        item(key = "empty-${group.titleResId}", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                text = stringResource(emptyMessageResId),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    items(group.providers, key = { "provider-${group.titleResId}-${it.id}" }) { provider ->
                        ProviderTile(
                            provider = provider,
                            selected = provider.id.equals(selectedProviderTypeId, ignoreCase = true),
                            plugin = group.titleResId == R.string.provider_section_plugin,
                            onClick = { onProviderSelected(provider.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderTile(
    provider: ProviderSelectionOption,
    selected: Boolean,
    plugin: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) colors.primaryContainer.copy(alpha = 0.55f) else Color.Transparent,
        contentColor = colors.onSurface,
        border = if (selected) BorderStroke(1.dp, colors.primary.copy(alpha = 0.28f)) else null,
    ) {
        Row(
            modifier = Modifier.heightIn(min = 57.dp).padding(horizontal = 5.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val logoSize = 20.dp
            val logo = rememberProviderLogoPainter(provider.id, logoSize)
            if (logo != null) {
                Image(logo, contentDescription = null, modifier = Modifier.size(logoSize))
            } else {
                Icon(
                    imageVector = if (plugin) Icons.Default.Extension else Icons.Default.Api,
                    contentDescription = null,
                    modifier = Modifier.size(logoSize),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(provider.displayName, style = MaterialTheme.typography.bodySmall,
                    color = if (selected) colors.primary else colors.onSurface)
                if (provider.subtitle.isNotEmpty()) {
                    Text(provider.subtitle, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}
