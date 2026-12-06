package com.ai.assistance.operit.core.tools.packTool.metadata

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPkgAiProviderSettingsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `公共供应商读取端点预设并清除旧密钥`() {
        val settings = json.decodeFromString(
            ToolPkgAiProviderSettings.serializer(),
            """{
                "defaultEndpoint": "https://opencode.ai",
                "endpointOptions": [{"endpoint": "https://opencode.ai", "label": "OpenCode Zen"}],
                "authMethods": [{"id": "public", "kind": "none", "label": "公共访问"}],
                "listModels": {"function": "listModels"}
            }""".trimIndent(),
        )
        assertTrue(settings.usesAnonymousAccessOnly)
        assertEquals("https://opencode.ai", settings.resolveEndpoint(" "))
        assertEquals("OpenCode Zen", settings.endpointOptions.single().label)
        assertEquals("https://custom.example/v1", settings.resolveEndpoint("https://custom.example/v1"))
        assertEquals("", settings.resolveApiKey("old-key"))
    }

    @Test
    fun `密钥供应商及未声明配置的供应商继续收到配置密钥`() {
        val settings = json.decodeFromString(
            ToolPkgAiProviderSettings.serializer(),
            """{"authMethods":[{"id":"key","kind":"api_key","label":"API Key"},
                {"id":"device","kind":"device_code","label":"设备登录"}]}""",
        )
        assertTrue(settings.declaresSettings)
        assertFalse(settings.usesAnonymousAccessOnly)
        assertEquals("configured-key", settings.resolveApiKey("configured-key"))
        val legacy = json.decodeFromString(ToolPkgAiProviderSettings.serializer(), "{}")
        assertFalse(legacy.declaresSettings)
        assertEquals("legacy-key", legacy.resolveApiKey("legacy-key"))
        assertEquals("https://legacy.example/v1", legacy.resolveEndpoint("https://legacy.example/v1"))
    }
}