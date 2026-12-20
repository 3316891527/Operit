package com.ai.assistance.operit.api.chat.protocol.openai.responses.astra
import com.ai.assistance.operit.data.config.model.RequestOverrides
import com.ai.assistance.operit.data.config.model.withOverride

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.data.config.model.ModelConfigData
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ClockProtocolStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private var time = 1_800_000_000_000L

    private suspend fun open(block: suspend (ClockProtocolStore) -> Unit) {
        val job = SupervisorJob()
        try {
            val store = PreferenceDataStoreFactory.create(
                scope = CoroutineScope(job + Dispatchers.IO),
                produceFile = { File(folder.root, "test.preferences_pb") },
            )
            block(ClockProtocolStore(store) { time })
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun key(id: String = "first", credential: String = "example-key", clock: Boolean = false) =
        ClockProtocolStore.key(id, "OPENAI_RESPONSES", "https://example.test/v1/responses", "gpt-6.3-astra",
            credential, clock, mapOf("X-Route" to "example-value"))

    @Test
    fun reopeningPreservesTheDecisionButReadsDoNotExtendItsLifetime() = runBlocking {
        open { it.remember(key()) }
        time += ClockProtocolStore.LIFETIME - 1
        open { store ->
            assertTrue(store.lookup(key()))
            assertFalse(store.lookup(key(clock = true)))
            assertFalse(store.lookup(key(credential = "different")))
            assertFalse(store.lookup(key(id = "different")))
            assertFalse(key().contains("example"))
            time++
            assertFalse(store.lookup(key()))
        }
    }

    @Test
    fun onlyChangingTheModelRouteInvalidatesTheLearnedProtocol() = runBlocking {
        val model = "gpt-6.3-astra"
        val source = ModelConfigData(id = "first", name = "profile", modelName = model)
        val shorter = source.withOverride(model, RequestOverrides(context = 128f, stream = false))
        val routed = source.withOverride(model, RequestOverrides(headers = mapOf("X-Route" to "new")))
        open { store ->
            store.remember(key())
            store.onSaved(source, shorter)
            assertTrue(store.lookup(key()))
            store.onSaved(shorter, routed)
            assertFalse(store.lookup(key()))
        }
    }

    @Test
    fun editsAndDeletionOnlyInvalidateAffectedRecords() = runBlocking {
        val old = ModelConfigData(id = "first", name = "profile").withApiKeys(
            listOf(ApiKeyInfo("a", "example-key"), ApiKeyInfo("b", "another"))
        )
        open { store ->
            val second = key(credential = "another")
            val other = key(id = "other")
            for (entry in listOf(key(), second, other)) store.remember(entry)
            store.onSaved(old, old.copy(name = "renamed", thinkingOptionId = "high"))
            assertTrue(store.lookup(key()))
            store.onSaved(old, old.withApiKeys(old.apiKeys.drop(1)))
            assertFalse(store.lookup(key()))
            assertTrue(store.lookup(second))
            store.onSaved(old, old.copy(enablePersistentClock = !old.enablePersistentClock))
            assertFalse(store.lookup(second))
            assertTrue(store.lookup(other))
            val pending = store.revision(other)
            store.clearProfile("other")
            store.remember(other, pending)
            assertFalse(store.lookup(other))
        }
    }
}
