package com.ai.assistance.operit.core.extensions.toolpkg.ai

import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgAiProviderRegistration
import com.ai.assistance.operit.core.tools.packTool.parser.parseProviderExtras
import com.ai.assistance.operit.data.config.model.ModelConfigData
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ToolPkgProviderPayloadTest {
    private suspend fun capture(method: String?): Map<String, Any?> {
        val config = ModelConfigData(id = "profile", name = "test", apiKey = "test-key", apiProviderTypeId = "demo",
            apiEndpoint = "https://example.invalid", modelName = "selected-model", toolPkgAuthMethodId = method)
        val provider = ToolPkgAiProviderRegistration(
            containerPackageName = "test.package", providerId = "demo", displayName = "Demo", description = "",
            listModelsFunctionName = "models", sendMessageFunctionName = "send", testConnectionFunctionName = "test",
            calculateInputTokensFunctionName = "tokens",
            extras = parseProviderExtras(JSONObject("""{"authMethods":[{"kind":"none","id":"free","label":"Free"},
                {"kind":"api_key","id":"key","label":"Key"}]}""")),
        )
        val service = ToolPkgJsAiProviderService(config, provider)
        var payload = emptyMap<String, Any?>()
        // 使用显式挂起方法，避免 SAM 适配器把内联 Result 再装箱一层。
        service.mainHookRunnerOverride = object : ToolPkgMainHookRunner {
            override suspend fun run(
                containerPackageName: String, functionName: String, event: String, pluginId: String?,
                inlineFunctionSource: String?, eventPayload: Map<String, Any?>, executionContextKey: String?,
                runtimeKind: String?, onIntermediateResult: ((Any?) -> Unit)?,
            ): Result<Any?> {
                assertEquals("test.package", containerPackageName)
                assertEquals("tokens", functionName)
                payload = eventPayload
                return Result.success("""{"tokens":7}""")
            }
        }
        assertEquals(7L, service.calculateInputTokens(emptyList(), null))
        return payload
    }

    @Test fun freeMethodDoesNotPassAnExistingPoolKey() = runBlocking {
        val payload = capture(null)
        val config = payload["config"] as Map<*, *>
        assertEquals("", config["apiKey"])
        assertEquals("selected-model", config["modelId"])
        assertEquals("free", (payload["auth"] as Map<*, *>)["authMethodId"])
    }

    @Test fun explicitKeyUsesPoolAndMissingMethodRefusesDispatch() = runBlocking {
        val payload = capture("key")
        assertEquals("test-key", (payload["config"] as Map<*, *>)["apiKey"])
        assertEquals("key", (payload["auth"] as Map<*, *>)["authMethodId"])
        assertTrue(runCatching { capture("revoked") }.exceptionOrNull() is IllegalStateException)
    }
}
