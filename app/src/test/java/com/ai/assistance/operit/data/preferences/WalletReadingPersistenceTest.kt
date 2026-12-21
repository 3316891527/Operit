package com.ai.assistance.operit.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.WalletAmount
import com.ai.assistance.operit.data.config.model.WalletProtocol
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito

class WalletReadingPersistenceTest {
    @get:Rule val folder = TemporaryFolder()

    private val config = ModelConfigData(
        id = "wallet-profile",
        name = "示例账户",
        apiProviderType = ApiProviderType.OPENAI_GENERIC,
        apiEndpoint = "https://wallet.example.invalid/v1",
        walletProtocol = WalletProtocol.SUB2API.name,
    ).withApiKeys(listOf(ApiKeyInfo("key-1", "example-first-key"), ApiKeyInfo("key-2", "example-second-key")))
    private val amount = WalletAmount("0.0001".toBigDecimal(), "USD")
    private val checkedAt = 1_800_000_000_000L

    private class RejectableStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> by delegate {
        var failWrites = false

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            delegate.updateData { previous ->
                val updated = transform(previous)
                if (failWrites) throw IOException("Fixture write failed")
                updated
            }
    }

    private data class Fixture(
        val manager: ModelConfigManager,
        val models: RejectableStore,
        val readings: RejectableStore,
    )

