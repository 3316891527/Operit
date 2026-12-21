package com.ai.assistance.operit.ui.features.management.settings.model

import android.text.format.DateUtils

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.ProviderWallet
import com.ai.assistance.operit.data.config.model.WalletAmount
import com.ai.assistance.operit.data.config.model.WalletProtocol
import com.ai.assistance.operit.data.config.model.selectedWallet
import com.ai.assistance.operit.data.config.model.walletIdentity
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.data.preferences.WalletReading
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch


@Composable
internal fun WalletBadge(amount: WalletAmount, large: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(if (large) 9.dp else 6.dp).background(
            if (amount.positive) Color(0xFF25B678) else Color(0xFFE34C56), CircleShape))
        Text(amount.display(), fontSize = if (large) 29.sp else 13.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface, maxLines = if (large) 3 else 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun AccountWallet(
    config: ModelConfigData, manager: ModelConfigManager, reading: WalletReading?, readFailed: Boolean,
    afterSaving: (suspend () -> Unit) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val title = stringResource(R.string.mo_wallet)
    val protocol = config.selectedWallet
    val identity = remember(config) { config.walletIdentity() }
    val latestIdentity by rememberUpdatedState(identity)
    val amount = reading?.amount
    var notice by remember(identity) { mutableStateOf<Int?>(null) }
    var open by remember(config.id) { mutableStateOf(false) }
    var picker by remember(config.id) { mutableStateOf(false) }
    var busy by remember(identity) { mutableStateOf(false) }
    val scope = key(identity) { rememberCoroutineScope() }
    val close: () -> Unit = { picker = false; open = false }
    val latestNotice = notice
    val status = stringResource(when {
        protocol == null -> R.string.disabled
        identity == null -> R.string.mo_no_key
        busy -> R.string.loading
        latestNotice != null -> latestNotice
        readFailed -> R.string.common_load_failed
        else -> R.string.mo_pending
    })
    val narrow = LocalConfiguration.current.screenWidthDp <= 375
    Row(Modifier.fillMaxWidth().clickable { afterSaving { open = true } }.heightIn(min = 45.dp).padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(if (narrow) 7.dp else 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.width(if (narrow) 69.dp else 82.dp), color = colors.onSurfaceVariant, fontSize = 13.5.sp)
        Box(Modifier.weight(1f)) {
            if (amount != null) WalletBadge(amount) else Text(status, fontSize = 13.sp, color = colors.onSurface)
        }
        Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
    if (!open) return
    if (picker) {
        ModelWorkspaceDialog(stringResource(R.string.mo_protocol), close, onBack = { picker = false }) {
            (listOf<WalletProtocol?>(null) + WalletProtocol.values().toList()).forEach { option ->
                WorkspaceOption(option?.label ?: stringResource(R.string.disabled), detail = option?.path.orEmpty(), selected = option == protocol) {
                    if (option == protocol) picker = false else afterSaving {
                        manager.saveWalletProtocol(config, option?.name.orEmpty())
                        picker = false
                    }
                }
            }
        }
        return
    }
    ModelWorkspaceDialog(title, close) {
        if (protocol != null) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 15.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (reading != null) {
                    WalletBadge(reading.amount, large = true)
                    val checkedAt = DateUtils.formatDateTime(LocalContext.current, reading.checkedAt,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME)
                    Text(stringResource(R.string.mo_updated, checkedAt), fontSize = 12.sp, color = colors.onSurfaceVariant)
                    val errorNotice = notice?.takeIf { it == R.string.mo_failed || it == R.string.save_failed }
                    if (!busy && errorNotice != null) {
                        Text(stringResource(errorNotice), fontSize = 12.sp, color = colors.error)
                    }
                } else {
                    Text(status, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                }
            }
            WorkspaceDivider()
        }
        WorkspaceLine(stringResource(R.string.mo_protocol), protocol?.label ?: stringResource(R.string.disabled)) {
            if (!busy) picker = true
        }
        if (protocol != null) {
            val host = remember(config.apiEndpoint) { android.net.Uri.parse(config.apiEndpoint.trim()).host.orEmpty() }
            Text(host + protocol.path, fontSize = 12.sp, color = colors.onSurfaceVariant)
            if (config.usesApiKeyPool && identity != null) Text(stringResource(R.string.mo_first_key),
                fontSize = 12.sp, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            if (identity != null) Button(onClick = {
                if (!busy) {
                    busy = true
                    scope.launch {
                        try {
                            val query = manager.prepareWalletQuery(config)
                            val fetched = try {
                                ProviderWallet.query(query.config)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // 响应可能包含账户信息，不记录或显示原始错误正文。
                                if (latestIdentity == identity) notice = R.string.mo_failed
                                return@launch
                            }
                            val saved = manager.saveWalletQuery(query, fetched, System.currentTimeMillis())
                            if (saved && latestIdentity == identity) {
                                notice = if (fetched == null) R.string.mo_no_wallet else null
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            if (latestIdentity == identity) notice = R.string.save_failed
                        } finally {
                            busy = false
                        }
                    }
                }
            }, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(9.dp)) {
                val action = when {
                    busy -> R.string.loading
                    reading != null || notice != null || readFailed -> R.string.refresh
                    else -> R.string.mo_query
                }
                Text(stringResource(action))
            }
        }
    }
}
