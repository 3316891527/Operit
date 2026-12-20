package com.ai.assistance.operit.ui.features.management.settings.model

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
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class WalletReading(val identity: String, val amount: WalletAmount?, val failed: Boolean,
    val time: Long = System.currentTimeMillis())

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
    config: ModelConfigData, manager: ModelConfigManager, readings: MutableMap<String, WalletReading>,
    afterSaving: (suspend () -> Unit) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val title = stringResource(R.string.mo_wallet)
    val protocol = config.selectedWallet
    val identity = remember(config) { config.walletIdentity() }
    val latestIdentity by rememberUpdatedState(identity)
    val result = readings[config.id]?.takeIf { it.identity == identity }
    var open by remember(config.id) { mutableStateOf(false) }
    var picker by remember(config.id) { mutableStateOf(false) }
    var busy by remember(identity) { mutableStateOf(false) }
    val scope = key(identity) { rememberCoroutineScope() }
    val close: () -> Unit = { picker = false; open = false }
    val status = stringResource(when {
        protocol == null -> R.string.disabled
        identity == null -> R.string.mo_no_key
        busy -> R.string.loading
        result == null -> R.string.mo_pending
        result.failed -> R.string.mo_failed
        else -> R.string.mo_no_wallet
    })
    val narrow = LocalConfiguration.current.screenWidthDp <= 375
    Row(Modifier.fillMaxWidth().clickable { afterSaving { open = true } }.heightIn(min = 45.dp).padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(if (narrow) 7.dp else 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.width(if (narrow) 69.dp else 82.dp), color = colors.onSurfaceVariant, fontSize = 13.5.sp)
        Box(Modifier.weight(1f)) {
            if (result?.amount != null) WalletBadge(result.amount) else Text(status, fontSize = 13.sp)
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
                        readings.remove(config.id)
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
                if (result?.amount != null) {
                    WalletBadge(result.amount, large = true)
                    Text(stringResource(R.string.mo_updated, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(result.time))),
                        fontSize = 12.sp, color = colors.onSurfaceVariant)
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
                            val target = manager.requireKeyEditorSource(config)
                            require(target.walletIdentity() == identity)
                            val amount = ProviderWallet.query(target)
                            if (manager.requireModelConfig(config.id).walletIdentity() == identity && latestIdentity == identity) {
                                readings[config.id] = WalletReading(identity, amount, false)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // 错误正文可能包含账户信息，不能写入日志或回显。
                            if (latestIdentity == identity) readings[config.id] = WalletReading(identity, null, true)
                        } finally {
                            busy = false
                        }
                    }
                }
            }, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(9.dp)) {
                Text(stringResource(if (busy) R.string.loading else if (result == null) R.string.mo_query else R.string.refresh))
            }
        }
    }
}
