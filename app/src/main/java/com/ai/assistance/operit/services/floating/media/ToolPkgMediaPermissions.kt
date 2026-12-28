package com.ai.assistance.operit.services.floating.media

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.application.ActivityLifecycleManager
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 系统授权不代表用户同意本次插件录音，二者分开处理。 */
internal object ToolPkgMediaPermissions {
    suspend fun requestCamera(): Boolean = request(Manifest.permission.CAMERA)
    suspend fun requestMicrophone(): Boolean = request(Manifest.permission.RECORD_AUDIO)

    suspend fun confirmRecording(owner: String, consent: CompletableDeferred<Boolean>): Boolean =
        withContext(Dispatchers.Main.immediate) {
            val activity = ActivityLifecycleManager.getCurrentActivity() ?: return@withContext false
            if (activity.isFinishing || activity.isDestroyed || consent.isCompleted) return@withContext false
            val dialog = AlertDialog.Builder(activity)
                .setMessage(activity.getString(R.string.toolpkg_audio_consent, owner))
                .setPositiveButton(android.R.string.ok) { _, _ -> consent.complete(true) }
                .setNegativeButton(android.R.string.cancel) { _, _ -> consent.complete(false) }
                .setOnDismissListener { consent.complete(false) }
                .show()
            try {
                withTimeoutOrNull(30_000) { consent.await() } == true
            } finally {
                dialog.dismiss()
            }
        }

    private suspend fun request(permission: String): Boolean = withContext(Dispatchers.Main.immediate) {
        val activity = ActivityLifecycleManager.getCurrentActivity() as? ComponentActivity
            ?: return@withContext false
        if (activity.isFinishing || activity.isDestroyed) return@withContext false
        if (activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return@withContext true
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@withContext false
        val result = CompletableDeferred<Boolean>()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY) result.complete(false)
        }
        val launcher = activity.activityResultRegistry.register(
            "toolpkg-media-${UUID.randomUUID()}", ActivityResultContracts.RequestPermission()
        ) { result.complete(it) }
        try {
            activity.lifecycle.addObserver(observer)
            launcher.launch(permission)
            result.await()
        } finally {
            launcher.unregister()
            activity.lifecycle.removeObserver(observer)
        }
    }
}