    private suspend fun reopen(block: suspend (Fixture) -> Unit) {
        val job = SupervisorJob()
        try {
            val scope = CoroutineScope(job + Dispatchers.IO)
            val context = Mockito.mock(Context::class.java)
            Mockito.`when`(context.applicationContext).thenReturn(context)
            // 完整导出会读取空子代理存储的默认预设；模拟的 Context 需要提供这三项资源。
            Mockito.`when`(context.getString(R.string.subagent_default_name)).thenReturn("通用")
            Mockito.`when`(context.getString(R.string.subagent_default_description)).thenReturn("通用子代理预设")
            Mockito.`when`(context.getString(R.string.subagent_default_prompt)).thenReturn("执行分配的子任务。")
            val models = RejectableStore(PreferenceDataStoreFactory.create(scope = scope) {
                File(folder.root, "models.preferences_pb")
            })
            val readings = RejectableStore(PreferenceDataStoreFactory.create(scope = scope) {
                File(folder.root, "readings.preferences_pb")
            })
            val agents = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "agents.preferences_pb") }
            val manager = ModelConfigManager(context, models, subagentProvider = { SubagentPreferences(context, agents) },
                walletStoreProvider = { WalletReadingStore(readings) }, prepareModelBindings = {})
            block(Fixture(manager, models, readings))
        } finally {
            job.cancelAndJoin()
        }
    }

    private suspend fun ModelConfigManager.installProfile(): ModelConfigData {
        importConfigs(Json.encodeToString(listOf(config)))
        return requireModelConfig(config.id)
    }

    private suspend fun ModelConfigManager.readingId(): String? = getAllConfigSummaries().single().walletReadingId

    private suspend fun ModelConfigManager.savedReading(id: String) =
        requireNotNull(walletReadings.first().byId.getValue(id))

    @Test
    fun reopeningRestoresTheRawBalanceAndDateWithoutExportingThem() = runBlocking {
        lateinit var id: String
        reopen { (manager) ->
            val query = manager.prepareWalletQuery(manager.installProfile())
            assertTrue(manager.saveWalletQuery(query, amount, checkedAt))
            id = query.readingId
        }
        reopen { (manager, _, readings) ->
            assertEquals(id, manager.readingId())
            val saved = manager.savedReading(id)
            assertEquals(amount, saved.amount)
            assertEquals(checkedAt, saved.checkedAt)
            assertTrue(saved.amount.positive)
            val backup = manager.exportAllConfigs()
            assertFalse(backup.contains(id))
            assertFalse(backup.contains("walletReadingId"))
            assertFalse(backup.contains("$checkedAt"))
            assertFalse(backup.contains(amount.value.toString()))
            val onDisk = readings.data.first().asMap().values.single().toString()
            assertFalse(onDisk.contains(config.apiEndpoint))
            assertTrue(config.apiKeys.none { onDisk.contains(it.key) })
        }
    }

    @Test
    fun switchingTheLookupCredentialDiscardsItsReadingEvenAfterSwitchingBack() = runBlocking {
        reopen { (manager) ->
            val source = manager.installProfile()
            val query = manager.prepareWalletQuery(source)
            assertTrue(manager.saveWalletQuery(query, amount, checkedAt))
            val renamed = manager.updateConfigBase(source.id, "改名后仍为同一账户")
            assertEquals(query.readingId, manager.readingId())
            val switched = manager.updateApiKeys(renamed, renamed.apiKeys.reversed())
            assertNull(manager.readingId())
            assertFalse(manager.walletReadings.first().byId.containsKey(query.readingId))
            val restored = manager.updateApiKeys(switched, source.apiKeys)
            val next = manager.prepareWalletQuery(restored)
            assertNotEquals(query.readingId, next.readingId)
            assertFalse(manager.saveWalletQuery(query, amount, checkedAt))
            assertTrue(manager.walletReadings.first().byId.isEmpty())
        }
    }

    @Test
    fun explicitNoAmountClearsTheReadingAndProtocolChangesRejectOldResults() = runBlocking {
        reopen { (manager) ->
            val source = manager.installProfile()
            val query = manager.prepareWalletQuery(source)
            assertTrue(manager.saveWalletQuery(query, amount, checkedAt))
            assertTrue(manager.saveWalletQuery(query, null, checkedAt + 1))
            assertTrue(manager.walletReadings.first().byId.isEmpty())
            val changed = manager.saveWalletProtocol(source, WalletProtocol.NEW_API.name)
            assertNull(manager.readingId())
            assertFalse(manager.saveWalletQuery(query, amount, checkedAt))
            val fresh = manager.prepareWalletQuery(changed)
            assertNotEquals(query.readingId, fresh.readingId)
            assertTrue(manager.saveWalletQuery(fresh, amount, checkedAt + 2))
        }
    }

    @Test
    fun failedAccountAndBalanceWritesDoNotEraseTheLastSuccessfulReading() = runBlocking {
        reopen { (manager, models, readings) ->
            val source = manager.installProfile()
            val query = manager.prepareWalletQuery(source)
            val originalReading = WalletReading(amount, checkedAt)
            assertTrue(manager.saveWalletQuery(query, amount, checkedAt))

            models.failWrites = true
            val accountError = runCatching { manager.updateApiKeys(source, source.apiKeys.reversed()) }.exceptionOrNull()
            assertTrue(accountError is IOException)
            models.failWrites = false
            assertEquals(query.readingId, manager.readingId())
            assertEquals(source.apiKeys, manager.requireModelConfig(source.id).apiKeys)
            assertEquals(originalReading, manager.savedReading(query.readingId))

            readings.failWrites = true
            val readingError = runCatching { manager.saveWalletQuery(query, null, checkedAt + 1) }.exceptionOrNull()
            assertTrue(readingError is IOException)
            assertEquals(originalReading, manager.savedReading(query.readingId))
        }
    }

    @Test
    fun importRetiresTheOldAccountAndTheNextWritePrunesUnindexedRecords() = runBlocking {
        reopen { (manager, _, readings) ->
            val source = manager.installProfile()
            val query = manager.prepareWalletQuery(source)
            assertTrue(manager.saveWalletQuery(query, amount, checkedAt))
            val stale = stringPreferencesKey("unindexed-reading")
            readings.edit { preferences ->
                preferences[stale] = requireNotNull(preferences[stringPreferencesKey(query.readingId)])
            }

            val imported = source.copy(apiEndpoint = "https://replacement.example.invalid/v1")
            manager.importConfigs(Json.encodeToString(listOf(imported)))
            assertNull(manager.readingId())
            assertFalse(manager.saveWalletQuery(query, amount, checkedAt))
            assertFalse(manager.walletReadings.first().byId.containsKey(query.readingId))
            val next = manager.prepareWalletQuery(manager.requireModelConfig(imported.id))
            assertNotEquals(query.readingId, next.readingId)
            assertTrue(manager.saveWalletQuery(next, amount, checkedAt + 1))
            assertEquals(setOf(next.readingId), manager.walletReadings.first().byId.keys)
        }
    }

    @Test
    fun unreadableEntryDoesNotHideAnotherAccountsBalance() = runBlocking {
        reopen { (manager, _, readings) ->
            val source = manager.installProfile()
            val valid = manager.prepareWalletQuery(source)
            assertTrue(manager.saveWalletQuery(valid, amount, checkedAt))
            val second = source.copy(id = "unreadable-wallet-profile", name = "另一个账户")
            manager.importConfigs(Json.encodeToString(listOf(second)))
            val damaged = manager.prepareWalletQuery(manager.requireModelConfig(second.id))
            readings.edit { it[stringPreferencesKey(damaged.readingId)] = "{broken" }
            val snapshot = manager.walletReadings.first()
            assertTrue(snapshot.hasReadError(damaged.readingId))
            assertFalse(snapshot.hasReadError(valid.readingId))
            assertEquals(amount, snapshot.byId[valid.readingId]?.amount)
        }
    }
}
