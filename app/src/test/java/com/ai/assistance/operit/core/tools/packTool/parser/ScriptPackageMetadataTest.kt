package com.ai.assistance.operit.core.tools.packTool.parser

import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.core.tools.LocalizedText
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import kotlinx.serialization.SerializationException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptPackageMetadataTest {
    private fun sample() = JSONObject(
        """{"name":"bundle","description":"package","tools":[
           {"name":"query","parameters":[{"name":"input","type":"string","required":false}]},
           {"name":"show","description":{"zh":"展示","en":"show"},"parameters":[]}
        ],"states":[{"id":"mobile","tools":[
           {"name":"stateTool","parameters":[{"name":"flag","type":"boolean"}]}
        ]}]}"""
    )

    @Test fun v2SupportsOmissionsInPlainAndStateToolsWithoutModifyingOtherProperties() {
        for (version in listOf(ToolPkgApiContract.V200, ToolPkgApiContract.V201)) {
            val result = decodeScriptPackageMetadata(sample(), version)
            val tool = result.tools.first()
            assertEquals(LocalizedText.of(""), tool.description)
            assertEquals(LocalizedText.of(""), tool.parameters.single().description)
            assertEquals(false, tool.parameters.single().required)
            assertEquals(mapOf("zh" to "展示", "en" to "show"), result.tools.last().description.values)
            val stateTool = result.states.single().tools.single()
            assertEquals(LocalizedText.of(""), stateTool.description)
            assertEquals(LocalizedText.of(""), stateTool.parameters.single().description)
            assertEquals("boolean", stateTool.parameters.single().type)
        }
    }

    @Test fun v1DoesNotAcceptMissingToolOrParameterDescriptions() {
        for (version in listOf(null, ToolPkgApiContract.LEGACY, ToolPkgApiContract.CHAT, ToolPkgApiContract.FLOATING)) {
            for (withDescription in listOf(false, true)) {
                val input = sample().apply { remove("states") }
                if (withDescription) input.getJSONArray("tools").getJSONObject(0).put("description", "valid")
                val failure = assertThrows(SerializationException::class.java) {
                    decodeScriptPackageMetadata(input, version)
                }
                assertTrue(failure.message.orEmpty().contains("description"))
            }
        }
    }

    @Test fun explicitScriptVersionsAndHostGateAreRespected() {
        val v2 = sample().put("api_version", "2.0.1")
        assertThrows(SerializationException::class.java) {
            decodeScriptPackageMetadata(v2, ToolPkgApiContract.LEGACY)
        }
        assertThrows(SerializationException::class.java) {
            decodeScriptPackageMetadata(sample().put("api_version", "1.0.0"), ToolPkgApiContract.V201)
        }
        assertThrows(IllegalArgumentException::class.java) {
            decodeScriptPackageMetadata(sample().put("api_version", "2.1.0"), null)
        }
        if (BuildConfig.BUILD_TYPE == "debug") {
            assertEquals(2, decodeScriptPackageMetadata(v2, null).tools.size)
        } else {
            assertThrows(IllegalArgumentException::class.java) { decodeScriptPackageMetadata(v2, null) }
        }
    }

    @Test fun unrelatedRequiredFieldsAndPackageDescriptionRemainRequired() {
        for (key in listOf("name", "description", "tools")) {
            assertThrows(SerializationException::class.java) {
                decodeScriptPackageMetadata(sample().apply { remove(key) }, ToolPkgApiContract.V201)
            }
        }
        val broken = sample()
        broken.getJSONArray("tools").getJSONObject(0).getJSONArray("parameters").getJSONObject(0).remove("type")
        assertThrows(SerializationException::class.java) { decodeScriptPackageMetadata(broken, ToolPkgApiContract.V201) }
    }
}
