package com.ai.assistance.operit.ui.features.extensions.packages.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.data.api.MarketV2PublisherEntrySummary
import com.ai.assistance.operit.data.preferences.GitHubUser
import com.ai.assistance.operit.ui.features.extensions.packages.market.CreatorPublication
import com.ai.assistance.operit.ui.features.extensions.packages.market.CreatorStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CreatorDashboardAndroidTest {
    @get:Rule val compose = createComposeRule()

    private fun narrowScreen(content: @Composable () -> Unit) {
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(
                LocalDensity provides Density(density, fontScale = 1.3f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                MaterialTheme {
                    Column(Modifier.width(288.dp).verticalScroll(rememberScrollState())) { content() }
                }
            }
        }
    }

    private fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)

    @Test
    fun connectedAccountShowsADotOnlyForNewMessagesAndHidesIdentityAfterLogout() {
        val login = "creator-with-a-long-github-username"
        val user = mutableStateOf<GitHubUser?>(GitHubUser(id = 42L, login = login, avatarUrl = ""))
        val unread = mutableIntStateOf(0)
        var opened = 0
        narrowScreen {
            CreatorAccountHeader(
                user = user.value, counts = mapOf(CreatorStatus.PUBLISHED to 7),
                selectedStatus = CreatorStatus.ALL, unreadCount = unread.intValue,
                onLogin = {}, onOpenAccount = {}, onLogout = {}, onFilter = {}, onNotifications = { opened++ },
            )
        }
        node("creator-connected").assertIsDisplayed()
        compose.onNodeWithText("@$login", useUnmergedTree = true).assertIsDisplayed()
        node("market-unread-dot").assertDoesNotExist()
        compose.runOnIdle { unread.intValue = 125 }
        node("market-unread-dot").assertIsDisplayed()
        compose.onNodeWithText("125", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("99+", useUnmergedTree = true).assertDoesNotExist()
        node("creator-notifications").performClick()
        compose.runOnIdle {
            assertEquals(1, opened)
            unread.intValue = 0
        }
        node("market-unread-dot").assertDoesNotExist()
        compose.runOnIdle { user.value = null }
        node("creator-connected").assertDoesNotExist()
        node("creator-notifications").assertDoesNotExist()
    }

    @Test
    fun publishingRowsAreStackedAndOpenIndependentDestinations() {
        val events = mutableListOf<String>()
        narrowScreen {
            CreatorPublishSection(
                onArtifact = { events.add("local") }, onSkill = { events.add("skill") }, onMcp = { events.add("mcp") },
            )
        }
        val rows = listOf("boxes", "sparkles", "waypoints").map { node("creator-publish-$it") }
        val bounds = rows.map { it.getUnclippedBoundsInRoot() }
        assertTrue(bounds.zipWithNext().all { (first, second) -> first.bottom <= second.top })
        rows.forEach { it.performScrollTo().performClick() }
        compose.runOnIdle { assertEquals(listOf("local", "skill", "mcp"), events) }
    }

    @Test
    fun listedOwnerActionsStayToTheLeftOfRemovalAndRespectReviewChanges() {
        val original = MarketV2PublisherEntrySummary(
            id = "one", type = "package", title = "标题很长的工具包 · Creator Dashboard",
            relation = "owner", stateCode = "approved",
        )
        val entry = mutableStateOf(original)
        val events = mutableListOf<String>()
        narrowScreen {
            MarketManageItemCard(
                publication = CreatorPublication(entry.value), description = "工具包", icon = "puzzle",
                onOpen = { events.add("open") }, onReview = { events.add("review") },
                onEdit = { events.add("edit") }, onVersion = { events.add("version") },
                onRevise = { events.add("revise") }, onRemove = { events.add("confirm") },
            )
        }
        node("creator-published").assertIsDisplayed()
        val edit = node("creator-action-pencil")
        val version = node("creator-action-upload")
        val remove = node("creator-action-trash-2")
        val left = remove.getUnclippedBoundsInRoot().left
        assertTrue(edit.getUnclippedBoundsInRoot().right < left)
        assertTrue(version.getUnclippedBoundsInRoot().right < left)
        listOf(edit, version, remove).forEach { it.performScrollTo().performClick() }
        compose.runOnIdle {
            assertEquals(listOf("edit", "version", "confirm"), events)
            entry.value = original.copy(listingState = "pending_listing")
        }
        node("creator-published").assertDoesNotExist()
        edit.assertDoesNotExist()
        version.assertDoesNotExist()
        remove.assertExists()
        compose.runOnIdle { entry.value = original.copy(stateCode = "changes_requested", reviewDetail = "请补充说明") }
        node("creator-published").assertDoesNotExist()
        remove.assertDoesNotExist()
        compose.onNodeWithText("请补充说明", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        node("creator-action-send").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("revise", events.last()) }
    }
}
