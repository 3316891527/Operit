package com.ai.assistance.operit.ui.features.management.settings.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AssignmentInd
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CharacterCardManagementCard(
    totalCharacterCardCount: Int,
    operationState: CharacterCardOperation,
    operationMessage: String,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    val characterCardsTitle = stringResource(R.string.backup_character_cards_title)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ImportExportRow(
            title = characterCardsTitle, subtitle = stringResource(R.string.bw_cards, totalCharacterCardCount), icon = Icons.Default.AssignmentInd,
            onExport = onExport, onImport = onImport,
            enabled = operationState != CharacterCardOperation.EXPORTING && operationState != CharacterCardOperation.IMPORTING,
        )
        AnimatedVisibility(visible = operationState != CharacterCardOperation.IDLE) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (operationState) {
                        CharacterCardOperation.EXPORTING ->
                            OperationProgressView(
                                message = stringResource(R.string.backup_exporting, characterCardsTitle)
                            )

                        CharacterCardOperation.IMPORTING ->
                            OperationProgressView(
                                message = stringResource(R.string.backup_importing, characterCardsTitle)
                            )

                        CharacterCardOperation.FAILED -> OperationResultCard(
                            title = stringResource(R.string.backup_operation_failed),
                            message = operationMessage,
                            icon = Icons.Default.Info,
                            isError = true
                        )

                        else -> {}
                    }
                }
            }
    }
}

@Stable
internal class ChatTransferState {
    var operation by mutableStateOf(ChatHistoryOperation.IDLE)
    var message by mutableStateOf("")
    var longText by mutableStateOf(false)
    var progress by mutableStateOf(0f)
    var processed by mutableStateOf(0L)
    var total by mutableStateOf(0L)
    val busy: Boolean get() = operation == ChatHistoryOperation.EXPORTING || operation == ChatHistoryOperation.IMPORTING
}

@Composable
internal fun ChatTransferStatus(state: ChatTransferState) {
    val title = stringResource(R.string.backup_chat_history)
    when (state.operation) {
        ChatHistoryOperation.EXPORTING -> if (state.longText) {
            TextExportProgressView(state.progress, state.processed, state.total)
        } else OperationProgressView(stringResource(R.string.backup_exporting, title))
        ChatHistoryOperation.IMPORTING -> OperationProgressView(stringResource(R.string.backup_importing, title))
        ChatHistoryOperation.DELETING -> OperationProgressView(stringResource(R.string.backup_deleting))
        ChatHistoryOperation.DELETED -> OperationResultCard(stringResource(R.string.backup_delete_success), state.message, Icons.Default.Delete)
        ChatHistoryOperation.FAILED -> OperationResultCard(stringResource(R.string.backup_operation_failed), state.message, Icons.Default.Info, isError = true)
        ChatHistoryOperation.IDLE -> Unit
    }
}

