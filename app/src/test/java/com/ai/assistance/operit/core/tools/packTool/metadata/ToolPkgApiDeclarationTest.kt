package com.ai.assistance.operit.core.tools.packTool.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ToolPkgApiCompatibilityTest {
    @Test
    fun `blank declared API version is legacy version`() {
        assertEquals(
            ToolPkgApiVersion.parse("1.0.0"),
            ToolPkgApiCompatibility.parseDeclaredApiVersion(" ")
        )
    }

    @Test
    fun `unsupported declared API version reports host support`() {
        expectIllegalArgument("Supported ToolPkg API versions: 1.0.0") {
            ToolPkgApiCompatibility.requireSupported(
                apiVersion = "1.0.1",
                operitVersion = "1.12.1+3"
            )
        }
    }

    @Test
    fun `Operit2 API is admitted at the current Android host version`() {
        assertEquals(
            ToolPkgApiVersion.parse("2.0.0"),
            ToolPkgApiCompatibility.requireSupported("2.0.0", "2.0.0+3")
        )
        expectIllegalArgument("not supported") {
            ToolPkgApiCompatibility.requireSupported("2.0.0", "2.0.0+2")
        }
    }

    @Test
    fun `later or malformed API versions are not admitted implicitly`() {
        for (version in listOf("1.0.2", "2.0.1", "3.0.0")) {
            expectIllegalArgument("not supported") {
                ToolPkgApiCompatibility.requireSupported(version, "2.0.0+3")
            }
        }
        expectIllegalArgument("major.minor.patch") {
            ToolPkgApiCompatibility.requireSupported("2", "2.0.0+3")
        }
    }

    private fun expectIllegalArgument(
        messageFragment: String,
        block: () -> Unit
    ) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains(messageFragment))
        }
    }
}
