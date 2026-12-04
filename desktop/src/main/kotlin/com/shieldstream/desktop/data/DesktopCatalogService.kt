package com.shieldstream.desktop.data

import com.shieldstream.desktop.theme.tr
import com.shieldstream.tv.data.repository.DoubanCatalogCore
import com.shieldstream.tv.data.repository.TmdbImages
import com.shieldstream.tv.data.repository.toCatalogItem
import com.shieldstream.tv.data.repository.toCatalogItemOrNull
import com.shieldstream.tv.data.repository.streams.CmsStreams
import com.shieldstream.tv.domain.CatalogProvider
import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.SourceProvider
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.CatalogDetails
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.CmsSource
import com.shieldstream.tv.model.DeviceOptimization
import com.shieldstream.tv.model.DoubanRatingInfo
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.FeaturedBadge
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.Person
import com.shieldstream.tv.model.PreferredQuality
import com.shieldstream.tv.model.RowStyle
import com.shieldstream.tv.model.Season
import com.shieldstream.tv.model.SourceExclusions
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.model.SubtitleAppearance
import com.shieldstream.tv.model.SubtitlePreference
import com.shieldstream.tv.model.VideoFit
import com.shieldstream.tv.network.NetworkClients
import com.shieldstream.tv.network.dto.TmdbCastDto
import com.shieldstream.tv.network.dto.TmdbDoubanRatingDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class DesktopFilterOption(
    val doubanTag: String,
    val labelZh: String,
    val labelEn: String,
) {
    val label: String get() = tr(labelZh, labelEn)
}

data class DesktopCategoryFilterSelection(
    val genres: Set<String> = emptySet(),
    val region: String? = null,
    val era: String? = null,
    val sort: String = "U",
) {
    val isActive: Boolean get() = genres.isNotEmpty() || region != null || era != null || sort != "U"

    fun toDoubanTags(): String = buildList {
        region?.let { add(it) }
        addAll(genres)
        era?.let { add(it) }
    }.joinToString(",")

    fun toggleGenre(tag: String): DesktopCategoryFilterSelection = copy(
        genres = if (tag in genres) genres - tag else genres + tag,
    )

    fun toggleRegion(tag: String?): DesktopCategoryFilterSelection = copy(
        region = if (tag == null || region == tag) null else tag,
    )

    fun toggleEra(tag: String?): DesktopCategoryFilterSelection = copy(
        era = if (tag == null || era == tag) null else tag,
    )
}

object DesktopCategoryFilters {
    val tvGenres = listOf(
        DesktopFilterOption("喜剧", "喜剧", "Comedy"),
        DesktopFilterOption("爱情", "爱情", "Romance"),
        DesktopFilterOption("悬疑", "悬疑", "Mystery"),
        DesktopFilterOption("犯罪", "犯罪", "Crime"),
        DesktopFilterOption("动作", "动作", "Action"),
        DesktopFilterOption("科幻", "科幻", "Sci-Fi"),
        DesktopFilterOption("奇幻", "奇幻", "Fantasy"),
        DesktopFilterOption("惊悚", "惊悚", "Thriller"),
        DesktopFilterOption("剧情", "剧情", "Drama"),
        DesktopFilterOption("古装", "古装", "Costume"),
        DesktopFilterOption("武侠", "武侠", "Wuxia"),
        DesktopFilterOption("家庭", "家庭", "Family"),
        DesktopFilterOption("真人秀", "真人秀", "Reality"),
    )

    val tvRegions = listOf(
        DesktopFilterOption("中国大陆", "中国大陆", "Mainland"),
        DesktopFilterOption("中国香港", "中国香港", "HK"),
        DesktopFilterOption("中国台湾", "中国台湾", "TW"),
        DesktopFilterOption("美国", "美国", "US"),
        DesktopFilterOption("英国", "英国", "UK"),
        DesktopFilterOption("韩国", "韩国", "Korea"),
        DesktopFilterOption("日本", "日本", "Japan"),
        DesktopFilterOption("泰国", "泰国", "Thailand"),
    )