@Composable
internal fun ChatTransferRow(totalChatCount: Int, state: ChatTransferState, onExport: () -> Unit, onImport: () -> Unit) {
    ImportExportRow(
        title = stringResource(R.string.backup_chat_history),
        subtitle = stringResource(R.string.bw_chats, totalChatCount),
        icon = Icons.Default.ChatBubbleOutline,
        onExport = onExport, onImport = onImport, enabled = !state.busy,
    )
    ChatTransferStatus(state)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryManagementCard(
    totalMemoryCount: Int,
    totalLinkCount: Int,
    operationState: MemoryOperation,
    operationMessage: String,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    val memoryTitle = stringResource(R.string.backup_memory_library)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ImportExportRow(
            title = memoryTitle, subtitle = stringResource(R.string.bw_memories, totalMemoryCount, totalLinkCount), icon = Icons.Default.Psychology,
            onExport = onExport, onImport = onImport,
            enabled = operationState != MemoryOperation.EXPORTING && operationState != MemoryOperation.IMPORTING,
        )
        AnimatedVisibility(visible = operationState != MemoryOperation.IDLE) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (operationState) {
                        MemoryOperation.EXPORTING ->
                            OperationProgressView(message = stringResource(R.string.backup_exporting, memoryTitle))

                        MemoryOperation.IMPORTING ->
                            OperationProgressView(message = stringResource(R.string.backup_importing, memoryTitle))

                        MemoryOperation.FAILED -> OperationResultCard(
                            title = stringResource(R.string.backup_operation_failed),
                            message = operationMessage,
                            icon = Icons.Default.Info,
                            isError = true
                        )

                        else -> {}
                    }
                }
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelConfigManagementCard(
    totalConfigCount: Int,
    operationState: ModelConfigOperation,
    operationMessage: String,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    val modelConfigTitle = stringResource(R.string.backup_model_config)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ImportExportRow(
            title = modelConfigTitle, subtitle = stringResource(R.string.bw_configs, totalConfigCount), icon = Icons.Default.Inventory2,
            onExport = onExport, onImport = onImport,
            enabled = operationState != ModelConfigOperation.EXPORTING && operationState != ModelConfigOperation.IMPORTING,
        )
        AnimatedVisibility(visible = operationState != ModelConfigOperation.IDLE) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (operationState) {
                        ModelConfigOperation.EXPORTING ->
                            OperationProgressView(message = stringResource(R.string.backup_exporting, modelConfigTitle))

                        ModelConfigOperation.IMPORTING ->
                            OperationProgressView(message = stringResource(R.string.backup_importing, modelConfigTitle))

                        ModelConfigOperation.FAILED -> OperationResultCard(
                            title = stringResource(R.string.backup_operation_failed),
                            message = operationMessage,
                            icon = Icons.Default.Info,
                            isError = true
                        )

                        else -> {}
                    }
                }
            }
    }
}

@Composable
fun OperationResultCard(
    title: String,
    message: String,
    icon: ImageVector,
    isError: Boolean = false
) {
    val containerColor = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val contentColor = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor.copy(alpha = 0.2f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.padding(end = 16.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = contentColor,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
fun OperationProgressView(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun TextExportProgressView(
    progress: Float,
    processedCharacters: Long,
    totalCharacters: Long,
) {
    val percentage = (progress.coerceIn(0f, 1f) * 100).roundToInt()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(
                R.string.backup_text_export_progress,
                percentage,
                processedCharacters,
                totalCharacters,
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
fun FaqCard() {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.backup_faq_title),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.backup_faq_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            androidx.compose.material3.HorizontalDivider()
            FaqItem(
                question = stringResource(R.string.backup_faq_why),
                answer = stringResource(R.string.backup_faq_why_answer)
            )
            FaqItem(
                question = stringResource(R.string.backup_faq_where),
                answer = stringResource(R.string.backup_faq_where_answer)
            )
            FaqItem(
                question = stringResource(R.string.backup_faq_duplicate),
                answer = stringResource(R.string.backup_faq_duplicate_answer)
            )
        }
    }
}

@Composable
fun FaqItem(question: String, answer: String) {
    Column(modifier = Modifier.padding(top = 16.dp)) {
        Text(
            text = question,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(bottom = 4.dp)
        )
        Text(
            text = answer,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
internal fun ImportExportRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onExport: () -> Unit,
    onImport: () -> Unit,
    enabled: Boolean = true,
) {
    val config = LocalConfiguration.current
    val stacked = config.screenWidthDp < 390 || config.fontScale > 1.12f || subtitle.length > 15
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 7.dp)) {
            Text(title, fontSize = 15.sp)
            if (stacked) Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!stacked) Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = onExport, enabled = enabled, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Upload, "$title · ${stringResource(R.string.backup_export)}", Modifier.size(19.dp))
        }
        IconButton(onClick = onImport, enabled = enabled, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Download, "$title · ${stringResource(R.string.backup_import)}", Modifier.size(19.dp))
        }
    }
}
