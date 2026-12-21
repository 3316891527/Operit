package com.ai.assistance.operit.ui.features.extensions.packages.market

import com.ai.assistance.operit.data.api.MarketV2PublisherEntrySummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorPublicationsTest {
    private fun publication(
        state: String,
        relation: String = "owner",
        listing: String = "",
        type: String = "script",
        title: String = "Demo",
        category: String = "",
    ) = CreatorPublication(
        MarketV2PublisherEntrySummary(
            id = title, title = title, type = type, categoryId = category,
            stateCode = state, relation = relation, listingState = listing,
        ),
    )

    @Test
    fun onlyListedApprovalsArePublishedAndEditableByOwner() {
        for (state in listOf("approved", "OPEN")) {
            val live = publication(state)
            assertEquals(CreatorStatus.PUBLISHED, live.status)
            assertTrue(live.published && live.canEdit && live.canPublishVersion && live.canRemove)
            assertFalse(live.canRevise || live.canResume)
            val queued = publication(state, listing = "pending_listing")
            assertEquals(CreatorStatus.SCHEDULED, queued.status)
            assertTrue(queued.canRemove)
            assertFalse(queued.published || queued.canEdit || queued.canPublishVersion || queued.canRevise)
        }
    }

    @Test
    fun contributorMaySubmitVersionWithoutEditingOrRemovingTheEntry() {
        val live = publication("approved", "contributor")
        assertTrue(live.published && live.canPublishVersion)
        assertFalse(live.owner || live.canEdit || live.canRemove)
        val queued = publication("open", "contributor", "PENDING_LISTING")
        assertFalse(queued.published || queued.canEdit || queued.canRemove || queued.canPublishVersion)
    }

    @Test
    fun onlyActualOwnerWithdrawalCanResumeThroughPrivateDetail() {
        for (state in listOf("closed", "removed", "withdrawn")) {
            for (relation in listOf("owner", "contributor")) {
                val row = publication(state, relation)
                assertEquals(CreatorStatus.WITHDRAWN, row.status)
                assertFalse(row.published || row.canEdit || row.canRemove || row.canRevise)
                assertEquals(relation == "owner" && state == "withdrawn", row.canResume)
                assertEquals(row.canResume, row.canPublishVersion)
            }
        }
    }

    @Test
    fun onlyChangesRequestedAllowsRevisionAndNoneOfTheReviewStatesIsPublished() {
        val statuses = mapOf(
            "pending" to CreatorStatus.PENDING,
            "changes_requested" to CreatorStatus.CHANGES,
            "rejected" to CreatorStatus.REJECTED,
            "security_blocked" to CreatorStatus.REJECTED,
        )
        for ((code, status) in statuses) {
            for (relation in listOf("owner", "contributor")) {
                val row = publication(code, relation)
                assertEquals(status, row.status)
                assertEquals(status == CreatorStatus.CHANGES, row.canRevise)
                assertFalse(row.published || row.canEdit || row.canPublishVersion || row.canRemove)
            }
        }
    }

    @Test
    fun statusAndLocalizedSearchIntersectWithoutChangingAccountTotals() {
        val script = publication("open", title = "Chat Export", category = "chat")
        val plugin = publication("changes_requested", type = "PACKAGE", title = "工具箱", category = "chat")
        val queued = publication("approved", type = "skill", listing = "pending_listing", title = "技能")
        val catalog = CreatorCatalog(listOf(script, plugin, queued))
        fun matches(status: CreatorStatus, query: String) = catalog.matches(status, query) {
            check(it == "chat")
            "聊天与通信"
        }
        assertEquals(listOf(script), matches(CreatorStatus.ALL, "  eXPort "))
        assertEquals(listOf(script, plugin), matches(CreatorStatus.ALL, "通信"))
        assertEquals(listOf(plugin), matches(CreatorStatus.CHANGES, "聊天"))
        assertTrue(matches(CreatorStatus.PUBLISHED, "工具箱").isEmpty())
        assertEquals(listOf(queued), matches(CreatorStatus.SCHEDULED, ""))
        assertEquals(listOf(CreatorType.ALL, CreatorType.SCRIPT, CreatorType.PLUGIN, CreatorType.SKILL), catalog.types)
        assertEquals(listOf(plugin), catalog.items.filter { CreatorType.PLUGIN.accepts(it.entry.type) })
        assertEquals(3, catalog.statusCounts.getValue(CreatorStatus.ALL))
        assertEquals(1, catalog.statusCounts.getValue(CreatorStatus.PUBLISHED))
        assertEquals(1, catalog.statusCounts.getValue(CreatorStatus.SCHEDULED))
    }
}