    val movieGenres = listOf(
        DesktopFilterOption("剧情", "剧情", "Drama"),
        DesktopFilterOption("喜剧", "喜剧", "Comedy"),
        DesktopFilterOption("爱情", "爱情", "Romance"),
        DesktopFilterOption("冷门佳片", "冷门佳片", "Hidden Gems"),
        DesktopFilterOption("悬疑", "悬疑", "Mystery"),
        DesktopFilterOption("犯罪", "犯罪", "Crime"),
        DesktopFilterOption("惊悚", "惊悚", "Thriller"),
        DesktopFilterOption("恐怖", "恐怖", "Horror"),
        DesktopFilterOption("动画", "动画", "Animation"),
        DesktopFilterOption("奇幻", "奇幻", "Fantasy"),
        DesktopFilterOption("冒险", "冒险", "Adventure"),
        DesktopFilterOption("历史", "历史", "History"),
        DesktopFilterOption("战争", "战争", "War"),
        DesktopFilterOption("纪录片", "纪录片", "Documentary"),
    )

    val movieRegions = listOf(
        DesktopFilterOption("华语", "华语", "Chinese"),
        DesktopFilterOption("中国大陆", "中国大陆", "Mainland"),
        DesktopFilterOption("中国香港", "中国香港", "HK"),
        DesktopFilterOption("欧美", "欧美", "Western"),
        DesktopFilterOption("美国", "美国", "US"),
        DesktopFilterOption("韩国", "韩国", "Korea"),
        DesktopFilterOption("日本", "日本", "Japan"),
        DesktopFilterOption("印度", "印度", "India"),
    )

    val animeGenres = listOf(
        DesktopFilterOption("奇幻", "奇幻", "Fantasy"),
        DesktopFilterOption("冒险", "冒险", "Adventure"),
        DesktopFilterOption("科幻", "科幻", "Sci-Fi"),
        DesktopFilterOption("动作", "动作", "Action"),
        DesktopFilterOption("悬疑", "悬疑", "Mystery"),
        DesktopFilterOption("喜剧", "喜剧", "Comedy"),
        DesktopFilterOption("剧情", "剧情", "Drama"),
        DesktopFilterOption("恋爱", "恋爱", "Romance"),
    )

    val animeRegions = listOf(
        DesktopFilterOption("日本", "日本", "Japan"),
        DesktopFilterOption("中国大陆", "中国大陆", "Mainland"),
        DesktopFilterOption("美国", "美国", "US"),
        DesktopFilterOption("欧美", "欧美", "Western"),
    )

    val eras = listOf(
        DesktopFilterOption("2026", "2026", "2026"),
        DesktopFilterOption("2025", "2025", "2025"),
        DesktopFilterOption("2024", "2024", "2024"),
        DesktopFilterOption("2020年代", "2020年代", "2020s"),
        DesktopFilterOption("2010年代", "2010年代", "2010s"),
        DesktopFilterOption("2000年代", "2000年代", "2000s"),
    )

    val sorts = listOf(
        DesktopFilterOption("U", "综合热门", "Popular"),
        DesktopFilterOption("S", "豆瓣高分", "Top Rated"),
        DesktopFilterOption("R", "最新上线", "Latest"),
    )

    fun genresFor(filter: HomeFilter) = when (filter) {
        HomeFilter.TV -> tvGenres
        HomeFilter.MOVIES -> movieGenres
        HomeFilter.ANIME -> animeGenres
        HomeFilter.ALL -> emptyList()
    }

    fun regionsFor(filter: HomeFilter) = when (filter) {
        HomeFilter.TV -> tvRegions
        HomeFilter.MOVIES -> movieRegions
        HomeFilter.ANIME -> animeRegions
        HomeFilter.ALL -> emptyList()
    }
}

