package com.shieldstream.tv.details

import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import com.shieldstream.tv.strings.R as StringsR
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.EpisodeTrackingRepository
import com.shieldstream.tv.domain.PrioritizeSourcesUseCase
import com.shieldstream.tv.domain.RealDebridRepository
import com.shieldstream.tv.domain.MyListRepository
import com.shieldstream.tv.domain.NextEpisode
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.WatchProgressRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.TraktRepository
import com.shieldstream.tv.domain.TraktRatingTarget
import kotlinx.coroutines.flow.first
import com.shieldstream.tv.media.DeviceCapabilityDetector
import com.shieldstream.tv.model.DeviceOptimization
import com.shieldstream.tv.model.CatalogDetails
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.PlaybackMedia
import com.shieldstream.tv.model.Season
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.model.WatchProgress
import com.shieldstream.tv.strings.Texts
import com.shieldstream.tv.strings.episodeLabel
import com.shieldstream.tv.strings.mediaEpisodeLabel
import com.shieldstream.tv.strings.shortEpisodeCode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

@HiltViewModel
class DetailsViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val realDebridRepository: RealDebridRepository,
    private val prioritizeSourcesUseCase: PrioritizeSourcesUseCase,
    private val deviceCapabilities: DeviceCapabilityDetector,
    private val holder: SelectedContentHolder,
    private val watchProgress: WatchProgressRepository,
    private val settings: SettingsRepository,
    private val trakt: TraktRepository,
    private val myList: MyListRepository,
    private val tracking: EpisodeTrackingRepository,
    private val texts: Texts,
    private val sourceProcessingDispatcher: SourceProcessingDispatcher,
    private val downloads: com.shieldstream.tv.domain.DownloadsRepository,
    private val planner: DownloadPlanner,
    private val debridCache: com.shieldstream.tv.domain.DebridCacheRepository,
    private val manualSkip: com.shieldstream.tv.domain.ManualSkipRepository,
    private val sourceProber: SourceProber,
) : ViewModel() {

    /** Descargas (para enseñar el estado en la ficha y reproducir lo descargado). */
    val downloadList: StateFlow<List<com.shieldstream.tv.model.Download>> = downloads.downloads
    val plannerProgress: StateFlow<PlannerProgress?> = planner.progress
    val wifiOnlyDownloads: StateFlow<Boolean> = settings.wifiOnlyDownloads
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    init {
        viewModelScope.launch { planner.messages.collect { msg -> updateContent { it.copy(message = msg) } } }
    }

    private val _uiState = MutableStateFlow<DetailsUiState>(DetailsUiState.Loading)
    val uiState: StateFlow<DetailsUiState> = _uiState.asStateFlow()

    /** Modified build: ongoing source-probe job; cancelled as soon as playback starts. */
    private var probeJob: kotlinx.coroutines.Job? = null
    /** Once the user asks to play, stop probing for good (until a new item is opened). */
    private var playbackRequested: Boolean = false

    /** Modified build: per-show intro/outro skip config, refreshed when the item or settings change. */
    val skipConfig: StateFlow<com.shieldstream.tv.domain.ManualSkipRepository.Config> =
        kotlinx.coroutines.flow.combine(_uiState, manualSkip.changes) { ui, _ ->
            val item = (ui as? DetailsUiState.Content)?.details?.item
            if (item != null) manualSkip.get(
                com.shieldstream.tv.domain.ManualSkipRepository.keyFor(item.title, item.type.name)
            ) else com.shieldstream.tv.domain.ManualSkipRepository.Config()
        }.stateIn(viewModelScope, SharingStarted.Eagerly, com.shieldstream.tv.domain.ManualSkipRepository.Config())

    fun loadSeriesWorks(force: Boolean = false) {
        val current = content() ?: return
        val item = current.details.item
        if (item.type != MediaType.TV) return
        if (!force && (current.seriesWorks is SeriesWorksState.Loading || current.seriesWorks is SeriesWorksState.Ready)) return
        seriesWorksJob?.cancel()
        updateContent { it.copy(seriesWorks = SeriesWorksState.Loading) }
        lateinit var launched: Job
        launched = viewModelScope.launch {
            try {
                val works = catalogRepository.getSeriesWorks(item)
                if (seriesWorksJob !== launched) return@launch
                updateContent { c ->
                    c.copy(
                        seriesWorks = SeriesWorksState.Ready(works),
                        hasMultiSeasonSeries = works.size >= 2 || looksLikeMultiSeasonTitle(item.title),
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                if (seriesWorksJob !== launched) return@launch
                updateContent { c ->
                    c.copy(
                        seriesWorks = SeriesWorksState.Error(texts.get(StringsR.string.details_series_works_error)),
                        hasMultiSeasonSeries = c.hasMultiSeasonSeries || looksLikeMultiSeasonTitle(item.title),
                    )
                }
            }
        }
        seriesWorksJob = launched
    }

    fun ensureSeriesWorksLoaded() {
        val state = content() ?: return
        val emptyOrSingleReady = (state.seriesWorks as? SeriesWorksState.Ready)?.items.orEmpty().size <= 1
        loadSeriesWorks(force = state.seriesWorks is SeriesWorksState.Error || emptyOrSingleReady)
    }

    private fun looksLikeMultiSeasonTitle(title: String): Boolean =
        MULTI_SEASON_TITLE_REGEX.containsMatchIn(title)

    fun saveSkipConfig(enabled: Boolean, introSec: Int, outroSec: Int) {
        val item = (_uiState.value as? DetailsUiState.Content)?.details?.item ?: return
        manualSkip.save(
            com.shieldstream.tv.domain.ManualSkipRepository.keyFor(item.title, item.type.name),
            com.shieldstream.tv.domain.ManualSkipRepository.Config(enabled, introSec, outroSec),
        )
    }

    private val _events = MutableSharedFlow<DetailsEvent>(extraBufferCapacity = 1)
    val events = _events.asSharedFlow()

    private var sourcesJob: Job? = null
    private var episodesJob: Job? = null
    private var ratingsJob: Job? = null
    private var seriesWorksJob: Job? = null
    private var pendingFromStart = false
    private var pendingNext: NextEpisode? = null
    private var requestedAtNs = 0L
    private var detailsLoaded = false
    private var prefetchedSourceTarget: Pair<Int, Int>? = null

    init {
        load()
        viewModelScope.launch {
            watchProgress.progress.collect { map -> updateContent { c -> withProgress(c, map) } }
        }
        viewModelScope.launch {
            myList.entries.collect { list ->
                updateContent { c -> c.copy(inMyList = list.any { it.type == c.details.item.type && it.id == c.details.item.id }) }
            }
        }
        viewModelScope.launch {
            tracking.followedShowIds.collect { ids ->
                updateContent { c -> c.copy(following = c.details.item.id in ids) }
            }
        }
        viewModelScope.launch {
            holder.prefetch.collect { next ->
                val c = content() ?: return@collect
                if (next == null || !c.isSeries || next.showId != c.details.item.id) return@collect
                val ep = (c.episodes as? EpisodesState.Ready)?.episodes
                    ?.firstOrNull { it.season == next.season && it.number == next.episode } ?: return@collect
                if (c.selectedEpisode == ep && (c.sources is SourcesState.Ready || c.sources == SourcesState.Loading)) return@collect
                updateContent { it.copy(selectedEpisode = ep) }
                loadSources(ep)
            }
        }
    }

    private fun withProgress(c: DetailsUiState.Content, map: Map<String, WatchProgress>): DetailsUiState.Content {
        val updated = c.copy(progress = map)
        val current = updated.selectedEpisode?.takeIf { updated.isSeries } ?: return updated
        if (updated.progressOf(current)?.isWatched != true) return updated
        val episodes = (updated.episodes as? EpisodesState.Ready)?.episodes ?: return updated
        val next = episodes.getOrNull(episodes.indexOf(current) + 1) ?: return updated
        return updated.copy(selectedEpisode = next, sources = SourcesState.Idle)
    }

    fun isBlocked(source: StreamSource): Boolean = source.resolveUrl == null && realDebridRepository.isBlocked(source.infoHash)

    /** Descarta una fuente para este dispositivo y la quita de la lista al momento. */
    fun markSourceBroken(source: StreamSource) {
        viewModelScope.launch {
            settings.markSourceBroken(source.brokenKey())
            updateContent { c ->
                val ready = c.sources as? SourcesState.Ready
                c.copy(
                    brokenSources = c.brokenSources + source.brokenKey(),
                    sources = if (ready != null) {
                        ready.copy(sources = ready.sources.filterNot { it.brokenKey() == source.brokenKey() })
                    } else {
                        c.sources
                    },
                    message = texts.get(StringsR.string.details_source_marked_broken),
                )
            }
        }
    }

    fun toggleSpanishOnly() {
        val enabled = !(content()?.spanishOnly ?: return)
        updateContent { it.copy(spanishOnly = enabled) }
        viewModelScope.launch { settings.setSpanishOnlySources(enabled) }
    }

    private fun loadCollection(id: Int, currentId: String) {
        viewModelScope.launch {
            val collection = runCatching { catalogRepository.getCollection(id) }.getOrNull() ?: return@launch
            if (collection.parts.none { it.id != currentId }) return@launch
            updateContent { it.copy(collection = collection) }
        }
    }

    /** Un episodio al azar de toda la serie (de las temporadas ya emitidas) y a reproducir. */
    fun playRandomEpisode() {
        val c = content() ?: return
        if (!c.isSeries) return
        viewModelScope.launch {
            val seasons = c.details.seasons.filter { it.episodeCount > 0 }
            if (seasons.isEmpty()) return@launch
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            repeat(3) {
                val season = seasons.random()
                val episodes = runCatching { catalogRepository.getEpisodes(c.details.item, season.number) }
                    .getOrDefault(emptyList())
                    .filter { e -> e.airDate.isNullOrBlank() || e.airDate!! <= today }
                if (episodes.isNotEmpty()) {
                    val episode = episodes.random()
                    selectSeason(season.number, preferredEpisode = episode.number, playImmediately = true)
                    return@launch
                }
            }
        }
    }

    fun toggleMyList() {
        val item = content()?.details?.item ?: return
        if (myList.contains(item.type, item.id)) myList.remove(item.type, item.id) else myList.add(item.type, item.id)
    }

    fun toggleFollowing() {
        val item = content()?.details?.item ?: return
        if (item.type == MediaType.TV) tracking.setFollowing(item.id, !tracking.isFollowing(item.id))
    }

    fun loadRatings() {
        val c = content() ?: return
        val item = c.details.item
        val overallTarget = if (c.isSeries) {
            TraktRatingTarget.Show(item.id)
        } else {
            TraktRatingTarget.Movie(item.id)
        }
        val episodeTarget = c.selectedEpisode?.takeIf { c.isSeries }?.let {
            TraktRatingTarget.Episode(item.id, it.season, it.number)
        }
        ratingsJob?.cancel()
        updateContent { it.copy(ratings = TraktRatingsState.Loading) }
        ratingsJob = viewModelScope.launch {
            if (!trakt.isConnected) {
                updateContent { it.copy(ratings = TraktRatingsState.NotConnected) }
                return@launch
            }
            val result = runCatching {
                val overallRating = trakt.getRating(overallTarget)
                val episodeRating = episodeTarget?.let { trakt.getRating(it) }
                TraktRatingsState.Ready(
                    overallRating = overallRating,
                    episodeRating = episodeRating,
                )
            }
            updateContent {
                it.copy(
                    ratings = result.getOrElse {
                        TraktRatingsState.Error(texts.get(StringsR.string.details_ratings_load_error))
                    },
                )
            }
        }
    }

    fun setRating(target: TraktRatingTarget, rating: Int?) {
        val ready = (content()?.ratings as? TraktRatingsState.Ready) ?: return
        updateContent { it.copy(ratings = ready.copy(saving = true, error = null)) }
        ratingsJob = viewModelScope.launch {
            val result = runCatching { trakt.setRating(target, rating) }
            updateContent { current ->
                val state = current.ratings as? TraktRatingsState.Ready ?: return@updateContent current
                val updated = if (result.isSuccess) {
                    when (target) {
                        is TraktRatingTarget.Episode -> state.copy(episodeRating = rating)
                        else -> state.copy(overallRating = rating)
                    }
                } else state
                current.copy(
                    ratings = updated.copy(
                        saving = false,
                        error = if (result.isFailure) texts.get(StringsR.string.details_rating_save_error) else null,
                    ),
                )
            }
        }
    }

    // ------------------------------------------------------------------ visto / no visto a mano

    fun toggleMovieWatched() {
        val c = _uiState.value as? DetailsUiState.Content ?: return
        if (c.isSeries) return
        val key = WatchProgress.movieKey(c.details.item.id)
        setWatched(listOf(key to c.details.runtimeMinutes?.toLong()), watched = c.progress[key]?.isWatched != true)
    }

    fun toggleEpisodeWatched(episode: Episode) {
        val c = _uiState.value as? DetailsUiState.Content ?: return
        val key = WatchProgress.episodeKey(c.details.item.id, episode.season, episode.number)
        setWatched(listOf(key to episode.runtimeMinutes?.toLong()), watched = c.progressOf(episode)?.isWatched != true)
    }

    fun toggleSeasonWatched() {
        val c = _uiState.value as? DetailsUiState.Content ?: return
        val episodes = (c.episodes as? EpisodesState.Ready)?.episodes.orEmpty()
        if (episodes.isEmpty()) return
        val allWatched = episodes.all { c.progressOf(it)?.isWatched == true }
        setWatched(
            episodes.map { WatchProgress.episodeKey(c.details.item.id, it.season, it.number) to it.runtimeMinutes?.toLong() },
            watched = !allWatched,
        )
    }

    private fun setWatched(entries: List<Pair<String, Long?>>, watched: Boolean) {
        if (entries.isEmpty()) return
        trakt.setWatched(entries.map { it.first }, watched)
        if (watched) {
            entries.forEach { (key, minutes) ->
                val duration = watchProgress.get(key)?.durationMs?.takeIf { it > 1 } ?: minutes?.times(60_000L) ?: 1L
                watchProgress.save(key, duration, duration)
            }
        } else {
            watchProgress.removeRemote(entries.map { it.first })
        }
    }

    private fun load() {
        playbackRequested = false
        val request = holder.details.value
        if (request == null) {
            _uiState.value = DetailsUiState.Error(texts.get(StringsR.string.details_no_title_selected))
            return
        }
        val item = request.item
        requestedAtNs = request.requestedAtNs
        detailsLoaded = false
        prefetchedSourceTarget = null
        trace("details_opened")
        val prefetchAutoplay = request.playImmediately &&
            (item.type == MediaType.MOVIE || request.target != null)
        // Show the known item metadata (title, backdrop, rating, year) immediately on entry
        // instead of holding on a blank loading spinner while Douban/CMS details load.
        _uiState.value = DetailsUiState.Content(
            CatalogDetails(item),
            detailsLoading = true,
            progress = watchProgress.progress.value,
            inMyList = myList.contains(item.type, item.id),
            following = if (item.type == MediaType.TV) tracking.isFollowing(item.id) else false,
            hasMultiSeasonSeries = item.type == MediaType.TV && looksLikeMultiSeasonTitle(item.title),
        )
        viewModelScope.launch {
            val localAutoplayStarted = if (prefetchAutoplay) {
                val targetEp = if (item.type == MediaType.TV && request.target != null) {
                    Episode(request.target!!.season, request.target!!.number, "", "", null, null)
                } else {
                    null
                }
                content()?.let { current ->
                    playDownloaded(current, targetEp, fromStart = false)
                } ?: false
            } else {
                false
            }
            if (prefetchAutoplay && !localAutoplayStarted) {
                val target = request.target
                if (item.type == MediaType.TV && target != null) {
                    selectSeason(
                        target.season,
                        preferredEpisode = target.number,
                        playImmediately = true,
                        prefetchSources = true,
                    )
                } else {
                    loadSources(episode = null)
                }
            } else if (item.type == MediaType.MOVIE && !localAutoplayStarted) {
                // Preload movie sources in parallel with details so clicking Play is instant.
                loadSources(episode = null)
            }
            val earlySeason = if (item.type == MediaType.TV && (!prefetchAutoplay || localAutoplayStarted)) {
                earlyUnfinishedSeason(item) ?: offlineSeasonsFor(item).firstOrNull()?.number ?: 1
            } else {
                null
            }
            // Start TV source lookup immediately at t=0 in parallel with details/episodes so we
            // don't waste 5–18 seconds waiting for metadata before searching CMS sources.
            val earlyEpisodeTarget = if (item.type == MediaType.TV && !prefetchAutoplay && !localAutoplayStarted) {
                request.target?.let { it.season to it.number } ?: earlyContinueOrFirstTarget(item)
            } else {
                null
            }
            if (earlyEpisodeTarget != null) {
                prefetchedSourceTarget = earlyEpisodeTarget
                trace("source_prefetch_started", "s=${earlyEpisodeTarget.first} e=${earlyEpisodeTarget.second}")
                loadSources(Episode(earlyEpisodeTarget.first, earlyEpisodeTarget.second, "", "", null, null))
            }
            val (rawDetails, prefs, earlyEpisodes) = coroutineScope {
                val detailsJob = async { runCatching { catalogRepository.getDetails(item) }.getOrElse { CatalogDetails(item) } }
                val episodesPrefetchJob = earlySeason?.let { season ->
                    async { runCatching { catalogRepository.getEpisodes(item, season) }.getOrNull() }
                }
                val sFirst = async { settings.spanishFirst.first() }
                val sOnly = async { settings.spanishOnlySources.first() }
                val sExcl = async { settings.sourceExclusions.first() }
                val sBroken = async { settings.brokenSourceIds.first() }
                val sCast = async { settings.showCast.first() }
                Triple(
                    detailsJob.await(),
                    listOf(sFirst.await(), sOnly.await(), sExcl.await(), sBroken.await(), sCast.await()),
                    episodesPrefetchJob?.await(),
                )
            }
            val details = withOfflineFallbackSeasons(rawDetails)
            trace("details_ready")
            val spanishFirst = prefs[0] as Boolean
            val spanishOnly = prefs[1] as Boolean
            @Suppress("UNCHECKED_CAST")
            val sourceExclusions = prefs[2] as com.shieldstream.tv.model.SourceExclusions
            @Suppress("UNCHECKED_CAST")
            val brokenSources = prefs[3] as Set<String>
            val showCast = prefs[4] as Boolean
            updateContent {
                it.copy(
                    details = details,
                    detailsLoading = false,
                    progress = watchProgress.progress.value,
                    inMyList = myList.contains(details.item.type, details.item.id),
                    following = if (details.item.type == MediaType.TV) tracking.isFollowing(details.item.id) else it.following,
                    hasMultiSeasonSeries = it.hasMultiSeasonSeries || (details.item.type == MediaType.TV && looksLikeMultiSeasonTitle(details.item.title)),
                    spanishFirst = spanishFirst,
                    spanishOnly = spanishOnly,
                    sourceExclusions = sourceExclusions,
                    brokenSources = brokenSources,
                    showCast = showCast,
                )
            }
            detailsLoaded = true
            details.collection?.let { ref -> loadCollection(ref.id, details.item.id) }
            if (details.item.type == MediaType.TV) {
                loadSeriesWorks(force = false)
            }
            if (prefetchAutoplay && !localAutoplayStarted) {
                if (item.type == MediaType.MOVIE) {
                    when (content()?.sources) {
                        is SourcesState.Error -> updateContent { it.copy(pendingPlay = false) }
                        SourcesState.Idle -> play()
                        else -> {
                            updateContent { it.copy(pendingPlay = true) }
                            tryStartPendingPlayback()
                        }
                    }
                } else {
                    tryStartPendingPlayback()
                }
                return@launch
            }
            val playImmediately = if (localAutoplayStarted) false else request.playImmediately
            if (details.item.type == MediaType.TV) {
                val requested = request.target?.let { it.season to it.number }
                val (season, episode) = requested
                    ?: continueTarget(details)
                    ?: (details.seasons.firstOrNull()?.number to null)
                if (season != null) {
                    val prefetched = earlyEpisodes?.takeIf { season == earlySeason && !playImmediately && it.isNotEmpty() }
                    if (prefetched != null) {
                        val selected = episode?.let { n -> prefetched.firstOrNull { it.number == n } }
                            ?: prefetched.firstOrNull()
                        updateContent { c ->
                            c.copy(
                                selectedSeason = season,
                                episodes = EpisodesState.Ready(prefetched),
                                selectedEpisode = selected,
                            )
                        }
                        if (selected != null) {
                            val alreadyPrefetched = prefetchedSourceTarget == (season to selected.number) &&
                                content()?.sources != SourcesState.Idle &&
                                content()?.sources !is SourcesState.Error
                            if (!alreadyPrefetched) {
                                loadSources(selected)
                            }
                        } else {
                            updateContent { c ->
                                c.copy(
                                    sources = if (c.sources == SourcesState.Idle) SourcesState.Ready(emptyList()) else c.sources,
                                    probingDone = true,
                                )
                            }
                        }
                    } else {
                        val matchesPrefetch = episode != null && prefetchedSourceTarget == (season to episode) &&
                            content()?.sources != SourcesState.Idle &&
                            content()?.sources !is SourcesState.Error
                        selectSeason(
                            season,
                            preferredEpisode = episode,
                            playImmediately = playImmediately,
                            prefetchSources = matchesPrefetch,
                        )
                    }
                } else {
                    updateContent {
                        it.copy(
                            episodes = EpisodesState.Error(texts.get(StringsR.string.details_no_seasons_available)),
                            sources = if (it.sources == SourcesState.Idle) SourcesState.Ready(emptyList()) else it.sources,
                            probingDone = true,
                        )
                    }
                }
            } else if (playImmediately) {
                play()
            }
        }
    }

    private fun earlyUnfinishedSeason(item: com.shieldstream.tv.model.CatalogItem): Int? {
        val prefix = WatchProgress.showPrefix(item.id)
        val last = watchProgress.progress.value
            .filterKeys { it.startsWith(prefix) }
            .maxByOrNull { it.value.updatedAt } ?: return null
        val season = last.key.removePrefix(prefix).split(':').getOrNull(0)?.toIntOrNull() ?: return null
        return if (!last.value.isWatched) season else null
    }

    private fun earlyContinueOrFirstTarget(item: com.shieldstream.tv.model.CatalogItem): Pair<Int, Int> {
        val prefix = WatchProgress.showPrefix(item.id)
        val last = watchProgress.progress.value
            .filterKeys { it.startsWith(prefix) }
            .maxByOrNull { it.value.updatedAt }
        if (last != null) {
            val parts = last.key.removePrefix(prefix).split(':')
            val s = parts.getOrNull(0)?.toIntOrNull()
            val e = parts.getOrNull(1)?.toIntOrNull()
            if (s != null && e != null) {
                return if (!last.value.isWatched) s to e else s to (e + 1)
            }
        }
        val firstOfflineSeason = offlineSeasonsFor(item).firstOrNull()?.number ?: 1
        return firstOfflineSeason to 1
    }

    private fun continueTarget(details: CatalogDetails): Pair<Int, Int>? {
        val prefix = WatchProgress.showPrefix(details.item.id)
        val last = watchProgress.progress.value
            .filterKeys { it.startsWith(prefix) }
            .maxByOrNull { it.value.updatedAt } ?: return null
        val parts = last.key.removePrefix(prefix).split(':')
        val season = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val episode = parts.getOrNull(1)?.toIntOrNull() ?: return null
        if (!last.value.isWatched) return season to episode

        val episodesInSeason = details.seasons.firstOrNull { it.number == season }?.episodeCount ?: Int.MAX_VALUE
        if (episode < episodesInSeason) return season to episode + 1
        val nextSeason = details.seasons.firstOrNull { it.number > season } ?: return season to episode
        return nextSeason.number to 1
    }

    fun selectSeason(
        season: Int,
        preferredEpisode: Int? = null,
        playImmediately: Boolean = false,
        prefetchSources: Boolean = false,
    ) {
        val content = content() ?: return
        if (preferredEpisode == null && content.selectedSeason == season && content.episodes is EpisodesState.Ready) return
        val keepPrefetched = prefetchSources && preferredEpisode != null &&
            prefetchedSourceTarget == (season to preferredEpisode) &&
            content.sources != SourcesState.Idle &&
            content.sources !is SourcesState.Error
        playbackRequested = false
        episodesJob?.cancel()
        if (!keepPrefetched) {
            sourcesJob?.cancel()
        }
        updateContent {
            it.copy(
                selectedSeason = season,
                episodes = EpisodesState.Loading,
                selectedEpisode = null,
                sources = if (keepPrefetched) it.sources else SourcesState.Idle,
                pendingPlay = false,
            )
        }
        if (prefetchSources && preferredEpisode != null && !keepPrefetched) {
            prefetchedSourceTarget = season to preferredEpisode
            trace("source_prefetch_started")
            loadSources(Episode(season, preferredEpisode, "", "", null, null))
        }
        episodesJob = viewModelScope.launch {
            val loaded = runCatching { catalogRepository.getEpisodes(content.details.item, season) }
            val offlineFallback = offlineEpisodesFor(content.details.item, season)
            val resolvedResult = loaded.fold(
                onSuccess = { eps ->
                    if (eps.isNotEmpty()) Result.success(eps)
                    else if (offlineFallback.isNotEmpty()) Result.success(offlineFallback)
                    else Result.success(emptyList())
                },
                onFailure = { e ->
                    if (offlineFallback.isNotEmpty()) Result.success(offlineFallback) else Result.failure(e)
                },
            )
            resolvedResult
                .onSuccess { eps ->
                    trace("episodes_ready")
                    var episodeToPlay: Episode? = null
                    updateContent { c ->
                        val selected = preferredEpisode?.let { n -> eps.firstOrNull { it.number == n } }
                            ?: eps.firstOrNull()
                        if (playImmediately && c.sources !is SourcesState.Error) episodeToPlay = selected
                        c.copy(
                            episodes = EpisodesState.Ready(eps),
                            selectedEpisode = selected,
                        )
                    }
                    // Modified build: start source lookup + probing as soon as the episode
                    // is selected on entering details, without waiting for a play click.
                    val selectedNow = (content() as? DetailsUiState.Content)?.selectedEpisode
                    if (episodeToPlay == null && selectedNow != null &&
                        content()?.sources == SourcesState.Idle && !prefetchSources) {
                        loadSources(selectedNow)
                    } else if (selectedNow == null) {
                        sourcesJob?.cancel()
                        prefetchedSourceTarget = null
                        updateContent { it.copy(sources = SourcesState.Ready(emptyList()), probingDone = true) }
                    }
                    episodeToPlay?.let { episode ->
                        if (content()?.sources == SourcesState.Idle) {
                            playEpisode(episode)
                        } else {
                            updateContent { it.copy(selectedEpisode = episode, pendingPlay = true) }
                            tryStartPendingPlayback()
                        }
                    }
                    pendingNext?.takeIf { it.season == season }?.let { next ->
                        pendingNext = null
                        eps.firstOrNull { it.number == next.episode }?.let { playEpisode(it) }
                    }
                }
                .onFailure { e ->
                    updateContent {
                        it.copy(
                            episodes = EpisodesState.Error(e.message ?: "Error"),
                            pendingPlay = false,
                        )
                    }
                }
        }
    }

    /** Continue-watching fast path: play the remembered direct URL with zero lookup/probing. */
    private fun tryPlayCached(c: DetailsUiState.Content, fromStart: Boolean): Boolean {
        if (!holder.details.value?.playImmediately.orDefaultFalse()) return false
        val ep = c.selectedEpisode?.takeIf { c.isSeries }
        val key = downloadKey(c, ep) ?: return false
        val url = holder.lastDirectUrl(key) ?: return false
        val savedId = watchProgress.get(key)?.sourceId
        val cached = com.shieldstream.tv.model.StreamSource(
            id = savedId ?: "cached:$key",
            title = c.details.item.title,
            infoHash = "cached-$key",
            fileIdx = null,
            magnet = "",
            quality = com.shieldstream.tv.model.Quality.FHD_1080,
            hdrType = com.shieldstream.tv.model.HdrType.SDR,
            sizeBytes = 0L,
            seeders = null,
            isCached = true,
            directUrl = url,
            fileName = c.details.item.title,
            languages = listOf("ES"),
            provider = "缓存",
        )
        stopProbingForPlayback()
        handoff(c, ep, key, fromStart, listOf(cached))
        return true
    }

    private fun Boolean?.orDefaultFalse(): Boolean = this ?: false

    fun play(fromStart: Boolean = false) {
        stopProbingForPlayback()
        val c = content() ?: return
        pendingFromStart = fromStart
        if (c.isSeries) {
            val ep = c.selectedEpisode ?: return
            playEpisode(ep, fromStart)
            return
        }
        if (playDownloaded(c, episode = null, fromStart = fromStart)) return
        if (tryPlayCached(c, fromStart)) return
        when (val s = c.sources) {
            is SourcesState.Ready -> if (c.eligibleSources(s.sources).isEmpty() && s.pending.isNotEmpty()) {
                pendingFromStart = fromStart
                updateContent { it.copy(pendingPlay = true) }
            } else {
                startPlayback(s.sources, startIndex = 0, fromStart = fromStart)
            }
            SourcesState.Loading -> updateContent { it.copy(pendingPlay = true) }
            SourcesState.Idle, is SourcesState.Error -> {
                updateContent { it.copy(pendingPlay = true) }
                loadSources(episode = null)
            }
        }
    }

    fun playEpisode(episode: Episode, fromStart: Boolean = false) {
        stopProbingForPlayback()
        val c = content() ?: return
        pendingFromStart = fromStart
        if (playDownloaded(c.copy(selectedEpisode = episode), episode, fromStart)) {
            updateContent { it.copy(selectedEpisode = episode) }
            return
        }
        if (tryPlayCached(c.copy(selectedEpisode = episode), fromStart)) return
        val sameEpisode = c.selectedEpisode == episode
        val ready = c.sources as? SourcesState.Ready
        if (sameEpisode && ready != null) {
            if (c.eligibleSources(ready.sources).isEmpty() && ready.pending.isNotEmpty()) {
                updateContent { it.copy(pendingPlay = true) }
                return
            }
            startPlayback(ready.sources, startIndex = 0, fromStart = fromStart)
            return
        }
        updateContent { it.copy(selectedEpisode = episode, pendingPlay = true) }
        if (!(sameEpisode && c.sources == SourcesState.Loading)) loadSources(episode)
    }

    fun ensureSources() {
        val c = content() ?: return
        if (c.sources is SourcesState.Ready || c.sources == SourcesState.Loading) return
        if (c.isSeries && c.selectedEpisode == null) return
        loadSources(c.selectedEpisode)
    }

    /**
     * Fuente elegida a mano: se reproduce esa (aunque esté excluida o no sea castellano: la has elegido tú) y, si
     * falla, se salta a la más parecida (mismo idioma, resolución, HDR, audio...) entre las que están en el debrid
     * y respetan tus filtros, no simplemente a la siguiente de la lista.
     */
    fun playSource(source: StreamSource) {
        stopProbingForPlayback()
        val c = content() ?: return
        val ready = c.sources as? SourcesState.Ready ?: return
        val episode = c.selectedEpisode?.takeIf { c.isSeries }
        val key = downloadKey(c, episode) ?: return
        // Con el cambio automático desactivado (Ajustes), solo esa: si falla, se avisa y se vuelve aquí.
        val switchIfFails = switchFromPickedSource.value
        val queue = if (switchIfFails) {
            val rest = c.eligibleSources(ready.sources.filter { it.id != source.id })
                .filter { it.isCached || it.directUrl != null }
                .distinctBy { it.infoHash.lowercase().ifBlank { it.id } }
            (listOf(source) + com.shieldstream.tv.model.SourceSimilarity.orderBySimilarity(source, rest)).take(MAX_QUEUE)
        } else {
            listOf(source)
        }
        updateContent { it.copy(pendingPlay = false) }
        handoff(c, episode, key, fromStart = false, queue = queue, manualPick = !switchIfFails)
    }

    private val switchFromPickedSource: StateFlow<Boolean> = settings.switchFromPickedSource
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _reopenSources = MutableStateFlow(false)

    /** True cuando hay que volver a abrir la lista de fuentes (la elegida a mano falló); la pantalla lo consume. */
    val reopenSources: StateFlow<Boolean> = _reopenSources.asStateFlow()

    fun sourcesReopened() {
        _reopenSources.value = false
    }

    /** La fuente que se reproduce al pulsar Reproducir (la primera de la cola automática), para marcarla en la lista. */
    fun autoPlaySource(): StreamSource? {
        val c = content() ?: return null
        val ready = c.sources as? SourcesState.Ready ?: return null
        val key = downloadKey(c, c.selectedEpisode?.takeIf { c.isSeries }) ?: return null
        val savedId = watchProgress.get(key)?.sourceId
        val eligible = c.eligibleSources(ready.sources)
        return eligible.firstOrNull { it.id == savedId } ?: eligible.firstOrNull()
    }

    fun consumeMessage() = updateContent { it.copy(message = null) }

    fun onScreenResumed() {
        holder.consumePickedSourceFailure()?.let { reason ->
            updateContent { it.copy(message = texts.get(StringsR.string.details_picked_source_failed, reason)) }
            _reopenSources.value = true
        }
        val next = holder.consumeNextRequest()
        if (next != null) {
            val c = content() ?: return
            val loaded = (c.episodes as? EpisodesState.Ready)?.episodes
                ?.firstOrNull { it.season == next.season && it.number == next.episode }
            if (loaded != null) {
                playEpisode(loaded)
            } else {
                pendingNext = next
                selectSeason(next.season, preferredEpisode = next.episode)
            }
            return
        }
        val current = content() ?: return
        if (current.sources == SourcesState.Idle && (!current.isSeries || current.selectedEpisode != null)) {
            playbackRequested = false
            ensureSources()
        }
    }

    private fun nextEpisodeAfter(c: DetailsUiState.Content, episode: Episode): NextEpisode? {
        val eps = (c.episodes as? EpisodesState.Ready)?.episodes.orEmpty()
        val index = eps.indexOfFirst { it.season == episode.season && it.number == episode.number }
        val show = c.details.item.id
        eps.getOrNull(index + 1)?.takeIf { index >= 0 }?.let { return NextEpisode(show, it.season, it.number, texts.episodeLabel(it)) }
        val nextSeason = c.details.seasons.map { it.number }.filter { it > episode.season }.minOrNull() ?: return null
        return NextEpisode(show, nextSeason, 1, texts.get(StringsR.string.details_next_episode_label, nextSeason))
    }

    fun onScreenHidden() {
        // Modified build: stop probing when leaving the details screen (playback handoff or back).
        cancelProbing()
        if (content()?.pendingPlay == true) updateContent { it.copy(pendingPlay = false) }
    }

    private fun loadSources(episode: Episode?) {
        val c = content() ?: return
        sourcesJob?.cancel()
        updateContent { it.copy(sources = SourcesState.Loading) }
        var sourcesLogged = false
        sourcesJob = viewModelScope.launch {
            val spanishFirst = settings.spanishFirst.first()
            val spanishOnly = settings.spanishOnlySources.first()
            val sourceExclusions = settings.sourceExclusions.first()
            val brokenSources = settings.brokenSourceIds.first()
            val preferredQuality = settings.preferredQuality.first()
            val optimization = settings.deviceOptimization.first()
            val capabilities = deviceCapabilities.capabilities
            val hardwareCodecs = when (optimization) {
                DeviceOptimization.AUTOMATIC -> capabilities.hardwareVideoCodecs
                DeviceOptimization.CUSTOM -> emptySet()
            }
            updateContent {
                it.copy(
                    spanishFirst = spanishFirst,
                    spanishOnly = spanishOnly,
                    sourceExclusions = sourceExclusions,
                    brokenSources = brokenSources,
                )
            }
            // Lo que el servicio activo ya tiene listo, para marcar ⚡ las fuentes de los buscadores propios. Los
            // buscadores van llegando poco a poco: se pregunta solo por los torrents nuevos de cada tanda.
            val checkedHashes = HashSet<String>()
            val debridCached = HashSet<String>()
            catalogRepository.getStreams(c.details.item, episode)
                .map { result ->
                    val unchecked = result.sources
                        .filter { it.resolveUrl == null && it.directUrl == null && !it.infoHash.startsWith("cms-") }
                        .map { it.infoHash.lowercase() }
                        .filter { it !in checkedHashes }.distinct()
                    if (unchecked.isNotEmpty()) {
                        checkedHashes += unchecked
                        val ready = runCatching { debridCache.cachedAmong(unchecked) }
                            .onFailure { android.util.Log.w("Details", "Caché del debrid: ${it.message}") }
                            .getOrDefault(emptySet())
                        debridCached += ready
                        android.util.Log.i("Details", "Caché del debrid: ${ready.size} listos de ${unchecked.size} torrents nuevos")
                    }
                    val knownCached = debridCached + result.sources.filter { it.isCached }.map { it.infoHash.lowercase() }
                    val enriched = result.sources.map {
                        if (it.resolveUrl == null) it.copy(isCached = it.infoHash.lowercase() in knownCached) else it
                    }
                    result to prioritizeSourcesUseCase(
                        enriched,
                        capabilities.supportedHdr,
                        hardwareVideoCodecs = hardwareCodecs,
                        preferSpanish = spanishFirst || spanishOnly,
                        preferred = preferredQuality,
                    )
                }
                // Keep provider parsing, snapshot construction, enrichment and sorting off the UI thread.
                .flowOn(sourceProcessingDispatcher.dispatcher)
                .catch { e ->
                    updateContent {
                        it.copy(
                            sources = SourcesState.Error(texts.get(StringsR.string.details_sources_load_error, e.message ?: e.javaClass.simpleName)),
                            probingDone = true,
                            pendingPlay = false,
                        )
                    }
                }
                .onCompletion { cause ->
                    if (cause == null) {
                        val cur = content()
                        if (cur?.sources == SourcesState.Loading) {
                            updateContent {
                                it.copy(
                                    sources = SourcesState.Ready(emptyList()),
                                    probingDone = true,
                                    pendingPlay = false,
                                )
                            }
                        } else if (cur?.probingDone == false && probeJob == null) {
                            updateContent { it.copy(probingDone = true) }
                        }
                    }
                }
                .collect { (result, sorted) ->
                    if (sorted.isNotEmpty() && !sourcesLogged) {
                        sourcesLogged = true
                        trace("sources_ready", "count=${sorted.size}")
                    }
                    updateContent { it.copy(sources = SourcesState.Ready(sorted, result.unavailable, result.pending)) }
                    startProbing(sorted)
                    tryStartPendingPlayback()
                }
        }
    }

    /**
     * Modified build: probe sources with bounded concurrency (3 at a time), publishing each
     * result as soon as it arrives. Stops early if playback starts (see cancelProbing).
     */
    private fun startProbing(sources: List<com.shieldstream.tv.model.StreamSource>) {
        if (playbackRequested) {
            if (content()?.probingDone == false) {
                updateContent { it.copy(probingDone = true) }
            }
            return
        }
        probeJob?.cancel()
        val metered = sourceProber.isMeteredNetwork()
        val maxCandidates = if (metered) 4 else 12
        // Only direct-playable sources can be probed without a debrid service.
        val candidates = sources.filter { it.directUrl?.startsWith("http") == true }.distinctBy { it.id }.take(maxCandidates)
        if (candidates.isEmpty()) {
            updateContent { it.copy(probingDone = true) }
            return
        }
        // Keep already-completed probes for current candidates so streaming updates from CmsStreams
        // do not wipe and re-probe existing cards.
        val candidateIds = candidates.map { it.id }.toSet()
        val preserved = content()?.sourceProbes.orEmpty().filterKeys { it in candidateIds }
        val pending = candidates.filter { it.id !in preserved }
        updateContent { it.copy(sourceProbes = preserved, probingDone = pending.isEmpty()) }
        if (pending.isEmpty()) return
        probeJob = viewModelScope.launch {
            val gate = Semaphore(if (metered) 2 else 6)
            withTimeoutOrNull(10_000L) {
                coroutineScope {
                    pending.map { src ->
                        launch {
                            val result = gate.withPermit {
                                if (!isActive) return@withPermit null
                                sourceProber.probe(src)
                            } ?: return@launch
                            if (!isActive) return@launch
                            updateContent { ui ->
                                ui.copy(sourceProbes = ui.sourceProbes + (src.id to result))
                            }
                        }
                    }.forEach { it.join() }
                }
            }
            if (isActive) updateContent { it.copy(probingDone = true) }
        }
    }

    /** Modified build: user asked to play - cancel probing and stop future probes. */
    private fun stopProbingForPlayback() {
        playbackRequested = true
        cancelProbing()
    }

    /** Stop probing the moment the user starts playback. */
    private fun cancelProbing() {
        probeJob?.cancel()
        probeJob = null
        if (content()?.probingDone == false) {
            updateContent { it.copy(probingDone = true) }
        }
    }

    private fun tryStartPendingPlayback() {
        val c = content() ?: return
        if (!c.pendingPlay || !detailsLoaded) return
        val ready = c.sources as? SourcesState.Ready ?: return
        // Modified build: start immediately once any source exists. A previously chosen source
        // is enough on its own - don't wait for probing / extra cached sources.
        if (ready.sources.isEmpty()) return
        updateContent { it.copy(pendingPlay = false) }
        startPlayback(ready.sources, startIndex = 0, fromStart = pendingFromStart)
    }

    private fun startPlayback(
        sorted: List<StreamSource>,
        startIndex: Int,
        fromStart: Boolean,
        useSavedSource: Boolean = true,
        includeExcluded: Boolean = false,
    ) {
        val c = content() ?: return
        val item = c.details.item
        val episode = c.selectedEpisode?.takeIf { c.isSeries }
        val key = if (episode != null) {
            WatchProgress.episodeKey(item.id, episode.season, episode.number)
        } else {
            WatchProgress.movieKey(item.id)
        }
        val savedSourceId = if (useSavedSource) watchProgress.get(key)?.sourceId else null
        val savedIndex = sorted.indexOfFirst { it.id == savedSourceId }
        val ordered = if (savedIndex > 0) {
            listOf(sorted[savedIndex]) + sorted.filterIndexed { index, _ -> index != savedIndex }
        } else {
            sorted
        }
        val queue = c.eligibleSources(ordered.drop(startIndex), includeExcluded)
            .distinctBy { it.infoHash.lowercase() }
            .filterIndexed { index, s ->
                index == 0 || s.resolveUrl == null || s.isCached
            }
            .take(MAX_QUEUE)
        if (queue.isEmpty()) {
            updateContent {
                it.copy(
                    message = when {
                        c.spanishOnly -> texts.get(StringsR.string.details_no_spanish_sources_available_for_this_profile_7dd7b1)
                        !includeExcluded && sorted.isNotEmpty() && c.eligibleSources(sorted).isEmpty() ->
                            texts.get(StringsR.string.details_no_sources_match_exclusions)
                        else -> texts.get(StringsR.string.details_no_sources_available_for_this_right_now)
                    },
                    pendingPlay = false,
                )
            }
            return
        }
        handoff(c, episode, key, fromStart, queue)
    }

    /** Lo ya descargado se reproduce del disco, sin esperar a buscar fuentes (funciona sin conexión). */
    private fun playDownloaded(c: DetailsUiState.Content, episode: Episode?, fromStart: Boolean): Boolean {
        val key = downloadKey(c, episode) ?: return false
        val path = downloads.localFileFor(key) ?: return false
        val local = StreamSource(
            id = "LOCAL:$key",
            title = texts.get(StringsR.string.downloads_local_source),
            infoHash = "",
            fileIdx = null,
            magnet = "",
            quality = com.shieldstream.tv.model.Quality.UNKNOWN,
            hdrType = com.shieldstream.tv.model.HdrType.SDR,
            sizeBytes = java.io.File(path).length(),
            seeders = null,
            isCached = true,
            directUrl = android.net.Uri.fromFile(java.io.File(path)).toString(),
            provider = texts.get(StringsR.string.downloads_title),
        )
        handoff(c, episode, key, fromStart, listOf(local))
        return true
    }

    private fun downloadKey(c: DetailsUiState.Content, episode: Episode?): String? {
        val item = c.details.item
        return if (c.isSeries) {
            val ep = episode ?: c.selectedEpisode ?: return null
            WatchProgress.episodeKey(item.id, ep.season, ep.number)
        } else {
            WatchProgress.movieKey(item.id)
        }
    }

    /**
     * Descarga la película, o los episodios indicados (uno, los siguientes, una temporada...), con el tope de calidad
     * elegido. La preparación sigue aunque se salga de la ficha.
     */
    fun download(episodes: List<Episode> = emptyList(), quality: com.shieldstream.tv.model.DownloadQuality = com.shieldstream.tv.model.DownloadQuality.BEST) {
        val c = content() ?: return
        if (c.isSeries && episodes.isEmpty()) return
        message(StringsR.string.downloads_preparing)
        val usePreloaded = episodes.size <= 1 && (!c.isSeries || episodes.singleOrNull() == c.selectedEpisode)
        val preloaded = if (usePreloaded) (c.sources as? SourcesState.Ready)?.sources.orEmpty() else emptyList()
        val probedOk = if (usePreloaded) c.sourceProbes.filterValues { it.ok }.keys else emptySet()
        planner.plan(c.details.item, c.details.originalTitle, episodes, quality, preloaded, probedOk)
    }

    fun pauseDownload(id: String) = downloads.pause(id)
    fun resumeDownload(id: String) = downloads.resume(id)
    fun deleteDownload(id: String) {
        planner.cancel(id)
        downloads.delete(id)
        message(StringsR.string.downloads_deleted)
    }

    fun clearShowDownloads() {
        val item = content()?.details?.item ?: return
        planner.cancelItem(item.id)
        val targets = downloads.downloads.value.filter { it.itemId == item.id && it.type == item.type }
        if (targets.isEmpty()) return
        targets.forEach { downloads.delete(it.id) }
        message(StringsR.string.downloads_deleted)
    }

    private fun withOfflineFallbackSeasons(details: CatalogDetails): CatalogDetails {
        if (details.item.type != MediaType.TV || details.seasons.isNotEmpty()) return details
        val fallback = offlineSeasonsFor(details.item)
        return if (fallback.isEmpty()) details else details.copy(seasons = fallback)
    }

    private fun offlineSeasonsFor(item: com.shieldstream.tv.model.CatalogItem): List<Season> =
        downloads.downloads.value
            .filter { it.itemId == item.id && it.type == MediaType.TV && downloads.localFileFor(it.id) != null }
            .groupBy { it.season ?: 1 }
            .toSortedMap()
            .map { (seasonNum, list) ->
                Season(
                    number = seasonNum,
                    name = texts.get(StringsR.string.details_season_number, seasonNum),
                    episodeCount = list.size,
                )
            }

    private fun offlineEpisodesFor(item: com.shieldstream.tv.model.CatalogItem, season: Int): List<Episode> =
        downloads.downloads.value
            .filter {
                it.itemId == item.id &&
                    it.type == MediaType.TV &&
                    (it.season ?: 1) == season &&
                    it.episode != null &&
                    downloads.localFileFor(it.id) != null
            }
            .sortedBy { it.episode }
            .map { d ->
                val epNum = d.episode!!
                val cleanTitle = d.episodeLabel?.substringAfter(" · ", "")?.takeIf { it.isNotBlank() }
                    ?: texts.get(StringsR.string.details_more_episode, epNum.toString())
                Episode(
                    season = season,
                    number = epNum,
                    title = cleanTitle,
                    overview = "",
                    stillUrl = d.backdropUrl ?: d.posterUrl,
                    runtimeMinutes = null,
                    airDate = null,
                )
            }

    private fun message(id: Int) = updateContent { it.copy(message = texts.get(id)) }

    private fun handoff(
        c: DetailsUiState.Content,
        episode: Episode?,
        key: String,
        fromStart: Boolean,
        queue: List<StreamSource>,
        manualPick: Boolean = false,
    ) {
        val item = c.details.item
        val label = episode?.let { texts.mediaEpisodeLabel(item.title, it) } ?: item.title
        val media = PlaybackMedia(
            type = item.type,
            imdbId = item.imdbId,
            title = item.title,
            originalTitle = c.details.originalTitle,
            year = item.year,
            season = episode?.season,
            episode = episode?.number,
        )
        updateContent { it.copy(pendingPlay = false) }
        // Modified build: remember the first playable direct URL for instant "continue watching".
        holder.rememberDirectUrl(key, queue.firstOrNull()?.directUrl)
        trace("player_handoff", "queue=${queue.size}")
        val seriesContext = if (c.isSeries && episode != null) {
            com.shieldstream.tv.domain.SeriesPlaybackContext(
                item = item,
                originalTitle = c.details.originalTitle,
                seasons = c.details.seasons,
                episodes = (c.episodes as? EpisodesState.Ready)?.episodes.orEmpty(),
            )
        } else null
        holder.playQueue(
            queue,
            label,
            progressKey = key,
            fromStart = fromStart,
            media = media,
            next = episode?.let { nextEpisodeAfter(c, it) },
            requestedAtNs = requestedAtNs,
            manualPick = manualPick,
            seriesContext = seriesContext,
        )
        _events.tryEmit(DetailsEvent.OpenPlayer)
    }

    private fun content(): DetailsUiState.Content? = _uiState.value as? DetailsUiState.Content

    private fun trace(stage: String, details: String = "") {
        if (requestedAtNs == 0L) return
        val totalMs = (System.nanoTime() - requestedAtNs) / 1_000_000
        Log.i(STARTUP_TRACE_TAG, "stage=$stage totalMs=$totalMs" + if (details.isEmpty()) "" else " $details")
    }

    private fun updateContent(transform: (DetailsUiState.Content) -> DetailsUiState.Content) {
        _uiState.update { s -> if (s is DetailsUiState.Content) transform(s) else s }
    }

    private companion object {
        const val STARTUP_TRACE_TAG = "StartupTrace"
        const val MAX_QUEUE = 30
        const val MIN_CACHED_TO_START = 3
        val MULTI_SEASON_TITLE_REGEX = Regex(
            "(?:第[一二三四五六七八九十百零两\\d]+[季部]|(?:Season|Series|Part)\\s*[IVX\\d]+|年番\\s*\\d*|特别篇|前传|后传|番外)",
            RegexOption.IGNORE_CASE,
        )
    }
}
