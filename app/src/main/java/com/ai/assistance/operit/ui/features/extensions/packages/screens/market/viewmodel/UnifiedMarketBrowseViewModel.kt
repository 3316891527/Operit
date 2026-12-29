package com.ai.assistance.operit.ui.features.extensions.packages.screens.market.viewmodel

import com.ai.assistance.operit.core.tools.packTool.install.packageErrorSummary
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.data.api.MarketStatsApiService
import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2ManifestCategory
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketEntryInstallController
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketInstallProgress
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketInstallStateStore
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketLocalInstallState
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketSortOption
import com.ai.assistance.operit.ui.features.extensions.packages.market.declaresMarketApi2
import com.ai.assistance.operit.ui.features.extensions.packages.market.resolveMarketLocalInstallStates
import com.ai.assistance.operit.ui.features.extensions.packages.market.toRankMetric
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class UnifiedMarketListScope {
    ALL,
    TYPE,
    CATEGORY,
    TYPE_CATEGORY
}

data class UnifiedMarketBrowseScope(
    val kind: UnifiedMarketListScope,
    val categoryId: String = "",
    val type: String = ""
) {
    companion object {
        val All = UnifiedMarketBrowseScope(kind = UnifiedMarketListScope.ALL)

        fun type(type: String): UnifiedMarketBrowseScope {
            return UnifiedMarketBrowseScope(
                kind = UnifiedMarketListScope.TYPE,
                type = type
            )
        }

        fun category(categoryId: String): UnifiedMarketBrowseScope {
            return UnifiedMarketBrowseScope(
                kind = UnifiedMarketListScope.CATEGORY,
                categoryId = categoryId
            )
        }

        fun typeCategory(type: String, categoryId: String): UnifiedMarketBrowseScope {
            return UnifiedMarketBrowseScope(
                kind = UnifiedMarketListScope.TYPE_CATEGORY,
                categoryId = categoryId,
                type = type
            )
        }
    }
}

