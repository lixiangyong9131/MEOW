package com.shieldstream.tv.data.repository

import com.shieldstream.tv.domain.mapConcurrent
import com.shieldstream.tv.model.PythonBytesDecoder
import com.shieldstream.tv.network.api.DoubanApi
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.network.dto.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Catalog source backed by Douban's public endpoints, shaped as a TmdbApi so the
 * whole existing CatalogRepository / UI stack works unchanged. Poster URLs are full
 * Douban CDN URLs (TmdbImages passes http* through and upgrades to the large variant).
 */
@Singleton
class DoubanCatalogApi @Inject constructor(
    private val api: DoubanApi,
    private val cms: com.shieldstream.tv.data.repository.streams.CmsStreams,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : TmdbApi {

    /** Douban id -> cover URL, filled by list mapping so details/featured can reuse it. */
    private val coverCache = java.util.concurrent.ConcurrentHashMap<Int, String>()
    /** Persistent id->cover so cold-start Continue Watching has art even if suggest is rate-limited. */
    private val coverPrefs = appContext.getSharedPreferences("douban_covers", android.content.Context.MODE_PRIVATE)
    private val ratingLocks = ConcurrentHashMap<String, Mutex>()
    private fun isLowResCover(url: String?): Boolean =
        url.isNullOrBlank() || url.contains("imageView2/") || url.contains("s_ratio_poster")

    private fun rememberCover(id: Int, url: String) {
        if (url.isBlank() || url.contains("imageView2/")) return
        val upgraded = TmdbImages.poster(url)
        coverCache[id] = upgraded
        coverPrefs.edit().putString(id.toString(), upgraded).apply()
    }
    /** Douban id -> title & match hints, so tvSeason() can look up the matching CMS show. */
    private val titleOf = ConcurrentHashMap<Int, String>()
    private val hintOf = ConcurrentHashMap<Int, com.shieldstream.tv.data.repository.streams.CmsStreams.MatchHint>()
    private data class CachedAbstract(val at: Long, val value: DoubanAbstractDto)
    private val abstractCache = ConcurrentHashMap<String, CachedAbstract>()
    @Volatile
    private var abstractCooldownUntil = 0L
    @Volatile
    private var rexxarSearchCooldownUntil = 0L
    @Volatile
    private var webSearchCooldownUntil = 0L
    @Volatile
    private var suggestCooldownUntil = 0L
    private val webJson = Json { ignoreUnknownKeys = true; isLenient = true }
    private data class CachedSeries(val at: Long, val items: List<com.shieldstream.tv.model.CatalogItem>)
    private val seriesCache = ConcurrentHashMap<String, CachedSeries>()
    private val seriesLocks = ConcurrentHashMap<String, Mutex>()
    private data class CachedFeed(val at: Long, val items: List<DoubanRexxarCollectionItemDto>)
    private val feedCache = ConcurrentHashMap<String, CachedFeed>()
    private val feedCooldownUntil = ConcurrentHashMap<String, Long>()
    private val feedLocks = ConcurrentHashMap<String, Mutex>()
    /** Caps parallel m.douban.com feed bursts (e.g. cold unified Home) to avoid triggering anti-bot throttling. */
    private val rexxarSemaphore = Semaphore(4)
    private data class CachedSearch(val at: Long, val value: TmdbSearchResponse)
    private val searchCache = ConcurrentHashMap<String, CachedSearch>()
    private val searchLocks = ConcurrentHashMap<String, Mutex>()
    private data class CmsOnlyMeta(
        val title: String,
        val typeName: String,
        val overview: String,
        val posterUrl: String?,
        val isTv: Boolean,
        val genres: List<String>,
    )
    private val cmsOnlyMeta = ConcurrentHashMap<Int, CmsOnlyMeta>()

    override suspend fun trendingAll(key: String, page: Int): TmdbPaginated<TmdbSearchResultDto> = withContext(Dispatchers.IO) {
        val weekly = async { safeCollection("movie_weekly_best", page) }
        val hot = async { safeCollection("movie_hot_gaia", page) }
        val merged = interleave(weekly.await(), hot.await())
        if (merged.isNotEmpty()) {
            TmdbPaginated(page = page, results = merged.map { it.toSearchDto("movie") })
        } else {
            moviesAll(page)
        }
    }

    override suspend fun trendingAllWeek(key: String, page: Int): TmdbPaginated<TmdbSearchResultDto> = withContext(Dispatchers.IO) {
        // Mixed movie + TV official weekly charts so the featured billboard stays varied.
        val movies = async { safeCollection("movie_weekly_best", page) }
        val tvCn = async { safeCollection("tv_chinese_best_weekly", page) }
        val tvGlobal = async { safeCollection("tv_global_best_weekly", page) }
        val movieDtos = movies.await().map { it.toSearchDto("movie") }
        val tvDtos = interleave(tvCn.await(), tvGlobal.await()).map { it.toSearchDto("tv") }
        val combined = interleaveSearch(movieDtos, tvDtos)
        if (combined.isNotEmpty()) {
            TmdbPaginated(page = page, results = combined)
        } else {
            val fallbackMovies = moviesAll(page).results
            val fallbackShows = safeSubjects("tv", "热门", page).map { it.toSearchDto("tv") }
            TmdbPaginated(page = page, results = (fallbackMovies + fallbackShows).distinctBy { it.media_type + it.id })
        }
    }

    override suspend fun discoverMovieQuery(key: String, params: Map<String, String>): TmdbPaginated<TmdbMovieDto> = withContext(Dispatchers.IO) {
        val page = params["page"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val sort = doubanSortFor(params["sort_by"])
        val explicitCollection = params["douban_collection"]
        val explicitTags = params["douban_tags"]
        val resolvedTags = when {
            !explicitTags.isNullOrBlank() -> explicitTags
            explicitCollection.isNullOrBlank() -> recommendTagsForQuery(
                genres = params["with_genres"].orEmpty(),
                country = params["with_origin_country"].orEmpty(),
                language = params["with_original_language"].orEmpty(),
                isTv = false,
            )
            else -> ""
        }
        val rexxar = when {
            !explicitCollection.isNullOrBlank() -> safeCollection(explicitCollection, page)
            resolvedTags.isNotBlank() -> safeRecommend("movie", resolvedTags, sort, page)
            sort == "S" -> safeRecommend("movie", "", sort, page).ifEmpty { safeCollection("movie_top250", page) }
            sort == "R" -> safeRecommend("movie", "", sort, page).ifEmpty { safeCollection("movie_showing", page) }
            else -> safeRecommend("movie", "", sort, page)
        }
        if (rexxar.isNotEmpty()) {
            TmdbPaginated(page = page, results = rexxar.map { it.toMovieDto() })
        } else {
            val fallbackTag = explicitTags?.takeIf { it.isNotBlank() } ?: when {
                params["with_genres"].orEmpty().isNotBlank() -> genreToTag(params["with_genres"].orEmpty())
                sort == "S" -> "豆瓣高分"
                sort == "R" -> "最新"
                else -> "热门"
            }
            moviesByTag(fallbackTag, page)
        }
    }

    override suspend fun discoverTvQuery(key: String, params: Map<String, String>): TmdbPaginated<TmdbTvDto> = withContext(Dispatchers.IO) {
        val page = params["page"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val genres = params["with_genres"].orEmpty()
        val country = params["with_origin_country"].orEmpty()
        val language = params["with_original_language"].orEmpty()
        val sortBy = params["sort_by"].orEmpty()
        val sort = doubanSortFor(sortBy)
        val explicitCollection = params["douban_collection"]
        val explicitTags = params["douban_tags"]
        val collectionId = explicitCollection ?: if (genres.isBlank() && sortBy.isBlank() && explicitTags.isNullOrBlank()) {
            when (country.uppercase()) {
                "CN" -> "tv_domestic"
                "US" -> "tv_american"
                "KR" -> "tv_korean"
                "JP" -> "tv_japanese"
                else -> null
            }
        } else null
        val rexxar = when {
            collectionId != null -> safeCollection(collectionId, page)
            !explicitTags.isNullOrBlank() -> safeRecommend("tv", explicitTags, sort, page)
            else -> {
                val tags = recommendTagsForQuery(genres, country, language, isTv = true)
                safeRecommend("tv", tags, sort, page)
            }
        }
        if (rexxar.isNotEmpty()) {
            TmdbPaginated(page = page, results = rexxar.map { it.toTvDto() })
        } else {
            val isAnimation = genres.split(',', '|').any { g -> g.trim().let { it == "16" || it == "10762" } }
            val fallbackTag = explicitTags?.takeIf { it.isNotBlank() } ?: if (isAnimation) {
                if (country.equals("JP", ignoreCase = true)) "日本动画" else "动画"
            } else when (country.uppercase()) {
                "CN" -> "国产剧"
                "US" -> "美剧"
                "KR" -> "韩剧"
                "JP" -> "日剧"
                else -> if (genres.isNotBlank()) genreToTvTag(genres) else if (sort == "S") "豆瓣高分" else "热门"
            }
            tvByTag(fallbackTag, page)
        }
    }

    override suspend fun searchKeyword(key: String, query: String): TmdbPaginated<TmdbKeywordDto> = withContext(Dispatchers.IO) { TmdbPaginated() }

    override suspend fun trendingMovies(key: String, page: Int): TmdbPaginated<TmdbMovieDto> = withContext(Dispatchers.IO) {
        val items = safeCollection("movie_weekly_best", page)
        if (items.isNotEmpty()) TmdbPaginated(page = page, results = items.map { it.toMovieDto() })
        else moviesByTag("热门", page)
    }

    override suspend fun trendingTv(key: String, page: Int): TmdbPaginated<TmdbTvDto> = withContext(Dispatchers.IO) {
        val cn = async { safeCollection("tv_chinese_best_weekly", page) }
        val global = async { safeCollection("tv_global_best_weekly", page) }
        val items = interleave(cn.await(), global.await())
        if (items.isNotEmpty()) TmdbPaginated(page = page, results = items.map { it.toTvDto() })
        else tvByTag("热门", page)
    }

    override suspend fun popularMovies(key: String, page: Int): TmdbPaginated<TmdbMovieDto> = withContext(Dispatchers.IO) {
        val items = safeCollection("movie_hot_gaia", page)
        if (items.isNotEmpty()) TmdbPaginated(page = page, results = items.map { it.toMovieDto() })
        else moviesByTag("热门", page)
    }

    override suspend fun popularTv(key: String, page: Int): TmdbPaginated<TmdbTvDto> = withContext(Dispatchers.IO) {
        val items = safeCollection("tv_hot", page)
        if (items.isNotEmpty()) TmdbPaginated(page = page, results = items.map { it.toTvDto() })
        else tvByTag("热门", page)
    }

    override suspend fun topRatedMovies(key: String, page: Int): TmdbPaginated<TmdbMovieDto> = withContext(Dispatchers.IO) {
        val items = safeCollection("movie_top250", page)
        if (items.isNotEmpty()) TmdbPaginated(page = page, results = items.map { it.toMovieDto() })
        else moviesByTag("豆瓣高分", page)
    }

    override suspend fun topRatedTv(key: String, page: Int): TmdbPaginated<TmdbTvDto> = withContext(Dispatchers.IO) {
        val items = safeRecommend("tv", tags = "", sort = "S", page = page)
        if (items.isNotEmpty()) TmdbPaginated(page = page, results = items.map { it.toTvDto() })
        else tvByTag("豆瓣高分", page)
    }

    override suspend fun nowPlayingMovies(key: String, region: String, page: Int): TmdbPaginated<TmdbMovieDto> = withContext(Dispatchers.IO) {
        val items = safeCollection("movie_showing", page)
        if (items.isNotEmpty()) TmdbPaginated(page = page, results = items.map { it.toMovieDto() })
        else moviesByTag("最新", page)
    }

    override suspend fun discoverMovies(key: String, genres: String, sortBy: String, minVotes: Int, page: Int): TmdbPaginated<TmdbMovieDto> = withContext(Dispatchers.IO) {
        val tag = movieGenreTag(genres)
        val items = safeRecommend("movie", tag, doubanSortFor(sortBy), page)
        if (items.isNotEmpty()) TmdbPaginated(page = page, results = items.map { it.toMovieDto() })
        else moviesByTag(genreToTag(genres), page)
    }

    override suspend fun discoverTv(key: String, genres: String, sortBy: String, minVotes: Int, page: Int): TmdbPaginated<TmdbTvDto> = withContext(Dispatchers.IO) {
        val tag = tvGenreTag(genres)
        val items = safeRecommend("tv", tag, doubanSortFor(sortBy), page)
        if (items.isNotEmpty()) TmdbPaginated(page = page, results = items.map { it.toTvDto() })
        else tvByTag(genreToTvTag(genres), page)
    }

    override suspend fun search(key: String, query: String): TmdbSearchResponse = withContext(Dispatchers.IO) { searchDouban(query) }

    override suspend fun movieDetails(id: Int, key: String, append: String, imageLanguages: String, videoLanguages: String): TmdbMovieDetailDto = withContext(Dispatchers.IO) {
        movieDetail(id, full = append.contains("images") || append.contains("credits") || append.contains("videos"))
    }

    override suspend fun tvDetails(id: Int, key: String, append: String, imageLanguages: String, videoLanguages: String): TmdbTvDetailDto = withContext(Dispatchers.IO) {
        tvDetail(id, full = append.contains("images") || append.contains("credits") || append.contains("videos"))
    }

    override suspend fun tvSeason(id: Int, season: Int, key: String): TmdbSeasonDto = withContext(Dispatchers.IO) {
        // Modified build: episodes come from the CMS (Douban has none). Use the title & hint cached by details.
        val title = titleOf[id] ?: return@withContext TmdbSeasonDto()
        val hint = hintOf[id] ?: com.shieldstream.tv.data.repository.streams.CmsStreams.MatchHint(isTv = true)
        val eps = runCatching { cms.getEpisodes(title, hint) }.getOrDefault(emptyList())
        TmdbSeasonDto(
            season_number = season,
            episodes = eps.map { e ->
                com.shieldstream.tv.network.dto.TmdbEpisodeDto(
                    episode_number = e.number,
                    season_number = season,
                    name = e.title,
                    overview = "",
                )
            },
        )
    }

    override suspend fun collection(id: Int, key: String): TmdbCollectionDto = withContext(Dispatchers.IO) { TmdbCollectionDto() }

    override suspend fun person(id: Int, key: String, append: String): TmdbPersonDto = withContext(Dispatchers.IO) { TmdbPersonDto() }

    override suspend fun movieExternalIds(id: Int, key: String): TmdbExternalIdsDto = withContext(Dispatchers.IO) { TmdbExternalIdsDto() }

    override suspend fun tvExternalIds(id: Int, key: String): TmdbExternalIdsDto = withContext(Dispatchers.IO) { TmdbExternalIdsDto() }

    // ---- Douban helpers ----

    private val TAG_POOL_MOVIE = listOf("热门", "豆瓣高分", "最新", "经典", "华语", "欧美", "动作片", "喜剧片", "爱情片", "科幻片", "悬疑片", "犯罪片", "动画")
    private val TAG_POOL_TV = listOf("热门", "国产剧", "美剧", "日剧", "韩剧", "豆瓣高分")

    private fun movieGenreTag(genres: String): String {
        val id = genres.split(',', '|').firstOrNull()?.trim().orEmpty()
        return when (id) {
            "28" -> "动作"
            "35" -> "喜剧"
            "18" -> "剧情"
            "878" -> "科幻"
            "80" -> "犯罪"
            "53" -> "惊悚"
            "27" -> "恐怖"
            "16", "10762" -> "动画"
            "9648" -> "悬疑"
            "99" -> "纪录片"
            "10749" -> "爱情"
            "14" -> "奇幻"
            "12" -> "冒险"
            "10751" -> "家庭"
            "10752", "36" -> "战争"
            "37" -> "西部"
            "10402" -> "音乐"
            else -> ""
        }
    }

    private fun tvGenreTag(genres: String): String {
        val id = genres.split(',', '|').firstOrNull()?.trim().orEmpty()
        return when (id) {
            "18" -> "剧情"
            "80" -> "犯罪"
            "10765", "14", "878" -> "科幻"
            "10759", "28", "12" -> "动作"
            "35" -> "喜剧"
            "16", "10762" -> "动画"
            "9648", "53" -> "悬疑"
            "27" -> "恐怖"
            "10764" -> "真人秀"
            "10751" -> "家庭"
            "10768", "36", "10752" -> "历史"
            "99" -> "悬疑"
            else -> ""
        }
    }

    private fun recommendTagsForQuery(
        genres: String,
        country: String,
        language: String,
        isTv: Boolean,
    ): String {
        val parts = ArrayList<String>(2)
        val regionTag = when (country.uppercase()) {
            "KR" -> "韩国"
            "JP" -> "日本"
            "US" -> "美国"
            "ES" -> "西班牙"
            "CN" -> if (isTv) "国产" else "华语"
            else -> when (language.lowercase()) {
                "ja" -> "日本"
                "ko" -> "韩国"
                "es" -> "西班牙"
                else -> ""
            }
        }
        if (regionTag.isNotEmpty()) parts += regionTag
        val genreTag = if (isTv) tvGenreTag(genres) else movieGenreTag(genres)
        if (genreTag.isNotEmpty() && genreTag != regionTag) parts += genreTag
        return parts.joinToString(",")
    }

    private fun doubanSortFor(sortBy: String?): String = when {
        sortBy.isNullOrBlank() -> "U"
        sortBy.startsWith("vote_average") -> "S"
        sortBy.contains("date") -> "R"
        else -> "U"
    }

    private fun genreToTag(genres: String): String {
        val id = genres.split(',', '|').firstOrNull()?.trim().orEmpty()
        return when (id) {
            "28" -> "动作片"
            "35" -> "喜剧片"
            "18" -> "经典"
            "878" -> "科幻片"
            "80" -> "犯罪片"
            "16", "10762" -> "动画"
            "99", "9648" -> "悬疑片"
            else -> "热门"
        }
    }

    /** TV genre ids -> Douban TV tags fallback when j/search_subjects is used. */
    private fun genreToTvTag(genres: String): String {
        val id = genres.split(',', '|').firstOrNull()?.trim().orEmpty()
        return when (id) {
            "18", "80" -> "国产剧"
            "10765", "10759" -> "美剧"
            "35" -> "韩剧"
            "16" -> "日本动画"
            else -> "热门"
        }
    }

    /** Mixed movie feed across several charts (used by "trending all"). */
    private suspend fun moviesAll(page: Int): TmdbPaginated<TmdbSearchResultDto> {
        val tag = TAG_POOL_MOVIE.getOrElse(page - 1) { "热门" }
        val subs = safeSubjects("movie", tag, page) +
                (if (page == 1) safeSubjects("movie", "豆瓣高分", 1) else emptyList())
        return TmdbPaginated(page = page, results = subs.distinctBy { it.id }.map { it.toSearchDto("movie") })
    }

    private suspend fun moviesByTag(tag: String, page: Int): TmdbPaginated<TmdbMovieDto> {
        val subs = safeSubjects("movie", tag, page)
        info("moviesByTag($tag,p$page): ${subs.size} subjects")
        return TmdbPaginated(page = page, results = subs.map { it.toMovieDto() })
    }

    private suspend fun tvByTag(tag: String, page: Int): TmdbPaginated<TmdbTvDto> {
        val subs = safeSubjects("tv", tag, page)
        info("tvByTag($tag,p$page): ${subs.size} subjects")
        return TmdbPaginated(page = page, results = subs.map { it.toTvDto() })
    }

    private suspend fun searchDouban(query: String): TmdbSearchResponse {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return TmdbSearchResponse()
        val cacheKey = trimmed.lowercase()
        val now = System.currentTimeMillis()
        searchCache[cacheKey]?.takeIf { now - it.at < SEARCH_CACHE_MS }?.let { return it.value }
        return searchLocks.getOrPut(cacheKey) { Mutex() }.withLock {
            val lockedNow = System.currentTimeMillis()
            searchCache[cacheKey]?.takeIf { lockedNow - it.at < SEARCH_CACHE_MS }?.let { return@withLock it.value }
            executeSearchDouban(trimmed).also { resp ->
                if (resp.results.isNotEmpty()) {
                    searchCache[cacheKey] = CachedSearch(System.currentTimeMillis(), resp)
                }
            }
        }
    }

    private suspend fun executeSearchDouban(query: String): TmdbSearchResponse {
        // Query Douban suggest (with Rexxar fallback) and direct CMS search in parallel.
        val (rawSuggestions, initialHits) = coroutineScope {
            val sugJob = async { safeSuggest(query) }
            val cmsJob = async { runCatching { cms.searchTitles(query) }.getOrDefault(emptyList()) }
            sugJob.await() to cmsJob.await()
        }
        val cleanQuery = cleanTitle(query).replace(" ", "")
        val hasExactSuggest = cleanQuery.isNotBlank() && rawSuggestions.any {
            cleanTitle(it.title).replace(" ", "").equals(cleanQuery, ignoreCase = true)
        }
        val rexxarSuggestions = if (rawSuggestions.size < 3 || !hasExactSuggest) {
            val enc = java.net.URLEncoder.encode(query, "UTF-8")
            val (wxOk, wxItems) = fetchRexxarWeixinItems("$REXXAR_BASE/search/weixin?q=$enc&start=0&count=20")
            val rxItems = if (!wxOk || wxItems.isEmpty()) {
                fetchRexxarSearchItems("$REXXAR_BASE/search?q=$enc&start=0&count=15").second
            } else {
                emptyList()
            }
            val fromRexxar = (wxItems + rxItems)
                .filter { (it.targetType == "tv" || it.targetType == "movie") && it.target != null }
                .mapNotNull { entry ->
                    val t = entry.target ?: return@mapNotNull null
                    val clean = cleanTitle(t.title)
                    if (t.id.isBlank() || clean.isBlank()) return@mapNotNull null
                    DoubanSuggestDto(
                        title = clean,
                        img = t.bestCoverUrl(),
                        url = "",
                        id = t.id,
                        type = entry.targetType,
                        episode = if (entry.targetType == "tv") "1" else "",
                        year = t.year,
                        genres = t.subtitleGenres(),
                        rating = t.rating?.value ?: 0.0,
                    )
                }
            if (fromRexxar.isNotEmpty()) {
                fromRexxar
            } else {
                safeWebSubjectSearch(query).entries.map { w ->
                    DoubanSuggestDto(
                        title = w.title,
                        img = w.coverUrl,
                        url = "",
                        id = w.id,
                        type = if (w.isTv) "tv" else "movie",
                        episode = if (w.isTv) "1" else "",
                        year = w.year?.toString().orEmpty(),
                        genres = w.genres,
                        rating = w.rating?.toDouble() ?: 0.0,
                    )
                }
            }
        } else {
            emptyList()
        }
        val suggestions = LinkedHashMap<String, DoubanSuggestDto>().apply {
            for (s in rawSuggestions + rexxarSuggestions) {
                val key = s.id.ifBlank { s.url.extractDoubanId() }.ifBlank { "${s.title}|${s.year}" }
                val existing = get(key)
                if (existing == null) {
                    put(key, s)
                } else if (
                    (existing.genres.isEmpty() && s.genres.isNotEmpty()) ||
                    (existing.img.isBlank() && s.img.isNotBlank()) ||
                    (existing.rating <= 0.0 && s.rating > 0.0) ||
                    (existing.type.isBlank() && s.type.isNotBlank())
                ) {
                    put(
                        key,
                        existing.copy(
                            type = existing.type.ifBlank { s.type },
                            img = existing.img.ifBlank { s.img },
                            genres = existing.genres.ifEmpty { s.genres },
                            rating = if (existing.rating > 0.0) existing.rating else s.rating,
                        ),
                    )
                }
            }
        }.values.toList()

        val rawHits = initialHits.toMutableList()
        val asciiLetterCount = query.count { it in 'a'..'z' || it in 'A'..'Z' }
        val isAsciiAlphaNum = !query.any { it.code > 0x2E80 } && asciiLetterCount >= 2 &&
            query.all { it in 'a'..'z' || it in 'A'..'Z' || it.isDigit() || it.isWhitespace() }
        if (isAsciiAlphaNum) {
            val cnTitles = LinkedHashSet<String>()
            suggestions.take(4).forEach { if (it.title.isNotBlank()) cnTitles += it.title }
            if (rawHits.isEmpty()) {
                val lettersOnly = query.filter { it in 'a'..'z' || it in 'A'..'Z' }
                if (lettersOnly.length >= 2) {
                    cnTitles += runCatching { cms.searchByInitials(lettersOnly) }.getOrDefault(emptyList())
                }
            }
            if (cnTitles.isNotEmpty()) {
                coroutineScope {
                    cnTitles.map { cn ->
                        async { runCatching { cms.searchTitles(cn) }.getOrDefault(emptyList()) }
                    }.awaitAll().forEach { rawHits += it }
                }
            }
        }
        val hits = rawHits.distinctBy { "${it.title}|${it.type}" }
        info("CMS search '$query' -> ${hits.size} hits (suggest ${suggestions.size})")

        fun normalizeForCompare(raw: String): String {
            var v = cleanTitle(raw)
                .replace(Regex("(?:国语|粤语|双语|HD|TC|4K|蓝光|未删减|修复版|高清)$", RegexOption.IGNORE_CASE), "")
                .replace("第一季", "1").replace("第1季", "1")
                .replace("第二季", "2").replace("第2季", "2")
                .replace("第三季", "3").replace("第3季", "3")
                .replace("第四季", "4").replace("第4季", "4")
                .replace("第五季", "5").replace("第5季", "5")
                .replace(Regex("[\\s:：·・\\-_]+"), "")
            if (v.any { it.code > 0x2E80 }) {
                v = v.replace(Regex("[A-Za-z][A-Za-z0-9'’.,!?-]*$"), "")
            }
            return v.trim()
        }

        fun matches(cmsTitle: String, doubanTitle: String): Boolean {
            val a = normalizeForCompare(cmsTitle)
            val b = normalizeForCompare(doubanTitle)
            if (a.isBlank() || b.isBlank()) return false
            if (a.equals(b, ignoreCase = true)) return true
            if (a.length < 2 || b.length < 2) return false
            return minOf(a.length, b.length) >= 4 &&
                kotlin.math.abs(a.length - b.length) <= 2 &&
                (a.startsWith(b, ignoreCase = true) || b.startsWith(a, ignoreCase = true))
        }

        fun DoubanSuggestDto.isTvSubject(): Boolean =
            episode.isNotBlank() || type.equals("tv", ignoreCase = true)

        fun bestMatchingHit(sug: DoubanSuggestDto): com.shieldstream.tv.data.repository.streams.CmsStreams.Hit? {
            val sugIsTv = sug.isTvSubject()
            val sugYear = YEAR_ANY_REGEX.find(sug.year)?.value?.toIntOrNull()
            val sugIsAnime = sug.genres.any {
                it.contains("动画") || it.contains("动漫") || it.equals("Animation", ignoreCase = true)
            }
            var best: com.shieldstream.tv.data.repository.streams.CmsStreams.Hit? = null
            var bestScore = Int.MIN_VALUE
            for (hit in hits) {
                if (!matches(hit.title, sug.title)) continue
                val flags = com.shieldstream.tv.data.repository.streams.CmsStreams.classifyType(hit.type, hit.title)
                if (flags.isNoise) continue
                if (!sugIsTv && flags.isTv && !flags.isMovie) continue
                if (sugIsTv && flags.isMovie && !flags.isTv) continue
                var score = 0
                if (sugYear != null && hit.year != null) {
                    val diff = kotlin.math.abs(hit.year - sugYear)
                    val continuousAnimeOlder = sugIsTv && sugIsAnime && hit.year < sugYear
                    if (diff >= 3 && !continuousAnimeOlder) continue
                    score += when {
                        diff == 0 -> 30
                        diff == 1 -> 15
                        else -> 0
                    }
                }
                if (sugIsTv && flags.isTv) score += 10
                if (!sugIsTv && flags.isMovie) score += 10
                if (hit.posterUrl != null) score += 2
                if (score > bestScore) {
                    bestScore = score
                    best = hit
                }
            }
            return best
        }

        fun DoubanSuggestDto.toSearchResultDto(matchedHit: com.shieldstream.tv.data.repository.streams.CmsStreams.Hit? = null): TmdbSearchResultDto? {
            val sugTitle = cleanTitle(title)
            val did = id.ifBlank { url.extractDoubanId() }
            if (did.isBlank()) return null
            // Preserve Douban's movie/tv classification; never let a same-title CMS series flip a Douban movie to TV.
            val isTv = isTvSubject()
            val sugYear = YEAR_ANY_REGEX.find(year)?.value ?: year.ifBlank { null }
            val mergedGenres = buildList {
                genres.forEach { add(PythonBytesDecoder.decode(it)) }
                matchedHit?.type?.takeIf { it.isNotBlank() && it !in this }?.let { add(it) }
            }
            val coverUrl = img.ifBlank { matchedHit?.posterUrl.orEmpty() }.ifBlank { null }
            return TmdbSearchResultDto(
                id = did.toIntOrNull() ?: did.hashCode(),
                media_type = if (isTv) "tv" else "movie",
                title = if (!isTv) sugTitle else null,
                name = if (isTv) sugTitle else null,
                overview = PythonBytesDecoder.decode(matchedHit?.remarks.orEmpty()),
                poster_path = coverUrl,
                release_date = if (!isTv) sugYear else null,
                first_air_date = if (isTv) sugYear else null,
                vote_average = rating,
                genre_ids = kidsGenreIdsFor(mergedGenres, matchedHit?.type.orEmpty(), sugTitle),
                genres = mergedGenres,
            )
        }

        val results = mutableListOf<TmdbSearchResultDto>()
        val matchedSuggestions = ArrayList<Pair<DoubanSuggestDto, com.shieldstream.tv.data.repository.streams.CmsStreams.Hit>>()
        val unmatchedSuggestions = ArrayList<DoubanSuggestDto>()
        for (sug in suggestions) {
            val hit = bestMatchingHit(sug)
            if (hit != null) matchedSuggestions += sug to hit else unmatchedSuggestions += sug
        }
        // 1. Prefer Douban suggestions that also matched CMS hits (verified playable + poster).
        matchedSuggestions.mapNotNullTo(results) { (sug, hit) -> sug.toSearchResultDto(hit) }
        // 2. Keep remaining Douban suggestions; Details/Player resolve their CMS stream later.
        unmatchedSuggestions.mapNotNullTo(results) { it.toSearchResultDto() }
        // 3. CMS-only hits: isolate under negative virtual IDs so vod_id never collides with Douban IDs.
        for (hit in hits) {
            if (suggestions.any { matches(hit.title, it.title) }) continue
            val flags = com.shieldstream.tv.data.repository.streams.CmsStreams.classifyType(hit.type, hit.title)
            if (flags.isTrailer) continue
            val isTv = flags.isTv || flags.isMicroDrama ||
                hit.type.contains("剧") || hit.type.contains("动漫") || hit.type.contains("动画") || hit.type.contains("综艺")
            val virtualId = cmsVirtualId(hit.title, hit.type)
            val hitGenres = listOf(hit.type).filter { it.isNotBlank() }
            cmsOnlyMeta[virtualId] = CmsOnlyMeta(
                title = hit.title,
                typeName = hit.type,
                overview = hit.remarks,
                posterUrl = hit.posterUrl,
                isTv = isTv,
                genres = hitGenres,
            )
            results += TmdbSearchResultDto(
                id = virtualId,
                media_type = if (isTv) "tv" else "movie",
                title = if (!isTv) hit.title else null,
                name = if (isTv) hit.title else null,
                overview = hit.remarks,
                poster_path = hit.posterUrl,
                vote_average = 0.0,
                genre_ids = kidsGenreIdsFor(hitGenres, hit.type, hit.title),
                genres = hitGenres,
            )
        }
        info("search results -> ${results.size}")
        return TmdbSearchResponse(
            results = results.distinctBy {
                "${it.media_type}:${it.id}|${it.title ?: it.name}|${it.release_date ?: it.first_air_date ?: ""}"
            },
        )
    }

    private fun cmsVirtualId(title: String, type: String): Int {
        val raw = "${title.trim()}|${type.trim()}".hashCode()
        val positive = (raw and 0x7FFF_FFFF).coerceAtLeast(1)
        return -positive
    }

    private fun kidsGenreIdsFor(
        genres: Collection<String>,
        typeName: String = "",
        title: String = "",
    ): List<Int> {
        val tokens = buildList {
            addAll(genres)
            if (typeName.isNotBlank()) add(typeName)
        }
        val ids = LinkedHashSet<Int>()
        for (t in tokens) {
            if (t.contains("动画") || t.contains("动漫") || t.equals("Animation", ignoreCase = true)) ids += 16
            if (t.contains("少儿") || t.contains("儿童") || t.contains("幼儿") || t.equals("Kids", ignoreCase = true)) ids += 10762
            if (t.contains("家庭") || t.contains("亲子") || t.equals("Family", ignoreCase = true)) ids += 10751
        }
        if (ids.isEmpty() && (title.contains("儿童版") || title.contains("宝宝") || title.contains("少儿"))) {
            ids += 10762
        }
        return ids.toList()
    }

    private suspend fun movieDetail(id: Int, full: Boolean): TmdbMovieDetailDto {
        if (id < 0) {
            val meta = cmsOnlyMeta[id] ?: return TmdbMovieDetailDto(id = id)
            val clean = cleanTitle(meta.title)
            val hint = com.shieldstream.tv.data.repository.streams.CmsStreams.MatchHint(
                isTv = false,
                isAnime = meta.genres.any { it.contains("动画") || it.contains("动漫") },
            )
            val (desc, cmsCredits) = if (full) {
                coroutineScope {
                    val d = async { runCatching { cms.getDescription(clean, hint) }.getOrDefault("").ifBlank { meta.overview } }
                    val c = async { runCatching { cms.getCredits(clean, hint) }.getOrNull() }
                    d.await() to c.await()
                }
            } else {
                meta.overview to null
            }
            val creditsDto = cmsCredits?.let { c ->
                com.shieldstream.tv.network.dto.TmdbCreditsDto(
                    cast = c.actors.mapIndexed { i, name ->
                        com.shieldstream.tv.network.dto.TmdbCastDto(id = i, name = name, order = i)
                    },
                    crew = c.directors.mapIndexed { i, name ->
                        com.shieldstream.tv.network.dto.TmdbCrewDto(id = i, name = name, job = "Director")
                    },
                )
            }
            return TmdbMovieDetailDto(
                id = id,
                title = clean,
                overview = desc,
                poster_path = meta.posterUrl,
                backdrop_path = meta.posterUrl,
                genres = meta.genres.map { TmdbGenreDto(name = it) },
                credits = creditsDto,
            )
        }
        val (abstractDto, rexxar) = fetchDetailPair("movie", id, full)
        val s = abstractDto?.subject
        val rxSubject = rexxar.first
        val rawTitle = s?.title ?: rxSubject?.title.orEmpty()
        if (rawTitle.isBlank()) return TmdbMovieDetailDto(id = id)
        val clean = cleanTitle(rawTitle)
        val genresList = (s?.types?.takeIf { it.isNotEmpty() } ?: rxSubject?.genres.orEmpty())
            .map(PythonBytesDecoder::decode)
        val releaseYearStr = (s?.releaseYear ?: rxSubject?.year.orEmpty()).ifBlank { null }
        val matchHint = com.shieldstream.tv.data.repository.streams.CmsStreams.MatchHint(
            year = releaseYearStr?.let { Regex("\\d{4}").find(it)?.value?.toIntOrNull() },
            isTv = false,
            isAnime = genresList.any { it.contains("动画") || it.equals("Animation", ignoreCase = true) },
        )
        val fallbackScore = (s?.rate?.toDoubleOrNull() ?: rxSubject?.rating?.value ?: 0.0).toFloat()
        val doubanRating = if (full) buildRatingDto(rxSubject, rexxar.second, fallbackScore) else null
        val (cover, synopsis, cmsCredits) = coroutineScope {
            val coverJob = async { coverFor(id, rawTitle, rxSubject?.pic) }
            val fallbackDesc = PythonBytesDecoder.decode(s?.shortComment?.content.orEmpty().ifBlank { rxSubject?.intro.orEmpty() })
            val descJob = async {
                if (full) {
                    runCatching { cms.getDescription(clean, matchHint) }.getOrDefault("").ifBlank { fallbackDesc }
                } else {
                    fallbackDesc
                }
            }
            val creditsJob = async {
                if (full) runCatching { cms.getCredits(clean, matchHint) }.getOrNull() else null
            }
            Triple(coverJob.await(), descJob.await(), creditsJob.await())
        }
        val actorNames = s?.actors.orEmpty().map(PythonBytesDecoder::decode).filter { it.isNotBlank() }
            .ifEmpty { rxSubject?.actorNames().orEmpty() }
            .ifEmpty { cmsCredits?.actors.orEmpty() }
        val directorNames = s?.directors.orEmpty().map(PythonBytesDecoder::decode).filter { it.isNotBlank() }
            .ifEmpty { rxSubject?.directorNames().orEmpty() }
            .ifEmpty { cmsCredits?.directors.orEmpty() }
        val cast = com.shieldstream.tv.network.dto.TmdbCreditsDto(
            cast = actorNames.mapIndexed { i, name ->
                com.shieldstream.tv.network.dto.TmdbCastDto(id = i, name = name, order = i)
            },
            crew = directorNames.mapIndexed { i, name ->
                com.shieldstream.tv.network.dto.TmdbCrewDto(id = i, name = name, job = "Director")
            },
        )
        cms.rememberCredits(id, isTv = false, names = actorNames + directorNames)
        return TmdbMovieDetailDto(
            id = id,
            title = clean,
            overview = synopsis,
            poster_path = cover,
            backdrop_path = cover,
            release_date = releaseYearStr,
            vote_average = (doubanRating?.score?.toDouble() ?: fallbackScore.toDouble()),
            genres = genresList.map { TmdbGenreDto(name = it) },
            credits = cast,
            douban_rating = doubanRating,
        )
    }

    private suspend fun tvDetail(id: Int, full: Boolean): TmdbTvDetailDto {
        if (id < 0) {
            val meta = cmsOnlyMeta[id] ?: return TmdbTvDetailDto(id = id)
            val clean = cleanTitle(meta.title)
            val hint = com.shieldstream.tv.data.repository.streams.CmsStreams.MatchHint(
                isTv = true,
                isAnime = meta.genres.any { it.contains("动画") || it.contains("动漫") },
            )
            titleOf[id] = clean
            hintOf[id] = hint
            val (epsCount, synopsis, cmsCredits) = coroutineScope {
                val epsJob = async { if (full) runCatching { cms.getEpisodes(clean, hint).size }.getOrDefault(0) else 0 }
                val descJob = async {
                    if (full) runCatching { cms.getDescription(clean, hint) }.getOrDefault("").ifBlank { meta.overview } else meta.overview
                }
                val creditsJob = async {
                    if (full) runCatching { cms.getCredits(clean, hint) }.getOrNull() else null
                }
                Triple(epsJob.await(), descJob.await(), creditsJob.await())
            }
            val seasons = if (epsCount > 0) listOf(
                com.shieldstream.tv.network.dto.TmdbSeasonSummaryDto(
                    season_number = 1,
                    name = "第1季",
                    episode_count = epsCount,
                ),
            ) else emptyList()
            val aggCredits = cmsCredits?.let { c ->
                com.shieldstream.tv.network.dto.TmdbCreditsDto(
                    cast = c.actors.mapIndexed { i, name ->
                        com.shieldstream.tv.network.dto.TmdbCastDto(id = i, name = name, order = i)
                    },
                )
            }
            val createdBy = cmsCredits?.directors.orEmpty().mapIndexed { i, name ->
                com.shieldstream.tv.network.dto.TmdbCrewDto(id = i, name = name, job = "Director")
            }
            return TmdbTvDetailDto(
                id = id,
                name = clean,
                overview = synopsis,
                poster_path = meta.posterUrl,
                backdrop_path = meta.posterUrl,
                genres = meta.genres.map { TmdbGenreDto(name = it) },
                seasons = seasons,
                number_of_seasons = if (epsCount > 0) 1 else 0,
                aggregate_credits = aggCredits,
                created_by = createdBy,
            )
        }
        val (abstractDto, rexxar) = fetchDetailPair("tv", id, full)
        val s = abstractDto?.subject
        val rxSubject = rexxar.first
        val rawTitle = s?.title ?: rxSubject?.title.orEmpty()
        if (rawTitle.isBlank()) return TmdbTvDetailDto(id = id)
        val clean = cleanTitle(rawTitle)
        val genresList = (s?.types?.takeIf { it.isNotEmpty() } ?: rxSubject?.genres.orEmpty())
            .map(PythonBytesDecoder::decode)
        val releaseYearStr = (s?.releaseYear ?: rxSubject?.year.orEmpty()).ifBlank { null }
        val matchHint = com.shieldstream.tv.data.repository.streams.CmsStreams.MatchHint(
            year = releaseYearStr?.let { Regex("\\d{4}").find(it)?.value?.toIntOrNull() },
            isTv = true,
            isAnime = genresList.any { it.contains("动画") || it.equals("Animation", ignoreCase = true) },
        )
        titleOf[id] = clean
        hintOf[id] = matchHint
        val fallbackScore = (s?.rate?.toDoubleOrNull() ?: rxSubject?.rating?.value ?: 0.0).toFloat()
        val doubanRating = if (full) buildRatingDto(rxSubject, rexxar.second, fallbackScore) else null
        // Modified build: Douban has no season data. Fetch cover + CMS bundle in parallel only when
        // full details are requested; lightweight item lookups skip extra calls.
        val (cover, epsCount, synopsis, cmsCredits) = coroutineScope {
            val coverJob = async { coverFor(id, rawTitle, rxSubject?.pic) }
            val epsJob = async {
                if (full) runCatching { cms.getEpisodes(clean, matchHint).size }.getOrDefault(0) else 0
            }
            val fallbackDesc = PythonBytesDecoder.decode(s?.shortComment?.content.orEmpty().ifBlank { rxSubject?.intro.orEmpty() })
            val descJob = async {
                if (full) {
                    runCatching { cms.getDescription(clean, matchHint) }.getOrDefault("").ifBlank { fallbackDesc }
                } else {
                    fallbackDesc
                }
            }
            val creditsJob = async {
                if (full) runCatching { cms.getCredits(clean, matchHint) }.getOrNull() else null
            }
            data class TvFetch(val cover: String?, val eps: Int, val desc: String, val credits: com.shieldstream.tv.data.repository.streams.CmsStreams.CreditsInfo?)
            TvFetch(coverJob.await(), epsJob.await(), descJob.await(), creditsJob.await())
        }
        val seasons = if (epsCount > 0) listOf(
            com.shieldstream.tv.network.dto.TmdbSeasonSummaryDto(
                season_number = 1, name = "第1季", episode_count = epsCount,
            ),
        ) else emptyList()
        val actorNames = s?.actors.orEmpty().map(PythonBytesDecoder::decode).filter { it.isNotBlank() }
            .ifEmpty { rxSubject?.actorNames().orEmpty() }
            .ifEmpty { cmsCredits?.actors.orEmpty() }
        val directorNames = s?.directors.orEmpty().map(PythonBytesDecoder::decode).filter { it.isNotBlank() }
            .ifEmpty { rxSubject?.directorNames().orEmpty() }
            .ifEmpty { cmsCredits?.directors.orEmpty() }
        val cast = com.shieldstream.tv.network.dto.TmdbCreditsDto(
            cast = actorNames.mapIndexed { i, name ->
                com.shieldstream.tv.network.dto.TmdbCastDto(id = i, name = name, order = i)
            },
        )
        val createdBy = directorNames.mapIndexed { i, name ->
            com.shieldstream.tv.network.dto.TmdbCrewDto(id = i, name = name, job = "Director")
        }
        cms.rememberCredits(id, isTv = true, names = actorNames + directorNames)
        return TmdbTvDetailDto(
            id = id,
            name = clean,
            overview = synopsis,
            poster_path = cover,
            backdrop_path = cover,
            first_air_date = (s?.releaseYear ?: rxSubject?.year.orEmpty()).ifBlank { null },
            vote_average = (doubanRating?.score?.toDouble() ?: fallbackScore.toDouble()),
            genres = genresList.map { TmdbGenreDto(name = it) },
            seasons = seasons,
            number_of_seasons = if (epsCount > 0) 1 else 0,
            aggregate_credits = cast,
            created_by = createdBy,
            douban_rating = doubanRating,
        )
    }

    // ---- raw helpers ----

    private suspend fun safeSubjects(type: String, tag: String, page: Int) = runCatching {
        api.subjects(type = type, tag = tag, pageStart = (page - 1) * 20).subjects
    }.getOrDefault(emptyList())

    private suspend fun safeCollection(collectionId: String, page: Int, count: Int = PAGE_SIZE): List<DoubanRexxarCollectionItemDto> {
        val cacheKey = "col_${collectionId}_p${page}_c$count"
        return cachedFeed(cacheKey) {
            val start = (page - 1) * count
            api.rexxarCollection(
                "$REXXAR_BASE/subject_collection/$collectionId/items?start=$start&count=$count",
            ).subjectCollectionItems.filter { it.id.isNotBlank() && it.title.isNotBlank() && it.bestCoverUrl().isNotBlank() }
        }
    }

    private suspend fun safeRecommend(
        kind: String,
        tags: String,
        sort: String,
        page: Int,
        count: Int = PAGE_SIZE,
    ): List<DoubanRexxarCollectionItemDto> {
        val cacheKey = "rec_${kind}_${tags}_${sort}_p${page}_c$count"
        return cachedFeed(cacheKey) {
            val start = (page - 1) * count
            val encodedTags = java.net.URLEncoder.encode(tags, "UTF-8")
            api.rexxarRecommend(
                "$REXXAR_BASE/$kind/recommend?refresh=0&start=$start&count=$count&tags=$encodedTags&sort=$sort",
            ).items.filter {
                (it.type == kind || it.type == "movie" || it.type == "tv") &&
                    it.id.isNotBlank() &&
                    it.title.isNotBlank() &&
                    it.bestCoverUrl().isNotBlank()
            }
        }
    }

    private suspend fun cachedFeed(
        cacheKey: String,
        loader: suspend () -> List<DoubanRexxarCollectionItemDto>,
    ): List<DoubanRexxarCollectionItemDto> {
        val now = System.currentTimeMillis()
        feedCache[cacheKey]?.takeIf { now - it.at < ABSTRACT_CACHE_MS }?.let { return it.items }
        feedCooldownUntil[cacheKey]?.takeIf { now < it }?.let { return emptyList() }
        return feedLocks.getOrPut(cacheKey) { Mutex() }.withLock {
            val ts = System.currentTimeMillis()
            feedCache[cacheKey]?.takeIf { ts - it.at < ABSTRACT_CACHE_MS }?.let { return@withLock it.items }
            feedCooldownUntil[cacheKey]?.takeIf { ts < it }?.let { return@withLock emptyList() }
            val items = runCatchingRexxarFeed(cacheKey, loader)
            if (items.isNotEmpty()) {
                feedCooldownUntil.remove(cacheKey)
                feedCache[cacheKey] = CachedFeed(System.currentTimeMillis(), items)
            }
            items
        }
    }

    private suspend fun runCatchingRexxarFeed(
        cacheKey: String,
        loader: suspend () -> List<DoubanRexxarCollectionItemDto>,
    ): List<DoubanRexxarCollectionItemDto> = rexxarSemaphore.withPermit {
        for (attempt in 0..1) {
            try {
                return@withPermit loader()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt == 0) {
                    delay(350)
                } else {
                    warn("rexxar feed $cacheKey failed: ${e.message}")
                    feedCooldownUntil[cacheKey] = System.currentTimeMillis() + RATE_LIMIT_COOLDOWN_MS
                }
            }
        }
        emptyList()
    }

    private fun interleave(
        first: List<DoubanRexxarCollectionItemDto>,
        second: List<DoubanRexxarCollectionItemDto>,
    ): List<DoubanRexxarCollectionItemDto> {
        val out = ArrayList<DoubanRexxarCollectionItemDto>(first.size + second.size)
        val seen = HashSet<String>()
        for (i in 0 until maxOf(first.size, second.size)) {
            first.getOrNull(i)?.takeIf { seen.add(it.id) }?.let { out += it }
            second.getOrNull(i)?.takeIf { seen.add(it.id) }?.let { out += it }
        }
        return out
    }

    private fun interleaveSearch(
        first: List<TmdbSearchResultDto>,
        second: List<TmdbSearchResultDto>,
    ): List<TmdbSearchResultDto> {
        val out = ArrayList<TmdbSearchResultDto>(first.size + second.size)
        val seen = HashSet<String>()
        for (i in 0 until maxOf(first.size, second.size)) {
            first.getOrNull(i)?.takeIf { seen.add("${it.media_type}:${it.id}") }?.let { out += it }
            second.getOrNull(i)?.takeIf { seen.add("${it.media_type}:${it.id}") }?.let { out += it }
        }
        return out
    }

    /** Modified build: fill the cover from Rexxar / Douban suggest, upgrading any low-res search thumbnails. */
    private suspend fun coverFor(id: Int, title: String, rexxarPic: DoubanRexxarPicDto? = null): String? {
        val picUrl = rexxarPic?.large?.takeIf { it.isNotBlank() && !it.contains("imageView2/") }
            ?: rexxarPic?.normal?.takeIf { it.isNotBlank() && !it.contains("imageView2/") }
        if (picUrl != null) {
            rememberCover(id, picUrl)
            return TmdbImages.poster(picUrl)
        }
        coverCache[id]?.takeIf { !isLowResCover(it) }?.let { return it }
        coverPrefs.getString(id.toString(), null)?.takeIf { !isLowResCover(it) }?.let {
            coverCache[id] = it
            return it
        }
        // Titles may carry an English original suffix ("肖申克的救赎 The Shawshank Redemption")
        // which Douban suggest does not index - strip it so the Chinese title matches.
        var q = cleanTitle(title)
        if (q.any { it.code > 0x2E80 }) {
            q = q.replace(Regex(" *[A-Za-z][A-Za-z0-9 '’.,!?-]*$"), "").trim()
        }
        if (System.currentTimeMillis() < abstractCooldownUntil) {
            return coverCache[id] ?: coverPrefs.getString(id.toString(), null)
        }
        val img = runCatching { api.suggest(q).firstOrNull()?.img }
            .getOrDefault(null)
        if (!img.isNullOrBlank()) {
            rememberCover(id, img)
            return TmdbImages.poster(img)
        }
        return coverCache[id] ?: coverPrefs.getString(id.toString(), null)
    }

    private suspend fun fetchDetailPair(
        mediaType: String,
        id: Int,
        full: Boolean,
    ): Pair<DoubanAbstractDto?, Pair<DoubanRexxarSubjectDto?, DoubanRexxarStatsDto?>> = coroutineScope {
        val absJob = async { safeAbstract(id.toString()) }
        val rexJob = async {
            if (full || System.currentTimeMillis() < abstractCooldownUntil) rexxarDetail(mediaType, id) else (null to null)
        }
        val abstractDto = absJob.await()
        val initialRexxar = rexJob.await()
        val rexxar = if (abstractDto?.subject == null && initialRexxar.first == null) {
            rexxarDetail(mediaType, id)
        } else {
            initialRexxar
        }
        abstractDto to rexxar
    }

    private data class RexxarBundle(val at: Long, val subject: DoubanRexxarSubjectDto?, val stats: DoubanRexxarStatsDto?)
    private val rexxarCache = ConcurrentHashMap<String, RexxarBundle>()

    /** Fetches Douban Rexxar subject details and 1..5 star distribution in parallel with 6h caching. */
    private suspend fun rexxarDetail(mediaType: String, id: Int): Pair<DoubanRexxarSubjectDto?, DoubanRexxarStatsDto?> {
        val key = "${mediaType}_$id"
        rexxarCache[key]?.takeIf { System.currentTimeMillis() - it.at < ABSTRACT_CACHE_MS }?.let {
            return it.subject to it.stats
        }
        return ratingLocks.getOrPut(key) { Mutex() }.withLock {
            val now = System.currentTimeMillis()
            rexxarCache[key]?.takeIf { now - it.at < ABSTRACT_CACHE_MS }?.let { return@withLock it.subject to it.stats }

            val typesToTry = if (mediaType == "tv") listOf("tv", "movie") else listOf("movie", "tv")
            var bestSubject: DoubanRexxarSubjectDto? = null
            var bestStats: DoubanRexxarStatsDto? = null
            for (kind in typesToTry) {
                val (subject, statsDto) = coroutineScope {
                    val subjectJob = async {
                        runCatching { api.rexxarSubject("https://m.douban.com/rexxar/api/v2/$kind/$id") }.getOrNull()
                    }
                    val statsJob = async {
                        runCatching { api.rexxarRatingStats("https://m.douban.com/rexxar/api/v2/$kind/$id/rating") }.getOrNull()
                    }
                    subjectJob.await() to statsJob.await()
                }
                if (subject != null) bestSubject = subject
                if (statsDto?.stats?.isNotEmpty() == true) bestStats = statsDto
                if (bestSubject != null && bestStats != null) break
            }
            rexxarCache[key] = RexxarBundle(now, bestSubject, bestStats)
            bestSubject to bestStats
        }
    }

    private fun buildRatingDto(
        subject: DoubanRexxarSubjectDto?,
        statsDto: DoubanRexxarStatsDto?,
        fallbackScore: Float,
    ): TmdbDoubanRatingDto? {
        val rating = subject?.rating
        val score = (rating?.value?.toFloat()?.takeIf { it > 0f } ?: fallbackScore)
        val stats = statsDto?.stats?.takeIf { it.size == 5 }.orEmpty()
        val count = rating?.count ?: 0
        if (count <= 0 && stats.isEmpty() && score <= 0f) return null
        return TmdbDoubanRatingDto(
            score = score,
            starCount = rating?.star_count?.takeIf { it > 0f } ?: (score / 2f),
            voteCount = count,
            starDistribution = stats,
        )
    }

    private suspend fun safeAbstract(id: String): DoubanAbstractDto? {
        val now = System.currentTimeMillis()
        abstractCache[id]?.takeIf { now - it.at < ABSTRACT_CACHE_MS }?.let { return it.value }
        if (now < abstractCooldownUntil) return null
        val resp = runCatching {
            api.abstract("https://movie.douban.com/j/subject_abstract?subject_id=$id")
        }.getOrElse {
            // movie.douban.com may return HTTP 403/418 under burst load; cool down briefly so lookups fall back to m.douban.com.
            abstractCooldownUntil = now + ABSTRACT_COOLDOWN_MS
            null
        }
        if (resp?.subject != null) {
            abstractCooldownUntil = 0L
            abstractCache[id] = CachedAbstract(now, resp)
        }
        return resp
    }

    /**
     * Queries Douban public search + suggest concurrently to collect all seasons / installments
     * belonging to the same TV series (e.g. 绝命毒师 第一季..第五季, 凡人修仙传 年番4..).
     */
    suspend fun getSeriesWorks(item: com.shieldstream.tv.model.CatalogItem): List<com.shieldstream.tv.model.CatalogItem> =
        withContext(Dispatchers.IO) {
            if (item.type != com.shieldstream.tv.model.MediaType.TV) return@withContext emptyList()
            val queries = seriesQueryCandidates(item.title)
            val initialBase = queries.lastOrNull().orEmpty()
            if (initialBase.length < 2) return@withContext emptyList()
            val itemIsAnime = if (item.genres.isEmpty()) {
                null
            } else {
                item.genres.any { it.contains("动画") || it.contains("动漫") || it.equals("Animation", ignoreCase = true) }
            }
            val cacheKey = "${initialBase}_${itemIsAnime ?: "any"}"
            val raw = seriesLocks.getOrPut(cacheKey) { Mutex() }.withLock {
                val now = System.currentTimeMillis()
                seriesCache[cacheKey]?.takeIf { now - it.at < SERIES_CACHE_MS }?.let { return@withLock it.items }

                var effectiveBase = initialBase
                var anySearchSucceeded = false
                val merged = LinkedHashMap<String, com.shieldstream.tv.model.CatalogItem>()
                fun addRexxar(t: DoubanRexxarCollectionItemDto, base: String): Boolean {
                    val candId = t.id.trim()
                    val title = cleanTitle(t.title)
                    if (candId.isBlank() || title.isBlank()) return false
                    val candGenres = t.subtitleGenres()
                    if (!matchesSeries(base, title, candGenres, itemIsAnime)) return false
                    val rawCover = t.bestCoverUrl().takeIf { it.isNotBlank() }
                    val cover = rawCover?.let { TmdbImages.poster(it) }
                    val yr = t.year.takeIf { YEAR_4_REGEX.matches(it) }?.toIntOrNull()
                        ?: YEAR_ANY_REGEX.find(t.cardSubtitle)?.value?.toIntOrNull()
                    val numericId = candId.toIntOrNull() ?: candId.hashCode()
                    rawCover?.let { rememberCover(numericId, it) }
                    merged.putIfAbsent(
                        candId,
                        com.shieldstream.tv.model.CatalogItem(
                            id = candId,
                            imdbId = null,
                            type = com.shieldstream.tv.model.MediaType.TV,
                            title = title,
                            overview = PythonBytesDecoder.decode(t.cardSubtitle),
                            posterUrl = cover,
                            backdropUrl = cover,
                            year = yr,
                            rating = t.rating?.value?.toFloat()?.takeIf { it > 0f },
                            genres = candGenres,
                        ),
                    )
                    return true
                }
                fun addSuggest(sug: DoubanSuggestDto, base: String): Boolean {
                    val candId = sug.id.ifBlank { sug.url.extractDoubanId() }.trim()
                    val title = cleanTitle(sug.title)
                    if (candId.isBlank() || title.isBlank()) return false
                    if (!matchesSeries(base, title, emptyList(), itemIsAnime)) return false
                    if (merged.containsKey(candId)) return true
                    val cover = sug.img.takeIf { it.isNotBlank() }?.let { TmdbImages.poster(it) }
                    val yr = sug.year.takeIf { YEAR_4_REGEX.matches(it) }?.toIntOrNull()
                    val numericId = candId.toIntOrNull() ?: candId.hashCode()
                    sug.img.takeIf { it.isNotBlank() }?.let { rememberCover(numericId, it) }
                    merged[candId] = com.shieldstream.tv.model.CatalogItem(
                        id = candId,
                        imdbId = null,
                        type = com.shieldstream.tv.model.MediaType.TV,
                        title = title,
                        overview = sug.episode.takeIf { it.isNotBlank() }?.let { "全${it}集" }.orEmpty(),
                        posterUrl = cover,
                        backdropUrl = cover,
                        year = yr,
                        rating = null,
                        genres = emptyList(),
                    )
                    return true
                }
                fun addWebEntry(entry: WebSearchEntry, base: String): Boolean {
                    if (!entry.isTv) return false
                    if (!matchesSeries(base, entry.title, entry.genres, itemIsAnime)) return false
                    val numericId = entry.id.toIntOrNull() ?: entry.id.hashCode()
                    entry.coverUrl.takeIf { it.isNotBlank() }?.let { rememberCover(numericId, it) }
                    merged.putIfAbsent(
                        entry.id,
                        com.shieldstream.tv.model.CatalogItem(
                            id = entry.id,
                            imdbId = null,
                            type = com.shieldstream.tv.model.MediaType.TV,
                            title = entry.title,
                            overview = entry.abstract,
                            posterUrl = entry.coverUrl.takeIf { it.isNotBlank() },
                            backdropUrl = entry.coverUrl.takeIf { it.isNotBlank() },
                            year = entry.year,
                            rating = entry.rating,
                            genres = entry.genres,
                        ),
                    )
                    return true
                }

                for (q in queries) {
                    val (wxPair, sgList) = coroutineScope {
                        val enc = java.net.URLEncoder.encode(q, "UTF-8")
                        val wxJob = async { fetchRexxarWeixinItems("$REXXAR_BASE/search/weixin?q=$enc&start=0&count=30") }
                        val sgJob = async {
                            safeSuggest(q).filter { it.episode.isNotBlank() || seriesSeasonOrdinal(it.title) != null }
                        }
                        wxJob.await() to sgJob.await()
                    }
                    val (wxOk, wxRaw) = wxPair
                    if (wxOk) anySearchSucceeded = true
                    if (sgList.isNotEmpty()) anySearchSucceeded = true
                    val wxTv = wxRaw.filter { it.targetType == "tv" && it.target != null }.mapNotNull { it.target }
                    val rxTv = if (!wxOk || wxTv.isEmpty()) {
                        val enc = java.net.URLEncoder.encode(q, "UTF-8")
                        val (rxOk, rxRaw) = fetchRexxarSearchItems("$REXXAR_BASE/search?q=$enc&type=tv&start=0&count=20")
                        if (rxOk) anySearchSucceeded = true
                        rxRaw.filter { it.targetType == "tv" && it.target != null }.mapNotNull { it.target }
                    } else {
                        emptyList()
                    }
                    val rexxarItems = wxTv + rxTv
                    rexxarItems.forEach { addRexxar(it, q) }
                    sgList.forEach { addSuggest(it, q) }
                    if (merged.isEmpty()) {
                        // Recover canonical series base when query differs by 1 typo/variant character (e.g. 权利的游戏 -> 权力的游戏).
                        val canonical = inferCanonicalSeriesBase(
                            queryBase = q,
                            titles = rexxarItems.map { cleanTitle(it.title) } + sgList.map { cleanTitle(it.title) },
                        )
                        if (canonical != null) {
                            effectiveBase = canonical
                            rexxarItems.forEach { addRexxar(it, canonical) }
                            sgList.forEach { addSuggest(it, canonical) }
                        }
                    } else {
                        effectiveBase = q
                    }
                    if (merged.size >= 2) break
                }

                // Fallback to Douban web subject_search when m.douban.com/suggest are throttled or omit seasons (e.g. Sherlock S3).
                val initialOrdinals = merged.values.mapNotNull { seriesSeasonOrdinal(it.title) }.toSet()
                val initialMaxOrd = maxOf(initialOrdinals.maxOrNull() ?: 0, seriesSeasonOrdinal(item.title) ?: 0)
                val needsWebFallback = merged.size < 2 ||
                    (initialMaxOrd in 2..25 && (1..initialMaxOrd).any { it !in initialOrdinals })
                if (needsWebFallback) {
                    val webRes = safeWebSubjectSearch(effectiveBase)
                    if (webRes.succeeded) anySearchSucceeded = true
                    webRes.entries.forEach { addWebEntry(it, effectiveBase) }
                    if (merged.isEmpty() && webRes.entries.isNotEmpty()) {
                        val canonical = inferCanonicalSeriesBase(
                            queryBase = effectiveBase,
                            titles = webRes.entries.map { it.title },
                        )
                        if (canonical != null) {
                            effectiveBase = canonical
                            webRes.entries.forEach { addWebEntry(it, canonical) }
                        }
                    }
                }

                // Probe remaining missing ordinals in 1..maxSeason with bounded concurrency and throttle awareness.
                val presentOrdinals = merged.values.mapNotNull { seriesSeasonOrdinal(it.title) }.toSet()
                val maxOrdinal = maxOf(presentOrdinals.maxOrNull() ?: 0, seriesSeasonOrdinal(item.title) ?: 0)
                if (maxOrdinal in 2..25) {
                    val missingOrdinals = (1..maxOrdinal).filter { it !in presentOrdinals }.take(20)
                    if (missingOrdinals.isNotEmpty()) {
                        val gapResults = missingOrdinals.mapConcurrent(concurrency = 2) { ord ->
                            val seasonQuery = "$effectiveBase 第${chineseOrdinal(ord)}季"
                            val enc = java.net.URLEncoder.encode(seasonQuery, "UTF-8")
                            val (wxOk, wxRaw) = fetchRexxarWeixinItems("$REXXAR_BASE/search/weixin?q=$enc&start=0&count=5")
                            val wxTv = wxRaw.filter { it.targetType == "tv" && it.target != null }.mapNotNull { it.target }
                            val rxTv = if (!wxOk) {
                                val (rxOk, rxRaw) = fetchRexxarSearchItems("$REXXAR_BASE/search?q=$enc&type=tv&start=0&count=5")
                                if (rxOk) anySearchSucceeded = true
                                rxRaw.filter { it.targetType == "tv" && it.target != null }.mapNotNull { it.target }
                            } else {
                                anySearchSucceeded = true
                                emptyList()
                            }
                            val rxList = wxTv + rxTv
                            val hasRxMatch = rxList.any {
                                val t = cleanTitle(it.title)
                                matchesSeries(effectiveBase, t, it.subtitleGenres(), itemIsAnime) &&
                                    seriesSeasonOrdinal(t) == ord
                            }
                            val sg = if (!hasRxMatch) {
                                safeSuggest(seasonQuery).filter { it.episode.isNotBlank() || seriesSeasonOrdinal(it.title) != null }
                                    .also { if (it.isNotEmpty()) anySearchSucceeded = true }
                            } else {
                                emptyList()
                            }
                            rxList to sg
                        }
                        for ((rxList, sgList) in gapResults) {
                            rxList.forEach { addRexxar(it, effectiveBase) }
                            sgList.forEach { addSuggest(it, effectiveBase) }
                        }
                    }
                }
                if (merged.isEmpty() && !anySearchSucceeded) {
                    warn("getSeriesWorks unavailable (rate-limited or network error) for '$initialBase'")
                    throw IllegalStateException("Douban series search unavailable")
                }
                val filtered = filterCoherentSeriesWorks(item, merged.values.toList())
                val enriched = if (filtered.size >= 2) {
                    filtered.mapConcurrent(concurrency = 2) { entry ->
                        val numId = entry.id.toIntOrNull()
                        val cachedCover = numId?.let { id ->
                            (coverCache[id] ?: coverPrefs.getString(id.toString(), null))?.takeIf { !isLowResCover(it) }
                        }
                        val withCachedCover = if (cachedCover != null && isLowResCover(entry.posterUrl)) {
                            entry.copy(posterUrl = cachedCover, backdropUrl = cachedCover)
                        } else {
                            entry
                        }
                        if (numId != null && (isLowResCover(withCachedCover.posterUrl) || withCachedCover.rating == null)) {
                            val (subj, _) = rexxarDetail("tv", numId)
                            val hdCover = subj?.pic?.let { pic ->
                                pic.large.takeIf { it.isNotBlank() } ?: pic.normal.takeIf { it.isNotBlank() }
                            }?.let { rawUrl ->
                                rememberCover(numId, rawUrl)
                                TmdbImages.poster(rawUrl)
                            }
                            withCachedCover.copy(
                                posterUrl = hdCover ?: withCachedCover.posterUrl,
                                backdropUrl = hdCover ?: withCachedCover.backdropUrl,
                                rating = withCachedCover.rating ?: subj?.rating?.value?.toFloat()?.takeIf { it > 0f },
                                genres = withCachedCover.genres.ifEmpty { subj?.genres.orEmpty() },
                            )
                        } else {
                            withCachedCover
                        }
                    }
                } else {
                    filtered
                }
                val list = enriched.sortedWith(
                    compareBy<com.shieldstream.tv.model.CatalogItem>(
                        { it.year ?: Int.MAX_VALUE },
                        { seriesSeasonOrdinal(it.title) ?: 0 },
                        { it.id },
                    ),
                )
                if (list.size >= 2) {
                    seriesCache[cacheKey] = CachedSeries(now, list)
                }
                list
            }
            if (raw.size <= 1) return@withContext raw
            // Ensure current item stays represented if Douban search omitted that exact ID.
            val itemOrd = seriesSeasonOrdinal(item.title)
            val itemClean = cleanTitle(item.title)
            val alreadyPresent = raw.any {
                it.id == item.id ||
                    (itemOrd != null && seriesSeasonOrdinal(it.title) == itemOrd) ||
                    cleanTitle(it.title).equals(itemClean, ignoreCase = true)
            }
            val withCurrent = if (alreadyPresent) {
                raw
            } else {
                (raw + item).sortedWith(
                    compareBy<com.shieldstream.tv.model.CatalogItem>(
                        { it.year ?: Int.MAX_VALUE },
                        { seriesSeasonOrdinal(it.title) ?: 0 },
                        { it.id },
                    ),
                )
            }
            withCurrent
        }

    internal fun seriesQueryCandidates(rawTitle: String): List<String> {
        val cleaned = cleanTitle(rawTitle)
        if (cleaned.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        val stripped = stripSeasonMarkers(cleaned)
        if (stripped.length >= 2) out += stripped
        val beforeColon = stripped.replace(Regex("[:：].*$"), "").trim()
        if (beforeColon.length >= 2) out += beforeColon
        val zhiIdx = beforeColon.indexOf('之')
        if (zhiIdx >= 3) out += beforeColon.substring(0, zhiIdx).trim()
        return out.toList()
    }

    private fun stripSeasonMarkers(title: String): String {
        var current = title.replace(Regex("[\\u200B-\\u200F\\uFEFF]"), "").trim()
        if (current.any { it.code > 0x2E80 }) {
            val cjkOnly = current.replace(Regex("\\s+[A-Za-z0-9][A-Za-z0-9 '’.,:!?&/-]*$"), "").trim()
            if (cjkOnly.length >= 2) current = cjkOnly
        }
        val trailingSeason = Regex(
            "\\s*(?:第[一二三四五六七八九十百零两\\d]+[季部辑篇]|(?:Season|Series|Part|Vol\\.?|Book)\\s*[IVX\\d]+|S\\d{1,2}|年番\\s*\\d*|特别篇|番外篇?|前传|后传|终章|完结篇)$",
            RegexOption.IGNORE_CASE,
        )
        repeat(2) {
            val next = current.replace(trailingSeason, "").trim()
            if (next.length >= 2 && next != current) current = next
        }
        return current
    }

    private fun inferCanonicalSeriesBase(queryBase: String, titles: List<String>): String? {
        val normQuery = queryBase.replace(Regex("\\s+"), "")
        if (normQuery.length < 4) return null
        val counts = LinkedHashMap<String, Int>()
        for (raw in titles) {
            val candBase = stripSeasonMarkers(raw).replace(Regex("\\s+"), "")
            if (candBase.length != normQuery.length || candBase.equals(normQuery, ignoreCase = true)) continue
            var diffs = 0
            for (i in normQuery.indices) {
                if (!normQuery[i].equals(candBase[i], ignoreCase = true)) diffs++
                if (diffs > 1) break
            }
            if (diffs == 1) {
                counts[candBase] = (counts[candBase] ?: 0) + 1
            }
        }
        return counts.entries.maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.key
    }

    private fun filterCoherentSeriesWorks(
        anchor: com.shieldstream.tv.model.CatalogItem,
        candidates: List<com.shieldstream.tv.model.CatalogItem>,
    ): List<com.shieldstream.tv.model.CatalogItem> {
        if (candidates.size <= 1) return candidates
        val numbered = candidates.filter { seriesSeasonOrdinal(it.title) != null }
        val anchorRegions = candidates.firstOrNull { it.id == anchor.id }
            ?.let { subtitleRegions(it.overview) }
            ?.takeIf { it.isNotEmpty() }
            ?: numbered
                .flatMap { subtitleRegions(it.overview) }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
                ?.let(::setOf)
                .orEmpty()
        val hasSeasonOne = numbered.any { seriesSeasonOrdinal(it.title) == 1 }
        val minNumberedYear = numbered.mapNotNull { it.year }.minOrNull()
        val maxNumberedYear = numbered.mapNotNull { it.year }.maxOrNull()

        return candidates.filter { cand ->
            if (cand.id == anchor.id) return@filter true
            val candRegions = subtitleRegions(cand.overview)
            if (anchorRegions.isNotEmpty() && candRegions.isNotEmpty() && candRegions.none { it in anchorRegions }) {
                return@filter false
            }
            val ord = seriesSeasonOrdinal(cand.title)
            if (ord == null && numbered.size >= 2 && !hasSeriesSpecialMarker(cand.title)) {
                if (hasSeasonOne) return@filter false
                val y = cand.year
                if (y != null && minNumberedYear != null && maxNumberedYear != null) {
                    if (y < minNumberedYear - 1 || y > maxNumberedYear + 4) return@filter false
                }
            }
            true
        }
    }

    private fun subtitleRegions(cardSubtitle: String): Set<String> {
        if (!cardSubtitle.contains('/')) return emptySet()
        val parts = cardSubtitle.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return emptySet()
        val regionPart = if (YEAR_4_REGEX.matches(parts[0])) parts.getOrNull(1) else parts[0]
        if (regionPart.isNullOrBlank()) return emptySet()
        return regionPart.split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()
    }

    private fun hasSeriesSpecialMarker(title: String): Boolean =
        SERIES_SPECIAL_REGEX.containsMatchIn(title)

    private fun matchesSeries(
        base: String,
        candidateTitle: String,
        candidateGenres: List<String>,
        itemIsAnime: Boolean?,
    ): Boolean {
        if (candidateTitle.contains("预告") || candidateTitle.contains("花絮")) return false
        val normBase = base.replace(Regex("\\s+"), "")
        val normCand = cleanTitle(candidateTitle).replace(Regex("\\s+"), "")
        val candBase = stripSeasonMarkers(candidateTitle).replace(Regex("\\s+"), "")
        val titleOk = candBase.equals(normBase, ignoreCase = true) || (
            normBase.length >= 2 &&
                normCand.startsWith(normBase, ignoreCase = true) &&
                (normCand.length == normBase.length || normCand[normBase.length] in SERIES_BOUNDARY_CHARS)
            )
        if (!titleOk) return false
        if (itemIsAnime != null && candidateGenres.isNotEmpty()) {
            val candIsAnime = candidateGenres.any {
                it.contains("动画") || it.contains("动漫") || it.equals("Animation", ignoreCase = true)
            }
            if (candIsAnime != itemIsAnime) return false
        }
        return true
    }

    private fun chineseOrdinal(n: Int): String = when (n) {
        1 -> "一"; 2 -> "二"; 3 -> "三"; 4 -> "四"; 5 -> "五"
        6 -> "六"; 7 -> "七"; 8 -> "八"; 9 -> "九"; 10 -> "十"
        in 11..19 -> "十" + chineseOrdinal(n - 10)
        in 20..99 -> {
            val tens = chineseOrdinal(n / 10) + "十"
            val ones = n % 10
            if (ones == 0) tens else tens + chineseOrdinal(ones)
        }
        else -> n.toString()
    }

    internal fun seriesSeasonOrdinal(title: String): Int? {
        Regex("第([一二三四五六七八九十两\\d]+)[季部]").find(title)?.groupValues?.getOrNull(1)?.let { token ->
            parseChineseOrdinal(token)?.let { return it }
        }
        Regex("年番\\s*(\\d+)").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        Regex("(?:Season|Part)\\s*(\\d+)", RegexOption.IGNORE_CASE).find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return null
    }

    private fun parseChineseOrdinal(token: String): Int? {
        token.toIntOrNull()?.let { return it }
        fun digit(ch: Char): Int? = when (ch) {
            '一' -> 1; '二', '两' -> 2; '三' -> 3; '四' -> 4; '五' -> 5
            '六' -> 6; '七' -> 7; '八' -> 8; '九' -> 9
            else -> null
        }
        if (token.length == 1) {
            return if (token[0] == '十') 10 else digit(token[0])
        }
        val tenIdx = token.indexOf('十')
        if (tenIdx < 0) return null
        val tens = if (tenIdx == 0) 1 else digit(token.substring(0, tenIdx).singleOrNull() ?: return null) ?: return null
        val rest = token.substring(tenIdx + 1)
        val ones = if (rest.isEmpty()) 0 else digit(rest.singleOrNull() ?: return null) ?: return null
        return tens * 10 + ones
    }

    internal data class WebSearchEntry(
        val id: String,
        val title: String,
        val abstract: String,
        val coverUrl: String,
        val rating: Float?,
        val year: Int?,
        val isTv: Boolean,
        val genres: List<String>,
    )

    internal data class WebSearchResult(
        val entries: List<WebSearchEntry>,
        val succeeded: Boolean,
    )

    private fun isThrottleError(t: Throwable): Boolean =
        t is retrofit2.HttpException && t.code() in setOf(401, 403, 418, 429)

    private suspend fun safeSuggest(query: String): List<DoubanSuggestDto> {
        val now = System.currentTimeMillis()
        if (now < abstractCooldownUntil || now < suggestCooldownUntil) return emptyList()
        return try {
            api.suggest(query)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (isThrottleError(t)) {
                suggestCooldownUntil = System.currentTimeMillis() + SUGGEST_COOLDOWN_MS
            }
            emptyList()
        }
    }

    private suspend inline fun fetchRexxar(
        crossinline block: suspend () -> List<DoubanRexxarSearchItemDto>,
    ): Pair<Boolean, List<DoubanRexxarSearchItemDto>> {
        val now = System.currentTimeMillis()
        if (now < rexxarSearchCooldownUntil) return false to emptyList()
        return try {
            true to block()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (isThrottleError(t)) {
                rexxarSearchCooldownUntil = System.currentTimeMillis() + REXXAR_SEARCH_COOLDOWN_MS
                warn("rexxar search throttled (${(t as retrofit2.HttpException).code()}); cooling down")
            }
            false to emptyList()
        }
    }

    private suspend fun fetchRexxarWeixinItems(url: String): Pair<Boolean, List<DoubanRexxarSearchItemDto>> =
        fetchRexxar { api.rexxarWeixinSearch(url).items }

    private suspend fun fetchRexxarSearchItems(url: String): Pair<Boolean, List<DoubanRexxarSearchItemDto>> =
        fetchRexxar { api.rexxarSearch(url).subjects?.items.orEmpty() }

    private suspend fun safeWebSubjectSearch(query: String): WebSearchResult {
        val now = System.currentTimeMillis()
        if (now < webSearchCooldownUntil) return WebSearchResult(emptyList(), succeeded = false)
        return try {
            val enc = java.net.URLEncoder.encode(query, "UTF-8")
            val html = api.subjectSearchHtml("$SUBJECT_SEARCH_BASE?search_text=$enc&cat=1002").use { it.string() }
            val parsed = parseWebSubjectSearchHtml(html)
            if (!parsed.succeeded) {
                webSearchCooldownUntil = System.currentTimeMillis() + WEB_SEARCH_COOLDOWN_MS
                warn("subject_search rate-limited for '$query'")
            }
            parsed
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (isThrottleError(t)) {
                webSearchCooldownUntil = System.currentTimeMillis() + WEB_SEARCH_COOLDOWN_MS
            }
            WebSearchResult(emptyList(), succeeded = false)
        }
    }

    internal fun parseWebSubjectSearchHtml(html: String): WebSearchResult {
        val jsonStr = extractWebSearchDataJson(html) ?: return WebSearchResult(emptyList(), succeeded = false)
        return runCatching {
            val root = webJson.parseToJsonElement(jsonStr).jsonObject
            val err = root["error_info"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (err.isNotBlank()) return@runCatching WebSearchResult(emptyList(), succeeded = false)
            val items = root["items"]?.jsonArray ?: return@runCatching WebSearchResult(emptyList(), succeeded = true)
            val out = ArrayList<WebSearchEntry>(items.size)
            for (el in items) {
                val obj = el as? kotlinx.serialization.json.JsonObject ?: continue
                val rawId = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val rawTitle = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val title = cleanTitle(rawTitle)
                if (rawId.isBlank() || title.isBlank()) continue
                val year = YEAR_PAREN_REGEX.find(rawTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val rawCover = obj["cover_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val coverUrl = if (rawCover.isNotBlank()) TmdbImages.poster(rawCover) else ""
                val abstract = PythonBytesDecoder.decode(obj["abstract"]?.jsonPrimitive?.contentOrNull.orEmpty())
                val rating = obj["rating"]?.let { it as? kotlinx.serialization.json.JsonObject }
                    ?.get("value")?.jsonPrimitive?.doubleOrNull?.toFloat()?.takeIf { it > 0f }
                val labels = obj["labels"]?.let { it as? kotlinx.serialization.json.JsonArray }
                    ?.mapNotNull { (it as? kotlinx.serialization.json.JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
                    .orEmpty()
                val moreUrl = obj["more_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val isTv = "剧集" in labels ||
                    moreUrl.contains("is_tv:'1'") ||
                    moreUrl.contains("is_tv:\"1\"") ||
                    seriesSeasonOrdinal(title) != null
                val genres = abstract.split('/').drop(1)
                    .map { it.trim() }
                    .filter { it.length in 1..6 && !it.contains("分钟") && !it.contains('(') && !it.contains('（') }
                out += WebSearchEntry(
                    id = rawId,
                    title = title,
                    abstract = abstract,
                    coverUrl = coverUrl,
                    rating = rating,
                    year = year,
                    isTv = isTv,
                    genres = genres,
                )
            }
            WebSearchResult(out, succeeded = true)
        }.getOrElse {
            WebSearchResult(emptyList(), succeeded = false)
        }
    }

    private fun extractWebSearchDataJson(html: String): String? {
        val marker = html.indexOf("window.__DATA__")
        if (marker < 0) return null
        val start = html.indexOf('{', marker)
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until html.length) {
            val ch = html[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return html.substring(start, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun info(message: String) {
        runCatching { android.util.Log.i("DoubanHome", message) }
    }

    private fun warn(message: String) {
        runCatching { android.util.Log.w("DoubanHome", message) }
    }

    private companion object {
        const val ABSTRACT_CACHE_MS = 6 * 60 * 60 * 1000L
        const val ABSTRACT_COOLDOWN_MS = 5 * 60 * 1000L
        const val REXXAR_SEARCH_COOLDOWN_MS = 5 * 60 * 1000L
        const val WEB_SEARCH_COOLDOWN_MS = 90 * 1000L
        const val SUGGEST_COOLDOWN_MS = 2 * 60 * 1000L
        const val SERIES_CACHE_MS = 30 * 60 * 1000L
        const val SEARCH_CACHE_MS = 30 * 1000L
        const val RATE_LIMIT_COOLDOWN_MS = 60_000L
        const val REXXAR_BASE = "https://m.douban.com/rexxar/api/v2"
        const val SUBJECT_SEARCH_BASE = "https://search.douban.com/movie/subject_search"
        const val PAGE_SIZE = 20
        val YEAR_4_REGEX = Regex("^\\d{4}$")
        val YEAR_ANY_REGEX = Regex("(?:19|20)\\d{2}")
        val YEAR_PAREN_REGEX = Regex("\\(((?:19|20)\\d{2})\\)")
        val SERIES_BOUNDARY_CHARS = setOf('第', '年', '：', ':', '之', '前', '后', '特', '番', '剧', '续', '全', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'S', 's')
        val SERIES_SPECIAL_REGEX = Regex("(?:特别篇|番外篇?|前传|后传|终章|完结篇|剧场版|年番|Season|Series|Part|Vol\\.?|S\\d{1,2}|[:：])", RegexOption.IGNORE_CASE)
    }

    private fun cleanTitle(t: String) = PythonBytesDecoder.decode(t)
        .replace(Regex("[\\u200B-\\u200F\\uFEFF]"), "")
        .replace(Regex("\\s*\\((?:19|20)\\d{2}\\)\\s*"), "")
        .trim()

    private fun DoubanRexxarCollectionItemDto.releaseYearString(): String? {
        val y = year.takeIf { YEAR_4_REGEX.matches(it) } ?: YEAR_ANY_REGEX.find(cardSubtitle)?.value
        return y?.let { "$it-01-01" }
    }

    private fun DoubanRexxarCollectionItemDto.toMovieDto(): TmdbMovieDto {
        val cover = bestCoverUrl()
        val numericId = id.toIntOrNull() ?: id.hashCode()
        rememberCover(numericId, cover)
        return TmdbMovieDto(
            id = numericId,
            title = cleanTitle(title),
            overview = bestOverview(),
            poster_path = cover.ifBlank { null },
            backdrop_path = cover.ifBlank { null },
            release_date = releaseYearString(),
            vote_average = rating?.value ?: 0.0,
            genres = subtitleGenres(),
        )
    }

    private fun DoubanRexxarCollectionItemDto.toTvDto(): TmdbTvDto {
        val cover = bestCoverUrl()
        val numericId = id.toIntOrNull() ?: id.hashCode()
        val clean = cleanTitle(title)
        rememberCover(numericId, cover)
        if (clean.isNotBlank()) titleOf.putIfAbsent(numericId, clean)
        return TmdbTvDto(
            id = numericId,
            name = clean,
            overview = bestOverview(),
            poster_path = cover.ifBlank { null },
            backdrop_path = cover.ifBlank { null },
            first_air_date = releaseYearString(),
            vote_average = rating?.value ?: 0.0,
            genres = subtitleGenres(),
        )
    }

    private fun DoubanRexxarCollectionItemDto.toSearchDto(defaultType: String): TmdbSearchResultDto {
        val cover = bestCoverUrl()
        val numericId = id.toIntOrNull() ?: id.hashCode()
        val clean = cleanTitle(title)
        rememberCover(numericId, cover)
        val kind = if (type == "movie" || type == "tv") type else defaultType
        if (kind == "tv" && clean.isNotBlank()) titleOf.putIfAbsent(numericId, clean)
        val yearStr = releaseYearString()
        return TmdbSearchResultDto(
            id = numericId,
            media_type = kind,
            title = if (kind == "movie") clean else null,
            name = if (kind == "tv") clean else null,
            overview = bestOverview(),
            poster_path = cover.ifBlank { null },
            backdrop_path = cover.ifBlank { null },
            release_date = if (kind == "movie") yearStr else null,
            first_air_date = if (kind == "tv") yearStr else null,
            vote_average = rating?.value ?: 0.0,
            genres = subtitleGenres(),
        )
    }

    private fun DoubanSubjectDto.toMovieDto() = TmdbMovieDto(
        id = (id.toIntOrNull() ?: id.hashCode()).also { rememberCover(it, cover) },
        title = cleanTitle(title),
        overview = "",
        poster_path = cover,
        backdrop_path = cover,
        release_date = null,
        vote_average = rate.toDoubleOrNull() ?: 0.0,
    )

    private fun DoubanSubjectDto.toTvDto() = TmdbTvDto(
        id = (id.toIntOrNull() ?: id.hashCode()).also {
            rememberCover(it, cover)
            val clean = cleanTitle(title)
            if (clean.isNotBlank()) titleOf.putIfAbsent(it, clean)
        },
        name = cleanTitle(title),
        overview = "",
        poster_path = cover,
        backdrop_path = cover,
        vote_average = rate.toDoubleOrNull() ?: 0.0,
    )

    private fun DoubanSubjectDto.toSearchDto(mediaType: String) = TmdbSearchResultDto(
        id = (id.toIntOrNull() ?: id.hashCode()).also { rememberCover(it, cover) },
        media_type = mediaType,
        title = if (mediaType == "movie") cleanTitle(title) else null,
        name = if (mediaType == "tv") cleanTitle(title) else null,
        overview = "",
        poster_path = cover,
        backdrop_path = cover,
        vote_average = rate.toDoubleOrNull() ?: 0.0,
    )

    private fun String.extractDoubanId(): String =
        Regex("/subject/(\\d+)").find(this)?.groupValues?.get(1).orEmpty()
}
