package com.ai.assistance.operit.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 模型配置仅持有随机引用。这个文件不参与配置导出或系统迁移，不允许明文写入。 */
internal object ToolPkgAccountStore {
    private var encrypted: SharedPreferences? = null

    @Synchronized
    private fun store(context: Context): SharedPreferences {
        encrypted?.let { return it }
        val app = context.applicationContext
        return EncryptedSharedPreferences.create(
            app, "toolpkg_provider_accounts",
            MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        ).also { encrypted = it }
    }

    private fun key(profile: String, ref: String) = "${profile.length}:$profile:$ref"

    suspend fun read(context: Context, profile: String, ref: String): JSONObject? = withContext(Dispatchers.IO) {
        store(context).getString(key(profile, ref), null)?.let { JSONObject(it) }
    }

    suspend fun write(context: Context, profile: String, ref: String, grant: JSONObject) = withContext(Dispatchers.IO) {
        check(store(context).edit().putString(key(profile, ref), grant.toString()).commit())
    }

    suspend fun remove(context: Context, profile: String, ref: String) = withContext(Dispatchers.IO) {
        check(store(context).edit().remove(key(profile, ref)).commit())
    }
}
