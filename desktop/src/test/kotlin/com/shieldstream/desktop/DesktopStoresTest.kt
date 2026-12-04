package com.shieldstream.desktop

import com.shieldstream.desktop.data.DesktopCatalogService
import com.shieldstream.desktop.data.DesktopCategoryFilterSelection
import com.shieldstream.desktop.data.DesktopCoverStore
import com.shieldstream.desktop.data.DesktopMyListStore
import com.shieldstream.desktop.data.DesktopSettingsStore
import com.shieldstream.desktop.data.DesktopSkipStore
import com.shieldstream.desktop.data.DesktopWatchProgressStore
import com.shieldstream.desktop.data.SkipRange
import com.shieldstream.desktop.player.DesktopHlsProxy
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopStoresTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleItem(id: String = "123", type: MediaType = MediaType.TV) = CatalogItem(
        id = id,
        imdbId = null,
        type = type,
        title = "Test Show",
        overview = "Overview",
        posterUrl = "https://example.com/p.jpg",
        backdropUrl = "https://example.com/b.jpg",
        year = 2025,
        rating = 8.5f,
        genres = listOf("剧情"),
    )

    @Test
    fun `watch progress store saves, resumes, and removes continue watching items`() {
        val file = File(tempFolder.root, "progress.json")
        val store = DesktopWatchProgressStore(file)
        val item = sampleItem()

        store.saveProgress(item, season = 1, episode = 2, episodeTitle = "Ep 2", positionMs = 120_000L, durationMs = 2_400_000L)
        assertEquals(1, store.continueWatchingItems().size)
        assertEquals(2, store.latestForItem(item.key)?.episode)

        store.markEpisodeWatched(item, season = 1, episode = 2, episodeTitle = "Ep 2", watched = true)
        assertTrue(store.progressForEpisode(item.key, 1, 2)?.isWatched == true)
        assertEquals(0, store.continueWatchingItems().size)

        store.saveProgress(item, season = 1, episode = 3, episodeTitle = "Ep 3", positionMs = 30_000L, durationMs = 2_400_000L)
        assertEquals(1, store.continueWatchingItems().size)
        store.removeFromContinueWatching(item.key)
        assertTrue(store.continueWatchingItems().isEmpty())
    }

    @Test
    fun `my list store toggles and persists items`() {
        val file = File(tempFolder.root, "mylist.json")
        val store = DesktopMyListStore(file)
        val item = sampleItem("456", MediaType.MOVIE)

        assertTrue(store.toggle(item))
        assertTrue(store.contains(item.key))

        val reloaded = DesktopMyListStore(file)
        assertTrue(reloaded.contains(item.key))

        assertFalse(reloaded.toggle(item))
        assertFalse(reloaded.contains(item.key))
    }

    @Test
    fun `settings, cover, and skip stores persist changes`() {
        val settingsFile = File(tempFolder.root, "settings.json")
        val settings = DesktopSettingsStore(settingsFile)
        settings.addSearchHistory("三体")
        settings.addSearchHistory("庆余年")
        settings.addSearchHistory("三体")
        assertEquals(listOf("三体", "庆余年"), settings.state.value.searchHistory)

        val reloadedSettings = DesktopSettingsStore(settingsFile)
        assertEquals(listOf("三体", "庆余年"), reloadedSettings.state.value.searchHistory)

        val coverStore = DesktopCoverStore(File(tempFolder.root, "covers.json"))
        coverStore.put(99, "https://img.doubanio.com/l_ratio_poster/99.jpg")
        assertEquals("https://img.doubanio.com/l_ratio_poster/99.jpg", coverStore.get(99))

        val skipStore = DesktopSkipStore(File(tempFolder.root, "skip.json"))
        skipStore.set("TV_123", SkipRange(introSeconds = 90, outroSeconds = 120))
        assertEquals(90, skipStore.get("TV_123").introSeconds)
        skipStore.set("TV_123", SkipRange(0, 0))
        assertEquals(0, skipStore.get("TV_123").introSeconds)
    }

    @Test
    fun `category filter selection builds expected douban tags`() {
        val sel = DesktopCategoryFilterSelection()
            .toggleRegion("日本")
            .toggleGenre("悬疑")
            .toggleGenre("科幻")
            .toggleEra("2025")
        assertTrue(sel.isActive)
        assertEquals("日本,悬疑,科幻,2025", sel.toDoubanTags())
        assertNull(sel.toggleRegion("日本").region)
    }

    @Test
    fun `hls proxy rewrites master and segment playlists to loopback`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000
            3000k/hls/mixed.m3u8
        """.trimIndent()
        val rewrittenMaster = DesktopHlsProxy.rewritePlaylist(
            master,
            "https://vip.dytt-film.com/20250304/10861_a4267159/index.m3u8",
            18080,
        )
        assertTrue(rewrittenMaster.contains("http://127.0.0.1:18080/hls.m3u8?u="))
        assertTrue(rewrittenMaster.contains("mixed.m3u8"))

        val media = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="enc.key"
            #EXTINF:4.0,
            seg001.ts
            #EXTINF:4.0,
            seg002.ts
            #EXTINF:4.0,
            seg003.ts
        """.trimIndent()
        val rewrittenMedia = DesktopHlsProxy.rewritePlaylist(
            media,
            "https://vip.dytt-film.com/20250304/10861_a4267159/3000k/hls/mixed.m3u8",
            18080,
        )
        assertTrue(rewrittenMedia.contains("""URI="http://127.0.0.1:18080/seg?u="""))
        assertTrue(rewrittenMedia.contains("http://127.0.0.1:18080/seg?u="))
        assertEquals(
            "https://vip.dytt-film.com/20250304/10861_a4267159/3000k/hls/seg002.ts",
            DesktopHlsProxy.nextSegmentFor("https://vip.dytt-film.com/20250304/10861_a4267159/3000k/hls/seg001.ts"),
        )
        assertEquals(
            "https://vip.dytt-film.com/20250304/10861_a4267159/3000k/hls/seg003.ts",
            DesktopHlsProxy.nextSegmentFor("https://vip.dytt-film.com/20250304/10861_a4267159/3000k/hls/seg002.ts"),
        )
        assertNull(DesktopHlsProxy.nextSegmentFor("https://vip.dytt-film.com/20250304/10861_a4267159/3000k/hls/seg003.ts"))
    }

    @Test
    fun `continue watching separates tv dramas from anime`() {
        val file = File(tempFolder.root, "progress_filter.json")
        val store = DesktopWatchProgressStore(file)
        val liveDrama = sampleItem("100", MediaType.TV).copy(title = "庆余年", genres = listOf("剧情", "古装"))
        val animeShow = sampleItem("200", MediaType.TV).copy(title = "凡人修仙传", genres = listOf("动画", "奇幻"))
        val liveMovie = sampleItem("300", MediaType.MOVIE).copy(title = "流浪地球", genres = listOf("科幻"))

        store.saveProgress(liveDrama, season = 1, episode = 1, episodeTitle = "Ep 1", positionMs = 60_000L, durationMs = 2_400_000L)
        store.saveProgress(animeShow, season = 1, episode = 2, episodeTitle = "Ep 2", positionMs = 90_000L, durationMs = 1_200_000L)
        store.saveProgress(liveMovie, season = null, episode = null, episodeTitle = null, positionMs = 120_000L, durationMs = 7_200_000L)

        val entries = store.continueWatchingItems()
        val isAnime = { item: CatalogItem -> DesktopCatalogService.hasAnimeGenre(item.genres) }

        assertEquals(listOf("TV_100"), DesktopCatalogService.filterContinueWatching(entries, HomeFilter.TV, isAnime).map { it.itemKey })
        assertEquals(listOf("TV_200"), DesktopCatalogService.filterContinueWatching(entries, HomeFilter.ANIME, isAnime).map { it.itemKey })
        assertEquals(listOf("MOVIE_300"), DesktopCatalogService.filterContinueWatching(entries, HomeFilter.MOVIES, isAnime).map { it.itemKey })
        assertEquals(3, DesktopCatalogService.filterContinueWatching(entries, HomeFilter.ALL, isAnime).size)
    }
}
