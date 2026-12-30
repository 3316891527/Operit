package com.ai.assistance.operit.ui.features.extensions.packages.market

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MarketFilterSheetAndroidTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val applied = mutableListOf<MarketFilters>()
    private var dismissed = false

    private fun open(filters: MarketFilters = MarketFilters(), supportsApi: Boolean = true) {
        compose.setContent {
            MaterialTheme {
                MarketFilterSheet(
                    filters = filters,
                    sortOptions = UnifiedMarketBrowseConfig.sortOptions,
                    supportsApi = supportsApi,
                    onDismiss = { dismissed = true },
                    onApply = { applied.add(it) },
                )
            }
        }
    }

    @Test fun applyingCommitsAllThreeChoicesTogether() {
        open()
        compose.onNodeWithText(context.getString(R.string.market_filter_downloads)).performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.market_filter_week)).performScrollTo().performClick()
        compose.onNodeWithText("API v2").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(applied.isEmpty()) }
        compose.onNodeWithText(context.getString(R.string.market_filter_apply)).performClick()
        compose.runOnIdle {
            assertEquals(listOf(MarketFilters(MarketSortOption.DOWNLOADS, MarketTimeRange.WEEK, true)), applied)
        }
    }

    @Test fun closingAfterResetDoesNotCommitTheDraft() {
        open(MarketFilters(range = MarketTimeRange.MONTH), supportsApi = false)
        compose.onNodeWithText("API v2").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.reset)).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.close)).performClick()
        compose.runOnIdle {
            assertTrue(dismissed)
            assertTrue(applied.isEmpty())
        }
    }
}
