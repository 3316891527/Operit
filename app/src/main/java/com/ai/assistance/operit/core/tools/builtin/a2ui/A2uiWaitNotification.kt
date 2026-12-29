package com.ai.assistance.operit.core.tools.builtin.a2ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.chat.a2ui.runtime.CardWaitReminder
import com.ai.assistance.operit.core.navigation.AppEntry
import com.ai.assistance.operit.util.logging.AppLogger
import java.util.UUID

/** 独立通知标识和点击动作，避免同一会话的并行表单撤掉彼此的提醒。 */
internal class A2uiWaitNotification(private val context: Context) : CardWaitReminder {
    override fun show(chat: String, remainingMillis: Long): (() -> Unit)? {
        try {
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED) return null
            val manager = context.getSystemService(NotificationManager::class.java) ?: return null
            if (!manager.areNotificationsEnabled()) return null
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, context.getString(R.string.a2ui_wait_channel), NotificationManager.IMPORTANCE_DEFAULT,
            ))
            val tag = "a2ui.wait.${UUID.randomUUID()}"
            val intent = AppEntry.intent(context).apply {
                action = tag
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(AppEntry.EXTRA_OPEN_CHAT_ID, chat)
            }
            val target = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
            val notice = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(context.getString(R.string.a2ui_wait_channel))
                .setContentText(context.getString(R.string.a2ui_wait_message))
                .setContentIntent(target)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setTimeoutAfter(remainingMillis)
                .setAutoCancel(true)
                .build()
            manager.notify(tag, 1, notice)
            return {
                try {
                    manager.cancel(tag, 1)
                } catch (failure: RuntimeException) {
                    AppLogger.e(CHANNEL, "撤销表单提醒失败", failure)
                }
            }
        } catch (failure: RuntimeException) {
            // 系统拒绝通知不应中止已经发布的表单。
            AppLogger.e(CHANNEL, "无法发送表单提醒", failure)
            return null
        }
    }

    private companion object {
        const val CHANNEL = "a2ui_waiting_forms"
    }
}
