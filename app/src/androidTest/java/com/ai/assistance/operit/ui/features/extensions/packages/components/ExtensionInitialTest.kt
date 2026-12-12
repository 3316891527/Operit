package com.ai.assistance.operit.ui.features.extensions.packages.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ExtensionInitialTest {
    @Test fun keepsSupplementaryCharacters() {
        assertEquals("💎", extensionInitial("  💎 站子管家"))
        assertEquals("𠮷", extensionInitial("𠮷野"))
    }

    @Test fun keepsMultiCodePointEmoji() {
        for (symbol in listOf("👩🏽‍💻", "👍🏽", "🇨🇳", "👨‍👩‍👧‍👦", "❤️", "1️⃣")) {
            assertEquals(symbol, extensionInitial("$symbol 工具"))
        }
    }

    @Test fun keepsCombiningMarksAndCapitalizesTheBaseLetter() {
        assertEquals("E\u0301", extensionInitial("e\u0301clair"))
        assertEquals("A", extensionInitial("alpha"))
        assertEquals("超", extensionInitial("超级管理员"))
    }

    @Test fun handlesMissingTitle() {
        assertEquals("?", extensionInitial(" \n\t"))
        assertEquals("?", extensionInitial(""))
    }
}
