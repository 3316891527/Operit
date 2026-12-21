package com.ai.assistance.operit.ui.features.extensions.packages.market

import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import androidx.compose.foundation.layout.size
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.BadgedBox
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.api.MarketStatsApiService
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.ai.assistance.operit.util.logging.AppLogger
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private object MarketNotificationInboxProvider {
    @Volatile
    private var instance: MarketNotificationInbox? = null

    fun get(context: Context): MarketNotificationInbox = instance ?: synchronized(this) {
        instance ?: create(context.applicationContext).also { instance = it }
    }

    private fun create(context: Context): MarketNotificationInbox {
        val api = MarketStatsApiService()
        val preferences = context.getSharedPreferences("market_notification_inbox", Context.MODE_PRIVATE)
        val inbox = MarketNotificationInbox(
            fetchPage = { id, limit, offset -> api.getNotifications(id, limit, offset).getOrThrow() },
            readMark = { id ->
                preferences.getString("time_$id", null)?.let { time ->
                    MarketNotificationReadMark(
                        time = Instant.parse(time),
                        idsAtTime = preferences.getStringSet("ids_$id", emptySet()).orEmpty().toSet(),
                    )
                }
            },
            writeMark = { id, mark ->
                preferences.edit()
                    .putString("time_$id", mark.time.toString())
                    .putStringSet("ids_$id", mark.idsAtTime)
                    .apply()
            },
            onFailure = { AppLogger.w("MarketNotificationInbox", "读取市场消息失败", it) },
        )
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            GitHubAuthPreferences.getInstance(context).signedInUserIdFlow
                .distinctUntilChanged()
                .catch { error ->
                    inbox.selectAccount(null)
                    AppLogger.w("MarketNotificationInbox", "读取市场账号失败", error)
                }
                .collect(inbox::selectAccount)
        }
        return inbox
    }
}

@Composable
internal fun rememberMarketNotificationInbox(): MarketNotificationInbox {
    val context = LocalContext.current.applicationContext
    return remember(context) { MarketNotificationInboxProvider.get(context) }
}

@Composable
internal fun RefreshMarketNotificationBadge(inbox: MarketNotificationInbox, accountId: Long?) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val active = LocalIsCurrentScreen.current
    LaunchedEffect(inbox, accountId, lifecycle, active) {
        if (active && accountId != null) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (isActive) {
                    inbox.refreshUnread(accountId)
                    delay(60_000)
                }
            }
        }
    }
}

@Composable
internal fun MarketNotificationBadge(count: Int, content: @Composable () -> Unit) {
    if (count <= 0) {
        content()
        return
    }
    val description = pluralStringResource(R.plurals.market_notifications_unread_count, count, count)
    BadgedBox(
        modifier = Modifier.semantics { stateDescription = description },
        badge = {
            // 未读提示固定使用红点，不把主题主色或消息数量绘制在铃铛上。
            Box(Modifier.size(8.dp).testTag("market-unread-dot").background(Color(0xFFFF535C), CircleShape))
        },
    ) { content() }
}
