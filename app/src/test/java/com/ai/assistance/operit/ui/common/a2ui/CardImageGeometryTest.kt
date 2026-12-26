package com.ai.assistance.operit.ui.common.a2ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class CardImageGeometryTest {
    @Test fun reserveUsingTheCurrentWidthBeforeTheBitmapIsAvailable() {
        assertEquals(180.dp, studioPreviewHeight(360.dp, 2f))
        assertEquals(120.dp, studioPreviewHeight(240.dp, 2f))
        assertEquals(96.dp, studioPreviewHeight(320.dp, 8f))
        assertEquals(560.dp, studioPreviewHeight(320.dp, .25f))
    }
}
