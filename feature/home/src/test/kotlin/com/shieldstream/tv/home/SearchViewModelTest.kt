package com.shieldstream.tv.home

import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.MyListEntry
import com.shieldstream.tv.domain.MyListRepository
import com.shieldstream.tv.domain.RequestRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.strings.Texts
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private fun testItem(id: String, type: MediaType = MediaType.TV, title: String = "Title $id") = CatalogItem(
        id = id,
        imdbId = null,
        type = type,
        title = title,
        overview = "",
        posterUrl = "https://img.test/$id.jpg",
        backdropUrl = null,
        year = 2026,
        rating = 8.5f,
    )

    private fun createViewModel(
        catalog: CatalogRepository,
        historyFlow: MutableStateFlow<List<String>> = MutableStateFlow(emptyList()),
    ): SearchViewModel {
        val settings = mockk<SettingsRepository>(relaxed = true) {
            every { searchHistory } returns historyFlow
            coEvery { addSearchHistory(any()) } coAnswers {
                val q = firstArg<String>().trim()
                if (q.isNotEmpty()) {
                    historyFlow.value = listOf(q) + historyFlow.value.filterNot { it.equals(q, ignoreCase = true) }
                }
            }
            coEvery { clearSearchHistory() } coAnswers { historyFlow.value = emptyList() }
        }
        return SearchViewModel(
            catalogRepository = catalog,
            settings = settings,
            texts = mockk<Texts>(relaxed = true),
            requests = mockk<RequestRepository>(relaxed = true),
            myList = mockk<MyListRepository>(relaxed = true),
        )
    }

    @Test
    fun `search results support local media filtering and record search history`() = runTest {
        val historyFlow = MutableStateFlow(emptyList<String>())
        val tvHit = testItem("tv-10", MediaType.TV, "庆余年")
        val movieHit = testItem("mv-20", MediaType.MOVIE, "庆余年之帝王业")
        val catalog = mockk<CatalogRepository>(relaxed = true) {
            coEvery { browseCategoryFilter(any(), any(), any(), any()) } returns emptyList()
            coEvery { search("庆余年") } returns listOf(tvHit, movieHit)
            coEvery { searchOutsideKids("庆余年") } returns emptyList()
        }
        val viewModel = createViewModel(catalog, historyFlow)
        advanceUntilIdle()

        viewModel.setQuery("庆余年")
        advanceUntilIdle()

        val allState = viewModel.uiState.value as SearchUiState.Results
        assertEquals(2, allState.totalCount)
        assertEquals(listOf("tv-10", "mv-20"), allState.items.map { it.id })
        assertEquals(listOf("庆余年"), viewModel.searchHistory.value)

        // Switching result filter narrows items in memory without re-querying network
        viewModel.selectResultFilter(SearchResultFilter.TV)
        val tvOnly = viewModel.uiState.value as SearchUiState.Results
        assertEquals(SearchResultFilter.TV, tvOnly.resultFilter)
        assertEquals(listOf("tv-10"), tvOnly.items.map { it.id })
        assertEquals(2, tvOnly.totalCount)

        viewModel.selectResultFilter(SearchResultFilter.MOVIES)
        val movieOnly = viewModel.uiState.value as SearchUiState.Results
        assertEquals(listOf("mv-20"), movieOnly.items.map { it.id })
        coVerify(exactly = 1) { catalog.search("庆余年") }

        viewModel.clear()
        advanceUntilIdle()
        viewModel.selectHistoryQuery("庆余年")
        advanceUntilIdle()
        assertEquals("庆余年", viewModel.query.value)
        coVerify(exactly = 2) { catalog.search("庆余年") }

        viewModel.clearHistory()
        advanceUntilIdle()
        assertTrue(viewModel.searchHistory.value.isEmpty())
    }

    @Test
    fun `initializes with TV popular browse results and updates live on filter changes`() = runTest {
        val tvHot = listOf(testItem("tv-1", MediaType.TV, "Hot TV"))
        val tvHotPage2 = listOf(testItem("tv-2", MediaType.TV, "Hot TV 2"))
        val koreanMystery = listOf(testItem("kr-1", MediaType.TV, "Signal"))
        val movieTop = listOf(testItem("mv-1", MediaType.MOVIE, "Top Movie"))
        val animeTop = listOf(testItem("an-1", MediaType.TV, "Frieren"))
        val catalog = mockk<CatalogRepository>(relaxed = true) {
            coEvery { browseCategoryFilter(HomeFilter.TV, "", "U", 1) } returns tvHot
            coEvery { browseCategoryFilter(HomeFilter.TV, "", "U", 2) } returns tvHotPage2
            coEvery { browseCategoryFilter(HomeFilter.TV, "韩国,悬疑", "U", 1) } returns koreanMystery
            coEvery { browseCategoryFilter(HomeFilter.MOVIES, "悬疑", "S", 1) } returns movieTop
            coEvery { browseCategoryFilter(HomeFilter.ANIME, "", "U", 1) } returns animeTop
        }
        val viewModel = createViewModel(catalog)
        advanceUntilIdle()

        val initial = viewModel.uiState.value as SearchUiState.Browse
        assertEquals(SearchMediaType.TV, initial.filter.mediaType)
        assertEquals(SearchSort.POPULAR, initial.filter.sort)
        assertEquals(listOf("tv-1"), initial.items.map { it.id })
        assertTrue(initial.canLoadMore)

        viewModel.loadMoreFiltered()
        advanceUntilIdle()
        val paged = viewModel.uiState.value as SearchUiState.Browse
        assertEquals(listOf("tv-1", "tv-2"), paged.items.map { it.id })

        viewModel.selectRegion("韩国")
        viewModel.toggleGenre("悬疑")
        advanceUntilIdle()

        val filtered = viewModel.uiState.value as SearchUiState.Browse
        assertEquals("韩国,悬疑", filtered.filter.selection.toDoubanTags())
        assertEquals(listOf("kr-1"), filtered.items.map { it.id })

        // Switching to MOVIES + TOP_RATED drops TV-only region? 韩国 is valid in MOVIES too,
        // while 脱口秀 (TV-only) is dropped when switching to MOVIES.
        viewModel.toggleGenre("脱口秀")
        viewModel.selectRegion(null)
        viewModel.selectSort(SearchSort.TOP_RATED)
        viewModel.selectMediaType(SearchMediaType.MOVIES)
        advanceUntilIdle()

        val movieState = viewModel.uiState.value as SearchUiState.Browse
        assertEquals(SearchMediaType.MOVIES, movieState.filter.mediaType)
        assertEquals(setOf("悬疑"), movieState.filter.selection.genres)
        assertEquals(listOf("mv-1"), movieState.items.map { it.id })

        viewModel.selectMediaType(SearchMediaType.ANIME)
        viewModel.resetFilters()
        advanceUntilIdle()

        val animeReset = viewModel.uiState.value as SearchUiState.Browse
        assertEquals(SearchMediaType.ANIME, animeReset.filter.mediaType)
        assertEquals(SearchSort.POPULAR, animeReset.filter.sort)
        assertFalse(animeReset.filter.selection.isActive)
        assertNull(animeReset.filter.selection.region)
        assertEquals(listOf("an-1"), animeReset.items.map { it.id })
    }

    @Test
    fun `keyword search switches to Results and clicking a filter restores Browse`() = runTest {
        val defaultTv = listOf(testItem("tv-1", MediaType.TV, "Default TV"))
        val searchHits = listOf(testItem("hit-1", MediaType.MOVIE, "沙丘"))
        val comedyTv = listOf(testItem("com-1", MediaType.TV, "喜剧剧集"))
        val catalog = mockk<CatalogRepository>(relaxed = true) {
            coEvery { browseCategoryFilter(HomeFilter.TV, "", "U", 1) } returns defaultTv
            coEvery { browseCategoryFilter(HomeFilter.TV, "喜剧", "U", 1) } returns comedyTv
            coEvery { search("沙丘") } returns searchHits
            coEvery { searchOutsideKids("沙丘") } returns emptyList()
        }
        val viewModel = createViewModel(catalog)
        advanceUntilIdle()

        viewModel.setQuery("沙丘")
        advanceUntilIdle()
        val searchState = viewModel.uiState.value as SearchUiState.Results
        assertEquals(listOf("hit-1"), searchState.items.map { it.id })

        // Clearing query returns immediately to cached browse results without re-querying
        viewModel.clear()
        advanceUntilIdle()
        val restored = viewModel.uiState.value as SearchUiState.Browse
        assertEquals(listOf("tv-1"), restored.items.map { it.id })
        coVerify(exactly = 1) { catalog.browseCategoryFilter(HomeFilter.TV, "", "U", 1) }

        // Clicking a filter while a search query is active clears query and switches to Browse
        viewModel.setQuery("沙丘")
        advanceUntilIdle()
        viewModel.toggleGenre("喜剧")
        advanceUntilIdle()
        assertEquals("", viewModel.query.value)
        val afterFilter = viewModel.uiState.value as SearchUiState.Browse
        assertEquals(listOf("com-1"), afterFilter.items.map { it.id })
    }

    @Test
    fun `toggleMyList adds and removes item while updating notice`() = runTest {
        val entriesFlow = MutableStateFlow<List<MyListEntry>>(emptyList())
        val myListRepo = mockk<MyListRepository>(relaxed = true) {
            every { entries } returns entriesFlow
            every { contains(MediaType.TV, "tv-9") } answers {
                entriesFlow.value.any { it.type == MediaType.TV && it.id == "tv-9" }
            }
            every { add(MediaType.TV, "tv-9") } answers {
                entriesFlow.value = listOf(MyListEntry(MediaType.TV, "tv-9", 1L))
            }
            every { remove(MediaType.TV, "tv-9") } answers {
                entriesFlow.value = emptyList()
            }
        }
        val catalog = mockk<CatalogRepository>(relaxed = true) {
            coEvery { browseCategoryFilter(any(), any(), any(), any()) } returns emptyList()
        }
        val viewModel = SearchViewModel(
            catalogRepository = catalog,
            settings = mockk<SettingsRepository>(relaxed = true) {
                every { searchHistory } returns MutableStateFlow(emptyList())
            },
            texts = mockk<Texts>(relaxed = true) {
                every { get(any(), *anyVararg()) } returns "ok"
            },
            requests = mockk<RequestRepository>(relaxed = true),
            myList = myListRepo,
        )
        advanceUntilIdle()
        val item = testItem("tv-9", MediaType.TV, "Test Show")

        viewModel.toggleMyList(item)
        advanceUntilIdle()
        assertTrue("TV:tv-9" in viewModel.myListKeys.value)

        viewModel.toggleMyList(item)
        advanceUntilIdle()
        assertFalse("TV:tv-9" in viewModel.myListKeys.value)
    }
}
