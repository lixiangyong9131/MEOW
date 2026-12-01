package com.shieldstream.tv.home

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.MyListRepository
import com.shieldstream.tv.domain.RequestRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SearchMediaType(
    val filter: HomeFilter,
    @param:StringRes val labelRes: Int,
) {
    TV(HomeFilter.TV, StringsR.string.common_tv_shows),
    MOVIES(HomeFilter.MOVIES, StringsR.string.common_movies),
    ANIME(HomeFilter.ANIME, StringsR.string.common_anime),
}

enum class SearchSort(
    val doubanSort: String,
    @param:StringRes val labelRes: Int,
) {
    POPULAR("U", StringsR.string.home_filter_sort_popular),
    TOP_RATED("S", StringsR.string.home_filter_sort_top_rated),
    LATEST("R", StringsR.string.home_filter_sort_latest),
}

enum class SearchResultFilter(@param:StringRes val labelRes: Int) {
    ALL(StringsR.string.home_search_result_all),
    TV(StringsR.string.common_tv_shows),
    MOVIES(StringsR.string.common_movies),
}

data class SearchFilterState(
    val mediaType: SearchMediaType = SearchMediaType.TV,
    val sort: SearchSort = SearchSort.POPULAR,
    val selection: CategoryFilterSelection = CategoryFilterSelection(),
) {
    val canReset: Boolean
        get() = sort != SearchSort.POPULAR || selection.isActive
}

sealed interface SearchUiState {
    data class Browse(
        val filter: SearchFilterState,
        val items: List<CatalogItem>,
        val isLoading: Boolean = false,
        val isLoadingMore: Boolean = false,
        val canLoadMore: Boolean = false,
        val error: String? = null,
    ) : SearchUiState

    data object Loading : SearchUiState

    /** [locked]: solo en perfiles infantiles, lo que hay que pedir a un adulto; [pending]: claves ya pedidas. */
    data class Results(
        val query: String,
        val items: List<CatalogItem>,
        val locked: List<CatalogItem> = emptyList(),
        val pending: Set<String> = emptySet(),
        val resultFilter: SearchResultFilter = SearchResultFilter.ALL,
        val totalCount: Int = items.size,
    ) : SearchUiState

