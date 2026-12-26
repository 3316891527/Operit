package com.ai.assistance.operit.core.market

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtifactIdentityTest {
    @Test fun `preserve published identifiers and placeholder`() {
        assertEquals("a-b-123", normalizeMarketArtifactId("   A__B ... 123-- "))
        assertEquals("artifact", normalizeMarketArtifactId("---"))
        assertEquals(512 * 1024, PUBLISH_LOGO_MAX_BYTES)
    }
}
