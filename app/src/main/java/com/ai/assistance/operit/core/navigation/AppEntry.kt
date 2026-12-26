package com.ai.assistance.operit.core.navigation

import android.app.Activity
import android.content.Context
import android.content.Intent

/** 通知和小组件使用同一入口，保持已发出 Intent 的参数不变。 */
internal object AppEntry {
    const val EXTRA_OPEN_CHAT_ID = "open_chat_id"
    const val EXTRA_OPEN_ROUTE_ID = "com.ai.assistance.operit.extra.OPEN_ROUTE_ID"
    const val EXTRA_OPEN_ROUTE_ARGS_JSON = "com.ai.assistance.operit.extra.OPEN_ROUTE_ARGS_JSON"
    lateinit var activity: Class<out Activity>
    fun intent(context: Context) = Intent(context, activity)
}
