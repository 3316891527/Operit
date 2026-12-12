package com.ai.assistance.operit.data.recovery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Process
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.db.ObjectBoxManager
import com.ai.assistance.operit.terminal.TerminalManager
import com.ai.assistance.operit.util.logging.AppLogger
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 让默认进程有序释放终端会话和数据库，再把文件交给救援进程。 */
class MainProcessShutdownReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != MainProcessController.ACTION_STOP_MAIN_PROCESS) return
        // 延迟到达的关闭请求不能结束后来启动的主进程，也不能触及救援进程。
        if (intent.getIntExtra(MainProcessController.EXTRA_MAIN_PROCESS_PID, -1) != Process.myPid()) return

        if (!shutdownInProgress.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AppLogger.i(TAG, "收到数据救援的主进程关闭请求，pid=${Process.myPid()}")
                appContext.stopService(Intent(appContext, AIForegroundService::class.java))
                TerminalManager.prepareForHostShutdown()
                // 主进程退出后由系统释放仍打开的句柄，救援进程会等待退出再写入。
                runCatching { AppDatabase.closeDatabase() }
                    .onFailure { error -> AppLogger.w(TAG, "关闭 Room 失败", error) }
                runCatching { ObjectBoxManager.closeAll() }
                    .onFailure { error -> AppLogger.w(TAG, "关闭 ObjectBox 失败", error) }
            } catch (error: Exception) {
                AppLogger.e(TAG, "数据救援未能完成主进程关闭", error)
                shutdownInProgress.set(false)
                return@launch
            } finally {
                pendingResult.finish()
            }

            Process.killProcess(Process.myPid())
            exitProcess(0)
        }
    }

    companion object {
        private const val TAG = "MainProcessShutdown"
        private val shutdownInProgress = AtomicBoolean(false)
    }
}