    data class Empty(val query: String) : SearchUiState
    data class Error(val message: String) : SearchUiState
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val settings: SettingsRepository,
    private val texts: Texts,
    private val requests: RequestRepository,
    private val myList: MyListRepository,
) : ViewModel() {

    val myListKeys: StateFlow<Set<String>> = myList.entries
        .map { entries -> entries.map { "${it.type.name}:${it.id}" }.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun toggleMyList(item: CatalogItem) {
        val adding = !myList.contains(item.type, item.id)
        if (adding) myList.add(item.type, item.id) else myList.remove(item.type, item.id)
        _notice.value = texts.get(
            if (adding) StringsR.string.home_added_to_my_list else StringsR.string.home_removed_from_my_list,
        )
    }

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun consumeNotice() {
        _notice.value = null
    }

    /** Perfil infantil: pide a un adulto un título bloqueado. */
    fun requestTitle(item: CatalogItem) {
        requests.request(item)
        val current = _uiState.value as? SearchUiState.Results
        if (current != null) _uiState.value = current.copy(pending = current.pending + item.key)
        _notice.value = texts.get(StringsR.string.home_request_sent)
    }

    val searchHistory: StateFlow<List<String>> = settings.searchHistory
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _filterState = MutableStateFlow(SearchFilterState())
    val filterState: StateFlow<SearchFilterState> = _filterState.asStateFlow()

    private val _uiState = MutableStateFlow<SearchUiState>(
        SearchUiState.Browse(
            filter = SearchFilterState(),
            items = emptyList(),
            isLoading = true,
        ),
    )
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var filterJob: Job? = null
    private var loadMoreJob: Job? = null
    private var browsePage = 1
    private var browseExhausted = false
    private var lastBrowseFilter: SearchFilterState? = null
    private var lastBrowseItems: List<CatalogItem> = emptyList()
    private var allSearchItems: List<CatalogItem> = emptyList()
    private var activeResultFilter: SearchResultFilter = SearchResultFilter.ALL

    init {
        loadBrowse(_filterState.value, debounceMs = 0L)
    }

    fun selectMediaType(mediaType: SearchMediaType) {
        val current = _filterState.value
        val next = current.copy(
            mediaType = mediaType,
            selection = current.selection.sanitizeFor(mediaType.filter),
        )
        applyFilterChange(next)
    }

    fun selectSort(sort: SearchSort) {
        val current = _filterState.value
        if (current.sort == sort && _query.value.isBlank()) return
        applyFilterChange(current.copy(sort = sort))
    }

    fun toggleGenre(tag: String) {
        val current = _filterState.value
        applyFilterChange(current.copy(selection = current.selection.toggleGenre(tag)))
    }

    fun clearGenres() {
        val current = _filterState.value
        if (current.selection.genres.isEmpty() && _query.value.isBlank()) return
        applyFilterChange(current.copy(selection = current.selection.clearGenres()))
    }

    fun selectRegion(tag: String?) {
        val current = _filterState.value
        applyFilterChange(current.copy(selection = current.selection.toggleRegion(tag)))
    }

    fun selectEra(tag: String?) {
        val current = _filterState.value
        applyFilterChange(current.copy(selection = current.selection.toggleEra(tag)))
    }

    fun resetFilters() {
        val current = _filterState.value
        applyFilterChange(
            current.copy(
                sort = SearchSort.POPULAR,
                selection = CategoryFilterSelection(),
            ),
        )
    }

    fun retryBrowse() {
        loadBrowse(_filterState.value, debounceMs = 0L)
    }

    fun loadMoreFiltered() {
        val currentBrowse = _uiState.value as? SearchUiState.Browse ?: return
        if (currentBrowse.isLoading || currentBrowse.isLoadingMore || browseExhausted || !currentBrowse.canLoadMore) return
        val nextPage = browsePage + 1
        if (nextPage > MAX_FILTER_PAGES) {
            browseExhausted = true
            _uiState.value = currentBrowse.copy(canLoadMore = false)
            return
        }
        val activeFilter = currentBrowse.filter
        _uiState.value = currentBrowse.copy(isLoadingMore = true)
        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            val extra = runCatching {
                catalogRepository.browseCategoryFilter(
                    filter = activeFilter.mediaType.filter,
                    tag = activeFilter.selection.toDoubanTags(),
                    sort = activeFilter.sort.doubanSort,
                    page = nextPage,
                )
            }.getOrDefault(emptyList())

            if (_query.value.isNotBlank() || _filterState.value != activeFilter) return@launch
            val latestBrowse = _uiState.value as? SearchUiState.Browse ?: return@launch
            if (extra.isEmpty()) {
                browseExhausted = true
                _uiState.value = latestBrowse.copy(isLoadingMore = false, canLoadMore = false)
            } else {
                browsePage = nextPage
                val merged = (latestBrowse.items + extra).distinctBy { it.key }
                lastBrowseFilter = activeFilter
                lastBrowseItems = merged
                val hasMore = nextPage < MAX_FILTER_PAGES && merged.size > latestBrowse.items.size
                if (!hasMore) browseExhausted = true
                _uiState.value = latestBrowse.copy(
                    items = merged,
                    isLoadingMore = false,
                    canLoadMore = hasMore,
                )
            }
        }
    }

    private fun applyFilterChange(next: SearchFilterState) {
        searchJob?.cancel()
        loadMoreJob?.cancel()
        val hadQuery = _query.value.isNotEmpty()
        if (hadQuery) {
            _query.value = ""
            allSearchItems = emptyList()
            activeResultFilter = SearchResultFilter.ALL
        }
        _filterState.value = next
        loadBrowse(next, debounceMs = if (hadQuery) 0L else FILTER_DEBOUNCE_MS)
    }

    private fun loadBrowse(filter: SearchFilterState, debounceMs: Long) {
        filterJob?.cancel()
        loadMoreJob?.cancel()
        val preservedItems = (_uiState.value as? SearchUiState.Browse)?.items
            ?: lastBrowseItems.takeIf { lastBrowseFilter == filter }
            ?: emptyList()
        _uiState.value = SearchUiState.Browse(
            filter = filter,
            items = preservedItems,
            isLoading = true,
            isLoadingMore = false,
            canLoadMore = false,
            error = null,
        )
        filterJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            val result = runCatching {
                catalogRepository.browseCategoryFilter(
                    filter = filter.mediaType.filter,
                    tag = filter.selection.toDoubanTags(),
                    sort = filter.sort.doubanSort,
                    page = 1,
                )
            }
            if (_query.value.isNotBlank() || _filterState.value != filter) return@launch
            result
                .onSuccess { items ->
                    browsePage = 1
                    browseExhausted = items.isEmpty()
                    lastBrowseFilter = filter
                    lastBrowseItems = items
                    _uiState.value = SearchUiState.Browse(
                        filter = filter,
                        items = items,
                        isLoading = false,
                        isLoadingMore = false,
                        canLoadMore = items.isNotEmpty(),
                        error = null,
                    )
                }
                .onFailure { e ->
                    _uiState.value = SearchUiState.Browse(
                        filter = filter,
                        items = emptyList(),
                        isLoading = false,
                        isLoadingMore = false,
                        canLoadMore = false,
                        error = e.message ?: texts.get(StringsR.string.home_search_error),
                    )
                }
        }
    }

    fun selectHistoryQuery(term: String) = setQuery(term, immediate = true)

    fun removeHistoryQuery(term: String) {
        viewModelScope.launch { settings.removeSearchHistory(term) }
    }

    fun clearHistory() {
        viewModelScope.launch { settings.clearSearchHistory() }
    }

    fun selectResultFilter(filter: SearchResultFilter) {
        if (activeResultFilter == filter) return
        activeResultFilter = filter
        val current = _uiState.value as? SearchUiState.Results ?: return
        _uiState.value = current.copy(
            items = filterSearchItems(allSearchItems, filter),
            resultFilter = filter,
        )
    }

    fun clear() = setQuery("")

    fun setQuery(value: String, immediate: Boolean = false) {
        _query.value = value
        searchJob?.cancel()
        val q = value.trim()
        // A single Chinese character is a valid query ("谷" -> 211 CMS hits),
        // whereas a single Latin letter is not worth a round-trip.
        val minLen = if (PinyinEngine.hasChinese(q)) 1 else 2
        if (q.length < minLen) {
            allSearchItems = emptyList()
            activeResultFilter = SearchResultFilter.ALL
            val activeFilter = _filterState.value
            if (lastBrowseFilter == activeFilter && lastBrowseItems.isNotEmpty()) {
                _uiState.value = SearchUiState.Browse(
                    filter = activeFilter,
                    items = lastBrowseItems,
                    isLoading = false,
                    isLoadingMore = false,
                    canLoadMore = !browseExhausted && browsePage < MAX_FILTER_PAGES,
                    error = null,
                )
            } else {
                loadBrowse(activeFilter, debounceMs = 0L)
            }
            return
        }
        filterJob?.cancel()
        loadMoreJob?.cancel()
        activeResultFilter = SearchResultFilter.ALL
        searchJob = viewModelScope.launch {
            if (!immediate) delay(SEARCH_DEBOUNCE_MS)
            _uiState.value = SearchUiState.Loading
            runCatching {
                coroutineScope {
                    val allowed = async { catalogRepository.search(q) }
                    val outside = async { runCatching { catalogRepository.searchOutsideKids(q) }.getOrDefault(emptyList()) }
                    allowed.await() to outside.await()
                }
            }
                .onSuccess { (allowed, outside) ->
                    // Lo que un adulto ya aprobó deja de estar bloqueado.
                    val (approved, locked) = outside.partition { requests.isApproved(it) }
                    val items = (allowed + approved).distinctBy { it.key }
                    allSearchItems = items
                    if (items.isEmpty() && locked.isEmpty()) {
                        _uiState.value = SearchUiState.Empty(q)
                    } else {
                        viewModelScope.launch { settings.addSearchHistory(q) }
                        _uiState.value = SearchUiState.Results(
                            query = q,
                            items = filterSearchItems(items, activeResultFilter),
                            locked = locked,
                            pending = locked.filter(requests::isPending).map { it.key }.toSet(),
                            resultFilter = activeResultFilter,
                            totalCount = items.size,
                        )
                    }
                }
                .onFailure { e -> _uiState.value = SearchUiState.Error(e.message ?: texts.get(StringsR.string.home_search_error)) }
        }
    }

    private fun filterSearchItems(items: List<CatalogItem>, filter: SearchResultFilter): List<CatalogItem> = when (filter) {
        SearchResultFilter.ALL -> items
        SearchResultFilter.TV -> items.filter { it.type == MediaType.TV }
        SearchResultFilter.MOVIES -> items.filter { it.type == MediaType.MOVIE }
    }

    private companion object {
        const val FILTER_DEBOUNCE_MS = 260L
        const val SEARCH_DEBOUNCE_MS = 450L
        const val MAX_FILTER_PAGES = 5
    }
}
