package com.ai.assistance.operit.core.chat.protocol

import com.ai.assistance.operit.services.DebugWindowVisibility
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class XmlTagCatalogTest {
    @Test fun replaceAndUnregister() {
        fun handler(tag: String) = object : XmlTagHandler {
            override val id = "test.catalog"
            override fun supports(tagName: String) = tagName == tag
        }
        assertTrue(XmlTagCatalog.supports(" VOICE_BAR "))
        try {
            XmlTagCatalog.register(handler("demo1"))
            assertTrue(XmlTagCatalog.supports("demo1"))
            XmlTagCatalog.register(handler("demo2"))
            assertFalse(XmlTagCatalog.supports("demo1"))
            assertTrue(XmlTagCatalog.supports("demo2"))
        } finally {
            XmlTagCatalog.unregister("test.catalog")
        }
        assertFalse(XmlTagCatalog.supports("demo2"))
    }

    @Test fun oldWindowDoesNotRemoveNewBinding() = runBlocking {
        val first = Any()
        val next = Any()
        val received = mutableListOf<Boolean>()
        DebugWindowVisibility.bind(first) { error("已关闭的窗口") }
        DebugWindowVisibility.bind(next) { received.add(it) }
        DebugWindowVisibility.unbind(first)
        try { DebugWindowVisibility.setVisible(false) } finally { DebugWindowVisibility.unbind(next) }
        DebugWindowVisibility.setVisible(true)
        assertEquals(listOf(false), received)
    }
}