private class DesktopSettingsBridge(
    private val store: DesktopSettingsStore,
) : SettingsRepository {
    override val token: Flow<String?> = flowOf(null)
    override suspend fun setToken(token: String?) {}
    override val catalogProvider: Flow<CatalogProvider> = flowOf(CatalogProvider.TMDB)
    override suspend fun setCatalogProvider(provider: CatalogProvider) {}
    override val deviceOptimization: Flow<DeviceOptimization> = flowOf(DeviceOptimization.AUTOMATIC)
    override suspend fun setDeviceOptimization(optimization: DeviceOptimization) {}
    override val maxBufferSeconds: Flow<Int> = flowOf(30)
    override suspend fun setMaxBufferSeconds(seconds: Int) {}
    override val lightweightUi: Flow<Boolean> = flowOf(false)
    override val lightweightUiEnabled: Boolean = false
    override suspend fun setLightweightUi(enabled: Boolean) {}
    override val introAlways: Flow<Boolean> = flowOf(false)
    override val introAlwaysEnabled: Boolean = false
    override suspend fun setIntroAlways(enabled: Boolean) {}
    override val softBackdrops: Flow<Boolean> = flowOf(false)
    override val softBackdropsEnabled: Boolean = false
    override suspend fun setSoftBackdrops(enabled: Boolean) {}
    override val highResBackdrops: Flow<Boolean> = flowOf(false)
    override val highResBackdropsEnabled: Boolean = false
    override suspend fun setHighResBackdrops(enabled: Boolean) {}
    override val seekThumbnails: Flow<Boolean> = flowOf(false)
    override suspend fun setSeekThumbnails(enabled: Boolean) {}
    override val language: AppLanguage = AppLanguage.ES
    override suspend fun setLanguage(language: AppLanguage) {}
    override val spanishFirst: Flow<Boolean> = flowOf(false)
    override suspend fun setSpanishFirst(enabled: Boolean) {}
    override val spanishOnlySources: Flow<Boolean> = flowOf(false)
    override suspend fun setSpanishOnlySources(enabled: Boolean) {}
    override val subtitlePreference: Flow<SubtitlePreference> = flowOf(SubtitlePreference.OFF)
    override suspend fun setSubtitlePreference(preference: SubtitlePreference) {}
    override val subtitleAppearance: Flow<SubtitleAppearance> = flowOf(SubtitleAppearance())
    override suspend fun setSubtitleAppearance(appearance: SubtitleAppearance) {}
    override val experimentalSubtitleSync: Flow<Boolean> = flowOf(false)
    override suspend fun setExperimentalSubtitleSync(enabled: Boolean) {}
    override val matchContentFrameRate: Flow<Boolean> = flowOf(false)
    override suspend fun setMatchContentFrameRate(enabled: Boolean) {}
    override val autoNextEpisode: Flow<Boolean> = store.state.map { it.autoNextEpisode }
    override suspend fun setAutoNextEpisode(enabled: Boolean) {}
    override val autoSkipIntro: Flow<Boolean> = store.state.map { it.autoSkipIntro }
    override suspend fun setAutoSkipIntro(enabled: Boolean) {}
    override val showCast: Flow<Boolean> = flowOf(true)
    override suspend fun setShowCast(enabled: Boolean) {}
    override val preferredQuality: Flow<PreferredQuality> = store.state.map {
        runCatching { PreferredQuality.valueOf(it.preferredQuality) }.getOrDefault(PreferredQuality.FHD)
    }
    override suspend fun setPreferredQuality(quality: PreferredQuality) {}
    override val tracksPanelCard: Flow<Boolean> = flowOf(false)
    override suspend fun setTracksPanelCard(enabled: Boolean) {}
    override val hiddenCategories: Flow<Set<String>> = flowOf(emptySet())
    override suspend fun setHiddenCategories(names: Set<String>) {}
    override val homeRowItemLimit: Flow<Int> = flowOf(SettingsRepository.DEFAULT_HOME_ROW_ITEM_LIMIT)
    override suspend fun setHomeRowItemLimit(limit: Int) {}
    override val sourceProviders: Flow<Set<SourceProvider>> = flowOf(emptySet())
    override suspend fun setSourceProviders(providers: Set<SourceProvider>) {}
    override val sourceExclusions: Flow<SourceExclusions> = flowOf(SourceExclusions())
    override suspend fun setSourceExclusions(exclusions: SourceExclusions) {}
    override val brokenSourceIds: Flow<Set<String>> = flowOf(emptySet())
    override suspend fun markSourceBroken(id: String) {}
    override suspend fun clearBrokenSources() {}
    override val debridService: Flow<DebridService> = flowOf(DebridService.REAL_DEBRID)
    override suspend fun setDebridService(service: DebridService) {}
    override val cmsSources: Flow<List<CmsSource>> = store.state.map { store.cmsSources }
    override suspend fun setCmsSources(sources: List<CmsSource>) {
        store.setCmsSources(sources)
    }
}

