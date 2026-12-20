package com.ai.assistance.operit.api.chat.protocol.openai.responses.astra

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import okio.ByteString.Companion.encodeUtf8

/** 仅保存已成功的兼容协议。独立于模型配置、配置导出和系统备份。 */
internal class ClockProtocolStore(
    private val store: DataStore<Preferences>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    // 旧请求可能在用户重置线路之后才完成，不能把刚清掉的选择写回来。
    private val revisions = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun revision(key: String): Long = revisions[key.substringBefore('.')] ?: 0L

    private fun valid(timestamp: Long, time: Long) = timestamp > time - LIFETIME && timestamp <= time

    suspend fun lookup(key: String): Boolean = safe(false) {
        val field = longPreferencesKey(key)
        val timestamp = store.data.first()[field] ?: return@safe false
        if (valid(timestamp, now())) return@safe true
        store.edit { if (it[field] == timestamp) it.remove(field) }
        false
    }

    suspend fun remember(key: String, expectedRevision: Long = revision(key)) = safe(Unit) {
        store.edit { prefs ->
            if (revision(key) != expectedRevision) return@edit
            val time = now()
            prefs.asMap().filterValues { it is Long && !valid(it, time) }.keys.forEach { prefs.remove(it) }
            prefs[longPreferencesKey(key)] = time
        }
        Unit
    }

    suspend fun forget(key: String) = safe(Unit) {
        store.edit { it.remove(longPreferencesKey(key)) }
        Unit
    }

    private suspend fun removePrefixes(prefixes: Set<String>) = safe(Unit) {
        if (prefixes.isEmpty()) return@safe
        store.edit { prefs ->
            val profile = prefixes.first().substringBefore('.')
            revisions[profile] = (revisions[profile] ?: 0L) + 1L
            prefs.asMap().keys.filter { field -> prefixes.any { field.name.startsWith(it) } }
                .forEach { prefs.remove(it) }
        }
        Unit
    }

    suspend fun clearProfile(id: String) = removePrefixes(setOf(prefix(id)))

    // 只比较影响线路的字段，修改上下文长度、流式等不应清空已学习的协议。
    private fun routeOverrides(config: ModelConfigData) = config.modelOverrides.mapValues { (_, diff) ->
        diff.filterKeys { it == "clock" || it == "headers" }
    }.filterValues { it.isNotEmpty() }

    suspend fun onSaved(old: ModelConfigData, updated: ModelConfigData) {
        if (old.apiEndpoint != updated.apiEndpoint || old.apiProviderTypeId != updated.apiProviderTypeId ||
            old.enablePersistentClock != updated.enablePersistentClock || old.customHeaders != updated.customHeaders ||
            (old.modelOverrides != updated.modelOverrides && routeOverrides(old) != routeOverrides(updated))
        ) {
            clearProfile(old.id)
            return
        }
        if (old.apiKeys == updated.apiKeys) return
        val retained = updated.apiKeys.mapTo(mutableSetOf()) { it.key.trim() }
        val removed = old.apiKeys.map { it.key.trim() }.filterNot(retained::contains)
        removePrefixes(removed.mapTo(mutableSetOf()) { credentialPrefix(old.id, it) })
    }

    companion object {
        internal const val LIFETIME = 30L * 24 * 60 * 60 * 1000
        @Volatile private var instance: ClockProtocolStore? = null

        fun local(context: Context): ClockProtocolStore? = instance ?: synchronized(this) {
            instance ?: safe<ClockProtocolStore?>(null) {
                val directory = context.noBackupFilesDir ?: return@safe null
                ClockProtocolStore(PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    produceFile = { File(directory, "astra_clock.preferences_pb") },
                )).also { instance = it }
            }
        }

        private fun digest(value: String) = value.encodeUtf8().sha256().hex()
        private fun prefix(id: String) = digest(id) + "."
        private fun credentialPrefix(id: String, key: String) = prefix(id) + digest("$id\u0000$key") + "."

        fun key(id: String, provider: String, endpoint: String, model: String, credential: String,
                clock: Boolean, headers: Map<String, String>): String {
            val route = buildString {
                for (value in listOf(provider, endpoint.trim(), model, clock.toString())) append(digest(value))
                headers.toSortedMap().forEach { (name, value) -> append(digest(name)).append(digest(value)) }
            }
            return credentialPrefix(id, credential.trim()) + digest(route)
        }

        // 缓存故障不能把成功的推理变成普通重试，也不能阻止用户保存配置。
        private inline fun <T> safe(default: T, action: () -> T): T = try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w("AstraClock", "协议记录不可用：${e.javaClass.simpleName}")
            default
        }
    }
}
