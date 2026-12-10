package com.ai.assistance.operit.core.application

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class LazyPrefetchAndroidTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun applicationUsesFullItemPrefetchAcrossSlotReuse() {
        assertFalse(ComposeFoundationFlags.isPausableCompositionInPrefetchEnabled)
        compose.setContent {
            LazyColumn(Modifier.height(96.dp).testTag("list")) {
                items(100, key = { it }) { index -> BasicText("item $index", Modifier.height(32.dp)) }
            }
        }
        for (index in listOf(40, 8, 76, 3)) {
            compose.onNodeWithTag("list").performScrollToIndex(index)
            compose.onNodeWithText("item $index").assertIsDisplayed()
        }
    }
}
