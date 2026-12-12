package com.ai.assistance.operit.ui.features.extensions.packages.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketBrowseCard
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketBrowseCardModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExtensionLogoAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun superAdminLoadsFromAssetsBeforeInstallationAndOccupiesTheWholeSlot() {
        val name = "super_admin"
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        assertEquals("extension-logos/super_admin.svg", BuiltInExtensionLogos.path(assets, name))
        var opens = 0
        compose.setContent {
            MaterialTheme {
                MarketBrowseCard(
                    model = MarketBrowseCardModel(name, "", showStats = false, showAction = false),
                    onViewDetails = { opens++ }, onInstall = {},
                    logoPainter = rememberBuiltInExtensionLogo(name, 48.dp),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithContentDescription(name, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        val image = compose.onNodeWithContentDescription(name, useUnmergedTree = true)
        assertEquals(48f, image.getUnclippedBoundsInRoot().width.value, 1f)
        compose.onNodeWithText(name).performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test fun emojiIsNotTruncatedInTheMarketOrTheDetailHeader() {
        compose.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Column {
                    MarketBrowseCard(
                        model = MarketBrowseCardModel("💎 站子管家", "", showStats = false, showAction = false),
                        onViewDetails = {}, onInstall = {},
                    )
                    ExtensionDetailHeader("👩🏽‍💻 工具", null, emptyList(), null) {}
                }
            }
        }
        compose.onNodeWithText("💎", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("👩🏽‍💻", useUnmergedTree = true).assertIsDisplayed()
    }
}
