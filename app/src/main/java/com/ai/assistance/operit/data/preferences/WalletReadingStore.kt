package com.ai.assistance.operit.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.WalletAmount
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.File
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class WalletQuery(val config: ModelConfigData, val readingId: String)

internal data class WalletReading(val amount: WalletAmount, val checkedAt: Long)

internal data class WalletReadings(
    // 已存在但无法解码的记录用 null 标识，与尚未查询的账户分开。
    val byId: Map<String, WalletReading?> = emptyMap(),
    val fileReadFailed: Boolean = false,
) {
    fun hasReadError(id: String?): Boolean = id != null &&
        (fileReadFailed || (byId.containsKey(id) && byId[id] == null))
}

@Serializable
private data class StoredWalletReading(val value: String, val unit: String, val checkedAt: Long) {
    // 保留原始精度，展示与颜色判断都使用同一份金额。
    constructor(reading: WalletReading) : this(reading.amount.value.toString(), reading.amount.unit, reading.checkedAt)

    fun toReading() = WalletReading(WalletAmount(value.toBigDecimal(), unit), checkedAt)
}

/** 钱包读数仅用于本机显示，不参与配置备份或 Android 备份。 */
internal class WalletReadingStore(private val store: DataStore<Preferences>) {
    private val readGeneration = MutableStateFlow(0L)

    @OptIn(ExperimentalCoroutinesApi::class)
    val readings: Flow<WalletReadings> = readGeneration.flatMapLatest {
        store.data.map { preferences ->
            WalletReadings(byId = preferences.asMap().entries.associate { (key, value) ->
                val reading = try {
                    (value as? String)?.let { Json.decodeFromString<StoredWalletReading>(it).toReading() }
                } catch (_: IllegalArgumentException) {
                    null
                }
                key.name to reading
            })
        }.catch { error ->
            if (error !is IOException) throw error
            AppLogger.w("WalletReadingStore", "本机余额记录读取失败：${error.javaClass.simpleName}")
            emit(WalletReadings(fileReadFailed = true))
        }
    }

    suspend fun write(id: String, reading: WalletReading?, activeIds: Set<String>) {
        val key = stringPreferencesKey(id)
        store.edit { preferences ->
            preferences.asMap().keys.filterNot { it.name in activeIds }.forEach { preferences.remove(it) }
            if (reading == null) preferences.remove(key)
            else preferences[key] = Json.encodeToString(StoredWalletReading(reading))
        }
        // 手动查询成功写入后重新订阅，读盘曾失败的界面也能显示新读数。
        readGeneration.update { it + 1L }
    }

    suspend fun remove(id: String) {
        store.edit { it.remove(stringPreferencesKey(id)) }
    }

    companion object {
        @Volatile private var instance: WalletReadingStore? = null

        fun local(context: Context): WalletReadingStore = instance ?: synchronized(this) {
            instance ?: run {
                val appContext = context.applicationContext
                val store = PreferenceDataStoreFactory.create(produceFile = {
                    val directory = appContext.noBackupFilesDir ?: throw IOException("Local wallet directory is unavailable")
                    File(directory, "wallet_readings.preferences_pb")
                })
                WalletReadingStore(store).also { instance = it }
            }
        }
    }
}