class UnifiedMarketBrowseViewModel(
    private val context: Context,
    private val browseScope: UnifiedMarketBrowseScope
) : ViewModel() {
    private val marketApiService = MarketStatsApiService()
    private val installController = MarketEntryInstallController(context, marketApiService)
    private val packageManager =
        PackageManager.getInstance(context.applicationContext, AIToolHandler.getInstance(context.applicationContext))

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _hasMore = MutableStateFlow(false)
    val hasMore: StateFlow<Boolean> = _hasMore.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    val installStates: StateFlow<Map<String, MarketInstallProgress>> = MarketInstallStateStore.installStates
    private val _localInstallStates = MutableStateFlow<Map<String, MarketLocalInstallState>>(emptyMap())
    val localInstallStates: StateFlow<Map<String, MarketLocalInstallState>> = _localInstallStates.asStateFlow()
    private val _searchQuery = MutableStateFlow("")

    private val _sortOption = MutableStateFlow(MarketSortOption.UPDATED)

    private val _api2Only = MutableStateFlow(false)
    private val _featuredOnly = MutableStateFlow(false)

    private val _entries = MutableStateFlow<List<MarketV2Entry>>(emptyList())
    private val _manifestLoading = MutableStateFlow(false)
    val manifestLoading = _manifestLoading.asStateFlow()
    private val _complete = MutableStateFlow(false)
    val complete = _complete.asStateFlow()
    private var pageJob: Job? = null
    private val _categories = MutableStateFlow<List<MarketV2ManifestCategory>>(emptyList())
    val categories: StateFlow<List<MarketV2ManifestCategory>> = _categories.asStateFlow()

    // 只在恢复列表时读取，滚动过程不触发整个市场页面重组。
    var scrollPosition = 0 to 0
        private set

    val entries: StateFlow<List<MarketV2Entry>> =
        combine(_entries, _searchQuery, _featuredOnly, _api2Only) { entries, query, featuredOnly, api2Only ->
            val trimmedQuery = query.trim()
            var filtered = if (api2Only) entries.filter { it.declaresMarketApi2() } else entries
            if (!trimmedQuery.isBlank()) {
                filtered = filtered.filter { entry ->
                    entry.title.contains(trimmedQuery, ignoreCase = true) ||
                        entry.description.contains(trimmedQuery, ignoreCase = true) ||
                        entry.detail.contains(trimmedQuery, ignoreCase = true) ||
                        entry.categoryId.contains(trimmedQuery, ignoreCase = true) ||
                        entry.type.contains(trimmedQuery, ignoreCase = true) ||
                        entry.publisherLogin().contains(trimmedQuery, ignoreCase = true)
                }
            }
            if (featuredOnly) {
                filtered = filtered.filter { it.featured }
            }
            filtered
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private var currentPage = 1
    private var totalPages = 1
    private var hasLoadedEntries = false
    /** 筛选条件来自市场页，切换范围只在排序已改变时重新取第一页。 */
    fun browse(option: MarketSortOption, query: String, featured: Boolean, api2Only: Boolean = false) {
        _api2Only.value = api2Only
        _searchQuery.value = query
        _featuredOnly.value = featured
        if (option != _sortOption.value) {
            _sortOption.value = option
            scrollPosition = 0 to 0
            loadEntries()
        } else if (!hasLoadedEntries && !_isLoading.value) {
            loadEntries()
        }
    }

    fun refreshInstalled() {
        if (hasLoadedEntries && !(_isLoading.value || _isLoadingMore.value)) {
            viewModelScope.launch { refreshLocalInstallStates(_entries.value) }
        }
    }

    fun loadManifest() {
        if (_manifestLoading.value) return
        viewModelScope.launch {
            _manifestLoading.value = true
            try {
                marketApiService.getManifest().fold(
                    onSuccess = { manifest ->
                        _categories.value = manifest.categories.filter { it.id.isNotBlank() }
                    },
                    onFailure = { error ->
                        _errorMessage.value = error.message ?: "Failed to load market manifest"
                        AppLogger.e(TAG, "Failed to load market manifest", error)
                    }
                )
            } finally {
                _manifestLoading.value = false
            }
        }
    }

    fun loadEntries() {
        // 刷新和切换排序取消旧分页，避免迟到的响应混进新的结果集。
        pageJob?.cancel()
        pageJob = viewModelScope.launch {
            _complete.value = false
            _isLoading.value = true
            _isLoadingMore.value = false
            _hasMore.value = false
            _errorMessage.value = null
            currentPage = 1
            totalPages = 1

            try {
                val result = loadPage(page = 1)
                if (!isActive) return@launch
                result.fold(
                    onSuccess = { page ->
                        currentPage = page.page
                        totalPages = page.totalPages.coerceAtLeast(1)
                        val loadedEntries = page.items.map { it.entry }.distinctBy { it.id }.orderedForCurrentSort()
                        _entries.value = loadedEntries
                        refreshLocalInstallStates(loadedEntries)
                        _hasMore.value = currentPage < totalPages
                        _complete.value = currentPage == totalPages && loadedEntries.size == page.totalItems
                    },
                    onFailure = { error ->
                        _entries.value = emptyList()
                        _hasMore.value = false
                        _errorMessage.value = error.message ?: "Failed to load market list"
                        AppLogger.e(TAG, "Failed to load market list", error)
                    }
                )
            } finally {
                if (isActive) {
                    hasLoadedEntries = true
                    _isLoading.value = false
                }
            }
        }
    }

    fun updateListScrollPosition(index: Int, offset: Int) {
        scrollPosition = index to offset
    }

    fun loadMoreEntries() {
        if (_isLoading.value || _isLoadingMore.value || !_hasMore.value) {
            return
        }

        pageJob = viewModelScope.launch {
            _isLoadingMore.value = true
            try {
                val requested = currentPage + 1
                val result = loadPage(page = requested).mapCatching { page ->
                    check(page.page == requested) { "Unexpected market page: ${page.page}" }
                    page
                }
                if (!isActive) return@launch
                result.fold(
                    onSuccess = { page ->
                        currentPage = page.page
                        totalPages = page.totalPages.coerceAtLeast(1)
                        val loadedEntries =
                            (_entries.value + page.items.map { it.entry })
                                .distinctBy { it.id }
                                .orderedForCurrentSort()
                        _entries.value = loadedEntries
                        refreshLocalInstallStates(loadedEntries)
                        _hasMore.value = currentPage < totalPages
                        _complete.value = currentPage == totalPages && loadedEntries.size == page.totalItems
                    },
                    onFailure = { error ->
                        _hasMore.value = false
                        _errorMessage.value = error.message ?: "Failed to load more market entries"
                        AppLogger.e(TAG, "Failed to load more market entries", error)
                    }
                )
            } finally {
                if (isActive) _isLoadingMore.value = false
            }
        }
    }

    fun installEntry(entry: MarketV2Entry) {
        val entryId = entry.id.trim()
        if (!MarketInstallStateStore.start(entryId)) return
        viewModelScope.launch {
            _errorMessage.value = null
            try {
                installController.install(entry) { stage, transfer ->
                    MarketInstallStateStore.update(entryId, stage, transfer)
                }
            } catch (e: Exception) {
                _errorMessage.value = packageErrorSummary(e.message)
                    ?: context.getString(com.ai.assistance.operit.R.string.package_import_failed)
                AppLogger.e(TAG, "Failed to install market entry ${entry.id}", e)
            } finally {
                try {
                    refreshLocalInstallStates(_entries.value)
                } finally {
                    MarketInstallStateStore.finish(entryId)
                }
            }
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    private suspend fun loadPage(page: Int) =
        when (browseScope.kind) {
            UnifiedMarketListScope.ALL ->
                marketApiService.getAllRankPage(
                    metric = _sortOption.value.toRankMetric(),
                    page = page
                )

            UnifiedMarketListScope.TYPE ->
                marketApiService.getTypeRankPage(
                    type = browseScope.type,
                    metric = _sortOption.value.toRankMetric(),
                    page = page
                )

            UnifiedMarketListScope.CATEGORY ->
                marketApiService.getCategoryRankPage(
                    categoryId = browseScope.categoryId,
                    metric = _sortOption.value.toRankMetric(),
                    page = page
                )

            UnifiedMarketListScope.TYPE_CATEGORY ->
                marketApiService.getTypedCategoryRankPage(
                    type = browseScope.type,
                    categoryId = browseScope.categoryId,
                    metric = _sortOption.value.toRankMetric(),
                    page = page
                )
        }

    private suspend fun refreshLocalInstallStates(entries: List<MarketV2Entry>) {
        if (entries.isEmpty()) {
            _localInstallStates.value = emptyMap()
            return
        }
        val resolved = withContext(Dispatchers.IO) {
            resolveMarketLocalInstallStates(context.applicationContext, packageManager, entries)
        }
        if (_entries.value == entries) _localInstallStates.value = resolved
    }

    class Factory(
        private val context: Context,
        private val browseScope: UnifiedMarketBrowseScope
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(UnifiedMarketBrowseViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return UnifiedMarketBrowseViewModel(context, browseScope) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }

    companion object {
        private const val TAG = "UnifiedMarketBrowseVM"
    }

    private fun List<MarketV2Entry>.orderedForCurrentSort(): List<MarketV2Entry> {
        return when (_sortOption.value) {
            MarketSortOption.UPDATED -> sortedByDescending { it.updatedTimestamp() }
            MarketSortOption.DOWNLOADS -> sortedByDescending { it.stats?.downloads ?: it.downloadCount.takeIf { count -> count > 0 } ?: it.downloads }
            MarketSortOption.LIKES -> sortedByDescending { it.likeCount() }
        }
    }
}

private fun MarketV2Entry.publisherLogin(): String {
    return publisher?.login?.ifBlank { author?.login.orEmpty() }
        ?.ifBlank { publisherId.removePrefix("gh_").ifBlank { authorId.removePrefix("gh_") } }
        .orEmpty()
}

private fun MarketV2Entry.updatedTimestamp(): String {
    return updatedAt ?: publishedAt ?: createdAt.orEmpty()
}

private fun MarketV2Entry.likeCount(): Int {
    return stats?.likes ?: reactions.sumOf { reaction ->
        val key = reaction.reaction.ifBlank { reaction.content }
        if (key == "+1" || key.equals("like", ignoreCase = true)) reaction.total.coerceAtLeast(1) else 0
    }
}
