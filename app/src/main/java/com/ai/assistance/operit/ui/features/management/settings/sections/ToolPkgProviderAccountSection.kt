package com.ai.assistance.operit.ui.features.management.settings.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgAiProviderRegistration
import com.ai.assistance.operit.core.extensions.toolpkg.ai.*
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

/** 只在设置页显示声明的操作。此处不使用可保存状态，尤其不能让回调文本进入导航快照。 */
@Composable
internal fun ToolPkgProviderAccountSection(
    config: ModelConfigData,
    manager: ModelConfigManager,
    provider: ToolPkgAiProviderRegistration,
) {
    val extras = provider.extras ?: return
    val selected = extras.method(config.toolPkgAuthMethodId)
    val account = remember(config.id, config.apiEndpoint, config.toolPkgAuthMethodId, config.toolPkgGrantId, provider) { selected?.let { ToolPkgAccount(manager, config, provider, it) } }
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val locale = LocalConfiguration.current.locales[0]
    val colors = MaterialTheme.colorScheme
    var login by remember { mutableStateOf<ProviderLogin?>(null) }
    var callback by remember { mutableStateOf("") }
    var label by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf("") }
    val completed = stringResource(R.string.tp_account_checked_in)
    val alreadyDone = stringResource(R.string.tp_account_already_done)
    val notAvailable = stringResource(R.string.tp_account_unavailable)

    DisposableEffect(account) { onDispose { account?.cancel() } }
    LaunchedEffect(account) {
        if (account != null && selected?.browserLogin == true && config.toolPkgGrantId != null) {
            try {
                label = account.label()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            }
        }
    }
    fun submit(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        pending = false
        details = ""
        scope.launch {
            try {
                manager.requireKeyEditorSource(config)
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }
    fun action(checkin: Boolean) = submit {
        val service = ToolPkgJsAiProviderService(config, provider)
        val result = try { service.accountAction(checkin) } finally { service.release() }
        manager.requireKeyEditorSource(config)
        details = if (checkin) {
            when (result.opt("outcome")) {
                "claimed" -> completed
                "done" -> alreadyDone
                "ineligible", "inactive", "captcha", "own_app" -> notAvailable
                else -> error("Check-in failed")
            }
        } else describeQuota(result, notAvailable)
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (extras.authMethods.size > 1 || (selected == null && extras.authMethods.isNotEmpty())) {
            extras.authMethods.forEach { method ->
                val name = method.labels[locale.toLanguageTag()] ?: method.labels[locale.language] ?: method.label
                TextButton(enabled = !busy && method != selected, onClick = {
                    submit {
                        if (account != null) account.select(method)
                        else manager.updateToolPkgAccount(config, method.id, null)
                    }
                }) { Text(name, color = if (method == selected) colors.primary else colors.onSurface) }
            }
        }
        if (selected?.kind == "none") {
            Text(stringResource(R.string.tp_account_free), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (account != null && selected?.browserLogin == true) {
            val session = login
            val name = label
            if (session == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (name != null) {
                        val signedIn = stringResource(R.string.tp_account_signed_in)
                        Text(name.ifBlank { signedIn }, modifier = Modifier.weight(1f), color = colors.onSurface, maxLines = 2)
                    } else {
                        TextButton(enabled = !busy, onClick = {
                            submit {
                                val started = account.start()
                                uriHandler.openUri(started.url)
                                login = started
                            }
                        }) { Text(stringResource(R.string.tp_account_login)) }
                    }
                    if (config.toolPkgGrantId != null) {
                        TextButton(enabled = !busy, onClick = { submit { account.select(selected) } }) {
                            Text(stringResource(R.string.logout), color = colors.onSurface)
                        }
                    }
                }
            } else {
                session.instructions?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                session.userCode?.let { Text(it, color = colors.onSurface) }
                if (selected.kind != "device_code") {
                    OutlinedTextField(
                        value = callback, onValueChange = { if (it.length <= 16384) callback = it },
                        label = { Text(stringResource(R.string.tp_account_callback)) },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                    )
                }
                Row {
                    TextButton(enabled = !busy, onClick = {
                        submit {
                            pending = !account.complete(session, callback.takeIf { it.isNotBlank() })
                            if (!pending) { callback = ""; login = null }
                        }
                    }) { Text(stringResource(R.string.confirm)) }
                    TextButton(enabled = !busy, onClick = {
                        account.cancel(); login = null; callback = ""; pending = false; failed = false
                    }) { Text(stringResource(R.string.cancel), color = colors.onSurface) }
                }
            }
        }
        if ((extras.usage != null || extras.checkin != null) && (selected?.browserLogin != true || label != null)) {
            Row {
                if (extras.usage != null) TextButton(enabled = !busy, onClick = { action(false) }) {
                    Text(stringResource(R.string.tp_account_usage))
                }
                if (extras.checkin != null) TextButton(enabled = !busy, onClick = { action(true) }) {
                    Text(stringResource(R.string.tp_account_checkin))
                }
            }
        }
        if (failed) Text(stringResource(R.string.tp_account_error), color = colors.error)
        if (pending) Text(stringResource(R.string.tp_account_pending), color = colors.onSurfaceVariant)
        if (details.isNotBlank()) Text(details, color = colors.onSurface, style = MaterialTheme.typography.bodySmall)
    }
}

// 不直接显示插件回传的原始 JSON、异常或账号私有数据。
private fun describeQuota(result: JSONObject, unavailable: String): String {
    if (result.opt("status") == "unsupported") return unavailable
    check(result.isNull("status") || result.opt("status") == "ok")
    val lines = mutableListOf<String>()
    (result.opt("plan") as? String)?.let { lines.add(it) }
    result.optJSONObject("balance")?.let { balance ->
        (balance.opt("totalBalance") as? Number)?.let { lines.add("$it ${balance.optString("currency", "")}") }
    }
    result.optJSONArray("windows")?.let { windows ->
        for (i in 0 until minOf(12, windows.length())) {
            val window = windows.getJSONObject(i)
            val display = when {
                window.opt("display") is String -> window.getString("display")
                window.opt("usedPercent") is Number -> "${window.getDouble("usedPercent")}%"
                window.opt("used") is Number && window.opt("limit") is Number -> "${window.get("used")} / ${window.get("limit")}"
                else -> continue
            }
            lines.add("${window.optString("name", "")} $display".trim())
        }
    }
    return lines.joinToString("\n").take(1000).ifBlank { unavailable }
}
