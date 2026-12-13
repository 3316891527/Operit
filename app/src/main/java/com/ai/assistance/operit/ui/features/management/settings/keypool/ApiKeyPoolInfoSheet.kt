package com.ai.assistance.operit.ui.features.management.settings.keypool

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.data.stats.ApiKeyAttemptRepository
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val INFO_RECORD_LIMIT = 2000

@Composable
internal fun ApiKeyPoolInfoSheet(
    configId: String,
    keys: List<ApiKeyInfo>,
    cooldowns: Map<String, List<ApiKeyCooldownRemaining>>,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var rows by remember(configId, keys) { mutableStateOf<List<ApiKeyPoolInfoRow>?>(null) }
    var failed by remember(configId, keys) { mutableStateOf(false) }
    val nowMs = remember(configId, keys) { System.currentTimeMillis() }
    LaunchedEffect(configId, keys) {
        try {
            rows = withContext(Dispatchers.Default) {
                val records = ApiKeyAttemptRepository.getInstance(context)
                    .recentForConfig(configId, sinceMs = 0L, limit = INFO_RECORD_LIMIT)
                buildApiKeyPoolInfoRows(keys, records, nowMs)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    ModelWorkspaceDialog(
        title = stringResource(R.string.api_key_pool_info_title),
        onDismiss = onDismiss, scrollable = false, onBack = onBack,
    ) {
        KeyNote(stringResource(R.string.api_key_pool_info_subtitle))
        val entries = rows
        when {
            failed -> Text(stringResource(R.string.model_keys_stats_error), color = MaterialTheme.colorScheme.error)
            entries == null -> Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            }
            entries.isEmpty() -> KeyNote(stringResource(R.string.api_key_pool_empty_title))
            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                items(entries, key = { it.key.id }) { row ->
                    ApiKeyPoolInfoRowItem(row, nowMs, cooldowns[row.key.id].orEmpty())
                    KeyDivider()
                }
            }
        }
        OutlinedButton(onClick = onBack, shape = RoundedCornerShape(9.dp)) {
            Text(stringResource(R.string.model_keys_return_to_list))
        }
    }
}

@Composable
private fun ApiKeyPoolInfoRowItem(
    row: ApiKeyPoolInfoRow,
    nowMs: Long,
    cooldowns: List<ApiKeyCooldownRemaining>,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KeyNote(row.index.toString(), Modifier.width(24.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            KeyIdentity(row.key, cooling = cooldowns.isNotEmpty())
            KeyNote(formatInfoLine(row, nowMs))
            if (row.isRecent && cooldowns.isEmpty()) KeyNote(stringResource(R.string.api_key_pool_info_recent))
            ApiKeyCooldownLabels(cooldowns)
        }
        KeyStatus(row.key)
    }
}

@Composable
private fun formatInfoLine(row: ApiKeyPoolInfoRow, nowMs: Long): String {
    if (row.lastOccurredAtMs == null || row.lastSuccess == null) {
        return stringResource(R.string.api_key_pool_info_never)
    }
    val whenText = formatRelativeTime(row.lastOccurredAtMs, nowMs)
    val status = row.lastHttpStatus
    return when {
        row.lastSuccess -> stringResource(R.string.api_key_pool_info_line_success, whenText, row.successCount24h, row.failCount24h)
        status != null -> stringResource(R.string.api_key_pool_info_line_failure_status, whenText, status, row.successCount24h, row.failCount24h)
        else -> stringResource(R.string.api_key_pool_info_line_failure, whenText, row.successCount24h, row.failCount24h)
    }
}

@Composable
private fun formatRelativeTime(occurredAtMs: Long, nowMs: Long): String {
    val delta = (nowMs - occurredAtMs).coerceAtLeast(0L)
    val minutes = delta / 60_000L
    val days = delta / (24L * 60L * 60L * 1000L)
    return when {
        minutes < 1L -> stringResource(R.string.api_key_pool_info_just_now)
        minutes < 60L -> stringResource(R.string.api_key_pool_info_minutes_ago, minutes.toInt())
        days >= 1L -> stringResource(R.string.api_key_pool_info_days_ago, days.toInt())
        else -> {
            val zone = ZoneId.systemDefault()
            val occurred = Instant.ofEpochMilli(occurredAtMs).atZone(zone)
            val formatter = DateTimeFormatter.ofPattern(if (occurred.toLocalDate() == LocalDate.now(zone)) "HH:mm" else "MM-dd HH:mm")
            formatter.format(occurred)
        }
    }
}