class DesktopCatalogService(
    val settingsStore: DesktopSettingsStore,
    val coverStore: DesktopCoverStore,
) {
    private val json = NetworkClients.createJson()
    val okHttpClient = NetworkClients.createOkHttpClient()
    private val doubanApi = NetworkClients.createDoubanApi(okHttpClient, json)
    private val settingsBridge = DesktopSettingsBridge(settingsStore)
    val cmsStreams = CmsStreams(okHttpClient, json, settingsBridge)
    private val douban = DoubanCatalogCore(doubanApi, cmsStreams, coverStore)

    init {
        DesktopImageLoader.init(okHttpClient)
    }

    private val key = "douban"
    private data class CachedEntry<T>(val at: Long, val data: T)

    private val homeCache = ConcurrentHashMap<HomeFilter, CachedEntry<List<CatalogRow>>>()
    private val homeLocks = ConcurrentHashMap<HomeFilter, Mutex>()
    private val featuredCache = ConcurrentHashMap<HomeFilter, CachedEntry<List<FeaturedItem>>>()
    private val detailsCache = ConcurrentHashMap<String, CachedEntry<CatalogDetails>>()
    private val episodesCache = ConcurrentHashMap<String, CachedEntry<List<Episode>>>()
    private val seriesCache = ConcurrentHashMap<String, CachedEntry<List<CatalogItem>>>()
    private val knownAnimeKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun isAnimeItem(item: CatalogItem): Boolean =
        item.key in knownAnimeKeys || hasAnimeGenre(item.genres)

    companion object {
        fun hasAnimeGenre(genres: List<String>): Boolean = genres.any { g ->
            g.contains("动画") || g.contains("动漫") || g.contains("番剧") || g.equals("Animation", ignoreCase = true)
        }

        fun filterContinueWatching(
            entries: List<DesktopWatchProgressEntry>,
            filter: HomeFilter,
            isAnime: (CatalogItem) -> Boolean,
        ): List<DesktopWatchProgressEntry> = entries.filter { entry ->
            val domain = entry.item.toDomain()
            when (filter) {
                HomeFilter.ALL -> true
                HomeFilter.MOVIES -> domain.type == MediaType.MOVIE
                HomeFilter.TV -> domain.type == MediaType.TV && !isAnime(domain)
                HomeFilter.ANIME -> isAnime(domain)
            }
        }
    }

    private class RowSpec(
        val id: String,
        val titleZh: String,
        val titleEn: String,
        val style: RowStyle = RowStyle.POSTER,
        val load: suspend (page: Int) -> List<CatalogItem>,
    ) {
        val title: String get() = tr(titleZh, titleEn)
    }

    private fun rowsFor(filter: HomeFilter): List<RowSpec> = when (filter) {
        HomeFilter.ALL -> listOf(
            RowSpec("top10_movies", "本周热门电影 Top 10", "Top 10 Movies This Week", RowStyle.TOP10) { p ->
                douban.trendingMovies(key, p).results.map { it.toCatalogItem() }
            },
            RowSpec("top10_tv", "本周热门剧集 Top 10", "Top 10 Series This Week", RowStyle.TOP10) { p ->
                douban.trendingTv(key, p).results.map { it.toCatalogItem() }
            },
            RowSpec("now_playing", "院线热映", "Now Playing") { p ->
                douban.nowPlayingMovies(key, page = p).results.map { it.toCatalogItem() }
            },
            RowSpec("top_movies", "豆瓣 Top 250", "Douban Top 250") { p ->
                douban.topRatedMovies(key, page = p).results.map { it.toCatalogItem() }
            },
            RowSpec("top_tv", "高分口碑剧集", "Acclaimed Series") { p ->
                douban.topRatedTv(key, page = p).results.map { it.toCatalogItem() }
            },
        )
        HomeFilter.MOVIES -> listOf(
            RowSpec("m_top10", "本周热门电影 Top 10", "Top 10 Movies", RowStyle.TOP10) { p ->
                douban.trendingMovies(key, p).results.map { it.toCatalogItem() }
            },
            RowSpec("m_now", "院线热映", "Now Playing") { p ->
                douban.nowPlayingMovies(key, page = p).results.map { it.toCatalogItem() }
            },
            RowSpec("m_top", "豆瓣 Top 250", "Douban Top 250") { p ->
                douban.topRatedMovies(key, page = p).results.map { it.toCatalogItem() }
            },
            RowSpec("m_hidden_gems", "冷门佳片", "Hidden Gems") { p ->
                douban.discoverMovieQuery(key, mapOf("douban_tags" to "冷门佳片", "page" to p.toString())).results.map { it.toCatalogItem() }
            },
        )
        HomeFilter.TV -> listOf(
            RowSpec("t_top10", "本周热门剧集 Top 10", "Top 10 Series", RowStyle.TOP10) { p ->
                douban.trendingTv(key, p).results.map { it.toCatalogItem() }
            },
            RowSpec("t_domestic", "热播国产剧", "Chinese Dramas") { p ->
                douban.discoverTvQuery(key, mapOf("with_origin_country" to "CN", "page" to p.toString())).results.map { it.toCatalogItem() }
            },
            RowSpec("t_variety", "热门综艺", "Variety Shows") { p ->
                douban.discoverTvQuery(key, mapOf("douban_collection" to "tv_variety_show", "douban_tags" to "综艺", "page" to p.toString())).results.map { it.toCatalogItem() }
            },
            RowSpec("t_american", "热门美剧", "US Series") { p ->
                douban.discoverTvQuery(key, mapOf("with_origin_country" to "US", "page" to p.toString())).results.map { it.toCatalogItem() }
            },
            RowSpec("t_korean", "热门韩剧", "Korean Series") { p ->
                douban.discoverTvQuery(key, mapOf("with_origin_country" to "KR", "page" to p.toString())).results.map { it.toCatalogItem() }
            },
            RowSpec("t_japanese", "热门日剧", "Japanese Series") { p ->
                douban.discoverTvQuery(key, mapOf("with_origin_country" to "JP", "page" to p.toString())).results.map { it.toCatalogItem() }
            },
            RowSpec("t_top", "高分口碑剧集", "Acclaimed Series") { p ->
                douban.topRatedTv(key, page = p).results.map { it.toCatalogItem() }
            },
        )
        HomeFilter.ANIME -> listOf(
            RowSpec("a_top10", "本周热门动漫 Top 10", "Top 10 Anime", RowStyle.TOP10) { p ->
                douban.discoverTvQuery(key, mapOf("douban_collection" to "tv_animation", "page" to p.toString())).results.map { it.toCatalogItem() }
            },
            RowSpec("a_japanese", "日本新番动画", "Japanese Anime") { p ->
                douban.discoverTvQuery(key, mapOf("with_origin_country" to "JP", "with_genres" to "16", "page" to p.toString())).results.map { it.toCatalogItem() }
            },
            RowSpec("a_chinese", "国产动画", "Chinese Animation") { p ->
                douban.discoverTvQuery(key, mapOf("with_origin_country" to "CN", "with_genres" to "16", "page" to p.toString())).results.map { it.toCatalogItem() }
            },
            RowSpec("a_movies", "动画电影", "Animated Movies") { p ->
                douban.discoverMovieQuery(key, mapOf("with_genres" to "16", "page" to p.toString())).results.map { it.toCatalogItem() }
            },
            RowSpec("a_japanese_top", "高分日本动画", "Top Japanese Anime") { p ->
                douban.discoverTvQuery(key, mapOf("with_origin_country" to "JP", "with_genres" to "16", "sort_by" to "vote_average.desc", "page" to p.toString())).results.map { it.toCatalogItem() }
            },
        )
    }

    fun clearCatalogCache() {
        homeCache.clear()
        featuredCache.clear()
        detailsCache.clear()
        episodesCache.clear()
        seriesCache.clear()
    }

    suspend fun getHome(filter: HomeFilter, forceRefresh: Boolean = false): List<CatalogRow> = withContext(Dispatchers.IO) {
        homeLocks.getOrPut(filter) { Mutex() }.withLock {
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                homeCache[filter]?.takeIf { now - it.at < 20 * 60_000L }?.let { return@withLock it.data }
            }
            val rows = coroutineScope {
                rowsFor(filter).map { spec ->
                    async {
                        runCatching {
                            val items = spec.load(1)
                                .distinctBy { it.type to it.id }
                                .filter { !it.posterUrl.isNullOrBlank() }
                            val limited = if (spec.style == RowStyle.TOP10) items.take(10) else items
                            if (filter == HomeFilter.ANIME) {
                                limited.forEach { knownAnimeKeys += it.key }
                            }
                            CatalogRow(spec.id, spec.title, limited, spec.style)
                        }.getOrNull()
                    }
                }.awaitAll().filterNotNull().filter { it.items.isNotEmpty() }
            }
            if (rows.isNotEmpty()) {
                homeCache[filter] = CachedEntry(System.currentTimeMillis(), rows)
            }
            rows
        }
    }

    suspend fun loadMoreRow(filter: HomeFilter, rowId: String, page: Int): List<CatalogItem> = withContext(Dispatchers.IO) {
        if (page < 2) return@withContext emptyList()
        val spec = rowsFor(filter).firstOrNull { it.id == rowId } ?: return@withContext emptyList()
        if (spec.style == RowStyle.TOP10) return@withContext emptyList()
        runCatching {
            val loaded = spec.load(page)
                .distinctBy { it.type to it.id }
                .filter { !it.posterUrl.isNullOrBlank() }
            if (filter == HomeFilter.ANIME) loaded.forEach { knownAnimeKeys += it.key }
            loaded
        }.getOrDefault(emptyList())
    }

    suspend fun getFeatured(filter: HomeFilter, forceRefresh: Boolean = false): List<FeaturedItem> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            featuredCache[filter]?.takeIf { now - it.at < 20 * 60_000L }?.let { return@withContext it.data }
        }
        val candidates = when (filter) {
            HomeFilter.ALL -> douban.trendingAllWeek(key, 1).results.mapNotNull { it.toCatalogItemOrNull() }
            HomeFilter.MOVIES -> douban.trendingMovies(key, 1).results.map { it.toCatalogItem() }
            HomeFilter.TV -> douban.trendingTv(key, 1).results.map { it.toCatalogItem() }
            HomeFilter.ANIME -> douban.discoverTvQuery(key, mapOf("douban_collection" to "tv_animation", "page" to "1")).results.map { it.toCatalogItem() }
        }.filter { !it.backdropUrl.isNullOrBlank() || !it.posterUrl.isNullOrBlank() }.take(5)

        val badges = listOf(
            FeaturedBadge.POPULAR,
            FeaturedBadge.SERIES_NOW,
            FeaturedBadge.MOVIE_NOW,
            FeaturedBadge.ACCLAIMED,
            FeaturedBadge.RISING,
        )
        val enriched = coroutineScope {
            candidates.mapIndexed { idx, item ->
                async {
                    val details = runCatching { getDetails(item) }.getOrNull()
                    val richItem = details?.item ?: item
                    FeaturedItem(
                        item = richItem,
                        badge = badges[idx % badges.size],
                        logoUrl = details?.logoUrl,
                        genre = richItem.genres.firstOrNull(),
                        durationText = details?.runtimeMinutes?.let { "${it}m" }
                            ?: details?.seasons?.size?.takeIf { it > 0 }?.let { tr("${it} 季", "$it Seasons") },
                        certification = null,
                    )
                }
            }.awaitAll()
        }
        if (enriched.isNotEmpty()) {
            if (filter == HomeFilter.ANIME) {
                featuredCache[filter] = CachedEntry(System.currentTimeMillis(), enriched)
                enriched.forEach { knownAnimeKeys += it.item.key }
            } else {
                featuredCache[filter] = CachedEntry(System.currentTimeMillis(), enriched)
            }
        }
        enriched
    }

    suspend fun browseCategoryFilter(
        filter: HomeFilter,
        selection: DesktopCategoryFilterSelection,
        page: Int,
    ): List<CatalogItem> = withContext(Dispatchers.IO) {
        if (filter == HomeFilter.ALL) return@withContext emptyList()
        val cleanTag = selection.toDoubanTags().trim()
        val sortBy = when (selection.sort) {
            "S" -> "vote_average.desc"
            "R" -> if (filter == HomeFilter.MOVIES) "primary_release_date.desc" else "first_air_date.desc"
            else -> ""
        }
        val raw = when (filter) {
            HomeFilter.TV -> {
                val params = if (cleanTag.isBlank() && sortBy.isEmpty()) {
                    mapOf("douban_collection" to "tv_hot", "page" to page.coerceAtLeast(1).toString())
                } else {
                    buildMap {
                        put("douban_tags", cleanTag)
                        put("page", page.coerceAtLeast(1).toString())
                        if (sortBy.isNotEmpty()) put("sort_by", sortBy)
                    }
                }
                douban.discoverTvQuery(key, params).results.map { it.toCatalogItem() }
            }
            HomeFilter.MOVIES -> {
                val params = if (cleanTag.isBlank() && sortBy.isEmpty()) {
                    mapOf("douban_collection" to "movie_hot_gaia", "page" to page.coerceAtLeast(1).toString())
                } else {
                    buildMap {
                        put("douban_tags", cleanTag)
                        put("page", page.coerceAtLeast(1).toString())
                        if (sortBy.isNotEmpty()) put("sort_by", sortBy)
                    }
                }
                douban.discoverMovieQuery(key, params).results.map { it.toCatalogItem() }
            }
            HomeFilter.ANIME -> {
                val params = if (cleanTag.isBlank() && sortBy.isEmpty()) {
                    mapOf("douban_collection" to "tv_animation", "page" to page.coerceAtLeast(1).toString())
                } else {
                    val parts = cleanTag.split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "动画" }
                    val animeTags = (listOf("动画") + parts).joinToString(",")
                    buildMap {
                        put("douban_tags", animeTags)
                        put("page", page.coerceAtLeast(1).toString())
                        if (sortBy.isNotEmpty()) put("sort_by", sortBy)
                    }
                }
                douban.discoverTvQuery(key, params).results.map { it.toCatalogItem() }
            }
            HomeFilter.ALL -> emptyList()
        }
        val filtered = raw.distinctBy { it.type to it.id }.filter { !it.posterUrl.isNullOrBlank() }
        if (filter == HomeFilter.ANIME) filtered.forEach { knownAnimeKeys += it.key }
        filtered
    }

    suspend fun search(query: String): List<CatalogItem> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isBlank()) return@withContext emptyList()
        val results = douban.search(key, q).results.mapNotNull { it.toCatalogItemOrNull() }
        val withPoster = results.filter { !it.posterUrl.isNullOrBlank() }
        val withoutPoster = results.filter { it.posterUrl.isNullOrBlank() }
        withPoster + withoutPoster
    }

    suspend fun getDetails(item: CatalogItem): CatalogDetails = withContext(Dispatchers.IO) {
        val id = item.id.toIntOrNull() ?: return@withContext CatalogDetails(item)
        val cacheKey = "${item.type.name}_$id"
        val now = System.currentTimeMillis()
        detailsCache[cacheKey]?.takeIf { now - it.at < 10 * 60_000L }?.let { return@withContext it.data }

        val details = if (item.type == MediaType.TV) {
            val d = douban.tvDetails(id, key, append = "images,external_ids,translations,aggregate_credits,videos")
            val resolvedGenres = d.genres.map { it.name }.ifEmpty { item.genres }
            val resolvedYear = item.year ?: d.first_air_date?.take(4)?.toIntOrNull()
            val resolvedPoster = d.poster_path?.let(TmdbImages::poster) ?: item.posterUrl
            val resolvedBackdrop = d.backdrop_path?.let(TmdbImages::backdrop) ?: resolvedPoster ?: item.backdropUrl
            val resolvedRating = item.rating?.takeIf { it > 0f } ?: d.vote_average.toFloat().takeIf { it > 0f }
            val cmsFallback = id < 0 && d.name.isBlank() && item.title.isNotBlank()
            val cmsHint = cmsStreams.matchHintFor(item)
            val resolvedOverview = d.overview.ifBlank {
                if (cmsFallback) runCatching { cmsStreams.getDescription(item.title, cmsHint) }.getOrDefault("") else ""
            }.ifBlank { item.overview }
            val resolvedSeasons = d.seasons
                .filter { it.season_number > 0 && it.episode_count > 0 }
                .map { Season(it.season_number, it.name.ifBlank { tr("第 ${it.season_number} 季", "Season ${it.season_number}") }, it.episode_count) }
                .ifEmpty {
                    if (cmsFallback) {
                        val epsCount = runCatching { cmsStreams.getEpisodes(item.title, cmsHint).size }.getOrDefault(0)
                        if (epsCount > 0) listOf(Season(1, tr("第 1 季", "Season 1"), epsCount)) else emptyList()
                    } else emptyList()
                }
            CatalogDetails(
                item = item.copy(
                    imdbId = d.external_ids?.imdb_id ?: item.imdbId,
                    title = item.title.ifBlank { d.name },
                    overview = resolvedOverview,
                    posterUrl = resolvedPoster,
                    backdropUrl = resolvedBackdrop,
                    year = resolvedYear,
                    rating = resolvedRating,
                    genres = resolvedGenres,
                ),
                logoUrl = TmdbImages.logo(d.images, "zh"),
                originalTitle = d.original_name,
                runtimeMinutes = d.episode_run_time.firstOrNull(),
                genres = resolvedGenres,
                seasons = resolvedSeasons,
                cast = (d.aggregate_credits ?: d.credits)?.cast.orEmpty().toPeople(),
                directors = d.created_by.map { Person(it.id, it.name, null, it.profile_path?.let(TmdbImages::profile)) },
                doubanRating = d.douban_rating?.toDomain(),
            )
        } else {
            val d = douban.movieDetails(id, key, append = "images,translations,credits,videos")
            val resolvedGenres = d.genres.map { it.name }.ifEmpty { item.genres }
            val resolvedYear = item.year ?: d.release_date?.take(4)?.toIntOrNull()
            val resolvedPoster = d.poster_path?.let(TmdbImages::poster) ?: item.posterUrl
            val resolvedBackdrop = d.backdrop_path?.let(TmdbImages::backdrop) ?: resolvedPoster ?: item.backdropUrl
            val resolvedRating = item.rating?.takeIf { it > 0f } ?: d.vote_average.toFloat().takeIf { it > 0f }
            val cmsFallback = id < 0 && d.title.isBlank() && item.title.isNotBlank()
            val resolvedOverview = d.overview.ifBlank {
                if (cmsFallback) runCatching { cmsStreams.getDescription(item.title, cmsStreams.matchHintFor(item)) }.getOrDefault("") else ""
            }.ifBlank { item.overview }
            CatalogDetails(
                item = item.copy(
                    imdbId = d.imdb_id ?: item.imdbId,
                    title = item.title.ifBlank { d.title },
                    overview = resolvedOverview,
                    posterUrl = resolvedPoster,
                    backdropUrl = resolvedBackdrop,
                    year = resolvedYear,
                    rating = resolvedRating,
                    genres = resolvedGenres,
                ),
                logoUrl = TmdbImages.logo(d.images, "zh"),
                originalTitle = d.original_title,
                runtimeMinutes = d.runtime?.takeIf { it > 0 },
                genres = resolvedGenres,
                cast = d.credits?.cast.orEmpty().toPeople(),
                directors = d.credits?.crew.orEmpty().filter { it.job == "Director" }.distinctBy { it.id }
                    .map { Person(it.id, it.name, null, it.profile_path?.let(TmdbImages::profile)) },
                doubanRating = d.douban_rating?.toDomain(),
            )
        }
        if (hasAnimeGenre(details.genres)) {
            knownAnimeKeys += details.item.key
        }
        detailsCache[cacheKey] = CachedEntry(System.currentTimeMillis(), details)
        details
    }

    suspend fun getSeriesWorks(item: CatalogItem): List<CatalogItem> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        seriesCache[item.key]?.takeIf { now - it.at < 20 * 60_000L }?.let { return@withContext it.data }
        val works = runCatching { douban.getSeriesWorks(item) }.getOrDefault(emptyList())
        if (works.isNotEmpty()) {
            seriesCache[item.key] = CachedEntry(System.currentTimeMillis(), works)
        }
        works
    }

    suspend fun getEpisodes(item: CatalogItem, season: Int): List<Episode> = withContext(Dispatchers.IO) {
        val id = item.id.toIntOrNull() ?: return@withContext emptyList()
        val cacheKey = "$id:$season"
        val now = System.currentTimeMillis()
        episodesCache[cacheKey]?.takeIf { now - it.at < 30 * 60_000L }?.let { return@withContext it.data }

        val doubanEps = runCatching {
            douban.tvSeason(id, season, key).episodes.mapNotNull { dto ->
                if (dto.episode_number <= 0) null
                else Episode(
                    season = dto.season_number.takeIf { it > 0 } ?: season,
                    number = dto.episode_number,
                    title = dto.name.ifBlank { tr("第 ${dto.episode_number} 集", "Episode ${dto.episode_number}") },
                    overview = dto.overview,
                    stillUrl = dto.still_path?.let(TmdbImages::still),
                    runtimeMinutes = dto.runtime,
                    airDate = dto.air_date,
                )
            }
        }.getOrDefault(emptyList())

        val resolved = doubanEps.ifEmpty {
            runCatching {
                cmsStreams.getEpisodes(item.title, cmsStreams.matchHintFor(item)).map { ep ->
                    Episode(
                        season = season,
                        number = ep.number,
                        title = ep.title.ifBlank { tr("第 ${ep.number} 集", "Episode ${ep.number}") },
                        overview = "",
                        stillUrl = null,
                        runtimeMinutes = null,
                    )
                }
            }.getOrDefault(emptyList())
        }
        if (resolved.isNotEmpty()) {
            episodesCache[cacheKey] = CachedEntry(System.currentTimeMillis(), resolved)
        }
        resolved
    }

    fun getStreamsFlow(item: CatalogItem, episode: Episode? = null): Flow<List<StreamSource>> =
        cmsStreams.findFlow(item, episode)

    private fun TmdbDoubanRatingDto.toDomain(): DoubanRatingInfo? {
        if (score <= 0f && voteCount <= 0 && starDistribution.isEmpty()) return null
        return DoubanRatingInfo(
            score = score,
            starCount = starCount,
            voteCount = voteCount,
            starDistribution = starDistribution,
        )
    }

    private fun List<TmdbCastDto>.toPeople(): List<Person> = sortedBy { it.order }
        .distinctBy { it.id }
        .take(20)
        .map { c ->
            val role = c.character?.takeIf { it.isNotBlank() }
                ?: c.roles.firstNotNullOfOrNull { r -> r.character?.takeIf { it.isNotBlank() } }
            Person(c.id, c.name, role, c.profile_path?.let(TmdbImages::profile))
        }
}
