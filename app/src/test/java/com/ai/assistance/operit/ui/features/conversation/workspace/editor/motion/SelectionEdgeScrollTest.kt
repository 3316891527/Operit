package com.ai.assistance.operit.ui.features.conversation.workspace.editor.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionEdgeScrollTest {
    @Test fun edgesAreSymmetricAndBounded() {
        fun speed(y: Float) = selectionEdgeSpeed(y, 10f, 290f, 1f)
        assertEquals(0f, speed(58f), 0f)
        assertEquals(0f, speed(242f), 0f)
        assertTrue(speed(12f) < speed(42f) && speed(42f) < 0f)
        assertEquals(-speed(42f), speed(258f), .01f)
        assertEquals(-900f, speed(-200f), 0f)
        assertEquals(900f, speed(800f), 0f)
    }

    @Test fun shortViewportRetainsMiddleArea() {
        assertEquals(0f, selectionEdgeSpeed(40f, 10f, 70f, 3f), 0f)
        assertEquals(0f, selectionEdgeSpeed(0f, 15f, 12f, 2f), 0f)
        assertTrue(selectionEdgeSpeed(69f, 10f, 70f, 3f) > 0f)
    }
}
