package com.ai.assistance.operit.core.tools.packTool.business

import org.junit.Assert.*
import org.junit.Test

class ToolPkgWasmContractTest {
    @Test fun argumentsPreserveSignedPrecisionAndRejectUnsafeNumbers() {
        val parsed = ToolPkgWasmArgs.parseWasmArgs("""[{"type":"i64","value":"9007199254740993"},
            {"type":"i32","value":-1},{"type":"f32","value":1.25},{"type":"f64","value":-5}]""")
        assertArrayEquals(intArrayOf(2, 1, 3, 4), parsed.types)
        assertArrayEquals(longArrayOf(9007199254740993L, -1, 1.25f.toRawBits().toLong(), (-5.0).toRawBits()), parsed.bits)
        assertThrows(IllegalArgumentException::class.java) {
            ToolPkgWasmArgs.parseWasmArgs("""[{"type":"i64","value":9007199254740992}]""")
        }
    }

    @Test fun missingExportAndForeignHandlesNeverLoadCode() {
        val host = ToolPkgWasmInstances()
        val source = ToolPkgWasmInstances.Source(Any(), listOf("next")) { error("must not read module") }
        fun call(body: String) = host.request("""{"moduleId":"state","op":"call","args":[],$body}""") { source }
        assertThrows(IllegalArgumentException::class.java) { call(""""name":"hidden"""") }
        assertEquals("WASM instance closed or replaced", assertThrows(IllegalStateException::class.java) {
            call(""""name":"next","handle":"not-issued"""")
        }.message)
        host.close()
        assertEquals("WASM context closed", assertThrows(IllegalStateException::class.java) { call(""""name":"next"""") }.message)
    }
}
