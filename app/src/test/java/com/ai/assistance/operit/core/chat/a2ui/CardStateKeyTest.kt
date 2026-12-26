package com.ai.assistance.operit.core.chat.a2ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CardStateKeyTest {
    @Test fun `state key preserves existing chat directory and size`() {
        assertEquals("791e0b5795751286dbdf899c6f883dacd2861afa2d7980baf2514b2c496ccdac", CardStateKey.fingerprint("会话-01"))
        assertEquals(32_768, CardStateKey.MAX_STATE)
    }
}
