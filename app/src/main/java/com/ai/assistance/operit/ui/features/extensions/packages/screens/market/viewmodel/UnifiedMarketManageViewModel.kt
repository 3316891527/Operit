package com.ai.assistance.operit.ui.features.extensions.packages.screens.market.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.api.MarketStatsApiService
import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2PublisherEntrySummary
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.ai.assistance.operit.data.preferences.GitHubUser
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.extensions.packages.market.CreatorPublication
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketStatsType
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class UnifiedMarketManageKind(val types: Set<String>) {
    ALL(
        setOf(
            MarketStatsType.SCRIPT.wireValue,
            MarketStatsType.PACKAGE.wireValue,
            MarketStatsType.SKILL.wireValue,
            MarketStatsType.MCP.wireValue,
        )
    ),
    SCRIPT(setOf(MarketStatsType.SCRIPT.wireValue)),
    PACKAGE(setOf(MarketStatsType.PACKAGE.wireValue)),
    ARTIFACT(setOf(MarketStatsType.SCRIPT.wireValue, MarketStatsType.PACKAGE.wireValue)),
    SKILL(setOf(MarketStatsType.SKILL.wireValue)),
    MCP(setOf(MarketStatsType.MCP.wireValue))
}

/** 账号和记录一次性切换，避免新账号的头像与旧账号的列表同时出现。 */
internal data class CreatorWorkspace(
    val user: GitHubUser?,
    val entries: List<MarketV2PublisherEntrySummary>? = null,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
)

class UnifiedMarketManageViewModel(
    private val context: Context,
    private val kind: UnifiedMarketManageKind
) : ViewModel() {
    private val marketStatsApiService = MarketStatsApiService()
    private val githubAuth = GitHubAuthPreferences.getInstance(context)
    private val _workspace = MutableStateFlow<CreatorWorkspace?>(null)
    internal val workspace = _workspace.asStateFlow()
    private var request: Job? = null

    init {
        viewModelScope.launch {
            githubAuth.signedInUserIdFlow.combine(githubAuth.userInfoFlow) { id, user ->
                user?.takeIf { it.id == id }
            }.distinctUntilChanged().collect { user ->
                val current = _workspace.value
                if (current != null && current.user?.id == user?.id) {
                    _workspace.value = current.copy(user = user)
                } else {
                    request?.cancel()
                    request = null
                    _workspace.value = CreatorWorkspace(user)
                }
            }
        }
    }

    internal fun loadEntries(refresh: Boolean = false) {
        if (!refresh && _workspace.value?.entries != null) return
        runRequest(
            refresh = refresh,
            fetch = {
                withContext(Dispatchers.IO) {
                    kind.types
                        .flatMap { type -> marketStatsApiService.getUserPublishedEntries(type).getOrThrow() }
                        .filter { entry -> entry.type.lowercase() in kind.types }
                        .distinctBy { it.id }
                        .sortedByDescending { it.updatedAt }
                }
            },
            onLoaded = { entries -> _workspace.update { it?.copy(entries = entries) } },
        )
    }

    internal fun openEntryDetail(entry: MarketV2PublisherEntrySummary, onLoaded: (MarketV2Entry) -> Unit) {
        if (!CreatorPublication(entry).published) return
        runRequest(entry, fetch = { marketStatsApiService.getEntry(entry.id).getOrThrow() }) { detail ->
            if (detail == null) {
                _workspace.update { it?.copy(errorMessage = context.getString(R.string.market_error_load_failed)) }
            } else {
                onLoaded(detail)
            }
        }
    }

    internal fun openEntryForRevision(entry: MarketV2PublisherEntrySummary, onLoaded: (MarketV2Entry) -> Unit) {
        if (!CreatorPublication(entry).canRevise) return
        openOwnedEntryDetail(entry, onLoaded)
    }

    internal fun openOwnedEntryDetail(entry: MarketV2PublisherEntrySummary, onLoaded: (MarketV2Entry) -> Unit) {
        val publication = CreatorPublication(entry)
        if (!publication.canRevise && !publication.canResume) return
        runRequest(entry, fetch = { marketStatsApiService.getMyEntryDetail(entry.id).getOrThrow() }, onLoaded = onLoaded)
    }

    internal fun withdrawEntry(entry: MarketV2PublisherEntrySummary) {
        if (!CreatorPublication(entry).canRemove) return
        runRequest(entry, failure = R.string.market_error_action_failed,
            fetch = { marketStatsApiService.withdrawEntry(entry.id).getOrThrow() }) {
            _workspace.update { current ->
                current?.copy(entries = current.entries?.map { existing ->
                    if (existing.id == entry.id) existing.copy(stateCode = "withdrawn") else existing
                })
            }
            OKToast.success(context, context.getString(R.string.market_manage_removed, entry.title), OKToast.LENGTH_SHORT).show()
        }
    }

    // 刷新、详情与移除串行执行，避免迟到的列表覆盖本机刚完成的移除。换号后旧请求不得跳转或写回。
    private fun <T> runRequest(
        entry: MarketV2PublisherEntrySummary? = null,
        refresh: Boolean = false,
        failure: Int = R.string.market_error_load_failed,
        fetch: suspend () -> T,
        onLoaded: (T) -> Unit,
    ) {
        val current = _workspace.value ?: return
        val accountId = current.user?.id ?: return
        if (entry != null && current.entries?.contains(entry) != true) return
        if (request?.isActive == true) {
            // 返回时自动刷新不能吞掉用户对现有卡片的点击。主动操作优先，重复点击不重复发请求。
            if (!current.isRefreshing || entry == null) return
            request?.cancel()
        }
        request = viewModelScope.launch {
            _workspace.update { it?.copy(isLoading = !refresh, isRefreshing = refresh, errorMessage = null) }
            try {
                if (githubAuth.signedInUserIdFlow.first() != accountId) return@launch
                if (entry != null && entry.id.isBlank()) {
                    _workspace.update { it?.copy(errorMessage = context.getString(failure)) }
                    return@launch
                }
                val result = fetch()
                ensureActive()
                if (githubAuth.signedInUserIdFlow.first() == accountId) onLoaded(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                _workspace.update { it?.copy(errorMessage = e.message ?: context.getString(failure)) }
                AppLogger.e(TAG, "创作者中心请求失败", e)
            } finally {
                if (isActive) {
                    _workspace.update { it?.copy(isLoading = false, isRefreshing = false) }
                }
            }
        }
    }

    class Factory(
        private val context: Context,
        private val kind: UnifiedMarketManageKind
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(UnifiedMarketManageViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return UnifiedMarketManageViewModel(context, kind) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }

    companion object {
        private const val TAG = "UnifiedMarketManageViewModel"
    }
}


