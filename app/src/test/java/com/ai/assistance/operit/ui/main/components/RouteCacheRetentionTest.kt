package com.ai.assistance.operit.ui.main.components

import org.junit.Assert.assertEquals
import org.junit.Test

class RouteCacheRetentionTest {
    @Test fun replacesAndClearsOrdinaryRoutesAfterTheirFinalFrame() {
        val keepAlive = setOf("plugin")
        val stack = setOf("root", "new")
        val showingOld = retainedContentKeys(stack, "new", "old", keepAlive)
        assertEquals(setOf("root", "old", "new", "plugin"), showingOld)
        assertEquals(setOf("root", "new", "plugin"), retainedContentKeys(stack, "new", null, keepAlive))
        assertEquals(setOf("root", "plugin"), retainedContentKeys(setOf("root"), "root", null, keepAlive))
    }

    @Test fun interruptedBackAnimationKeepsOnlyTheCurrentOutgoingPage() {
        val cached = mutableSetOf("a", "b", "c", "plugin")
        cached.retainAll(retainedContentKeys(setOf("a", "b"), "b", "c", setOf("plugin")))
        cached.retainAll(retainedContentKeys(setOf("a"), "a", "b", setOf("plugin")))
        assertEquals(setOf("a", "b", "plugin"), cached)
        cached.retainAll(retainedContentKeys(setOf("a"), "a", null, setOf("plugin")))
        assertEquals(setOf("a", "plugin"), cached)
    }
}
