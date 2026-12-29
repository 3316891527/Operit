package com.ai.assistance.operit.ui.features.extensions.packages.market

import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2Version
import org.junit.Assert.*
import org.junit.Test

class MarketApiFilterTest {
    private fun entry(api: String?, type: String = "package") =
        MarketV2Entry(type = type, latestVersion = MarketV2Version(apiVersion = api))

    @Test fun filterDescribesGenerationNotHostSupport() {
        for (type in listOf("package", "toolpkg", "script")) {
            for (api in listOf("2.0.0", " 2.0.1 ", "2.0.2", "2.11.0")) {
                assertTrue(entry(api, type).declaresMarketApi2())
            }
        }
        for (type in listOf("skill", "mcp")) assertFalse(entry("2.0.1", type).declaresMarketApi2())
    }

    @Test fun absentLegacyAndMalformedDeclarationsDoNotMatchOrBreakBrowsing() {
        assertFalse(MarketV2Entry(type = "package").declaresMarketApi2())
        for (api in listOf(null, "", " ", "2", "2.0.x", "999999999999.0.0", "1.1.0", "3.0.0")) {
            assertFalse(entry(api).declaresMarketApi2())
        }
    }
}
