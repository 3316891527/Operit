package com.ai.assistance.operit.data.recovery

import android.content.Context
import java.io.File

/** 标记保存在快照范围之外，首次初始化主应用时消费。 */
internal object SnapshotRestoreStartupState {
    private const val PRESERVE_LOGS_MARKER = "preserve_logs_after_snapshot_restore"

    fun markLogPreservation(context: Context) {
        marker(context).createNewFile()
    }

    fun consumeLogPreservation(context: Context): Boolean = marker(context).delete()

    private fun marker(context: Context): File = File(context.noBackupFilesDir, PRESERVE_LOGS_MARKER)
}
