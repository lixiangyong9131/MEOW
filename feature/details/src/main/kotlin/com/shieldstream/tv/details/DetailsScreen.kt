package com.shieldstream.tv.details

import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.domain.TraktRatingTarget
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.shieldstream.tv.model.CatalogDetails
import com.shieldstream.tv.model.DoubanRatingInfo
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.ui.component.downloadIndicatorState
import com.shieldstream.tv.ui.component.busy
import com.shieldstream.tv.ui.component.DownloadIndicator
import com.shieldstream.tv.strings.localizedCode
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.WatchProgress
import com.shieldstream.tv.ui.component.AmbientBackdropImage
import com.shieldstream.tv.ui.component.BakedHeroBackdropImage
import com.shieldstream.tv.ui.component.FeatheredBackdropStage
import com.shieldstream.tv.ui.component.AnimatedCachingCloudIcon
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.CellularCacheConfirmDialog
import com.shieldstream.tv.ui.component.CloudDoneCheckIcon
import com.shieldstream.tv.ui.component.isWifiOrUnmeteredConnected
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.ProvideMinimalScroll
import com.shieldstream.tv.ui.component.TouchBackButton
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.TvButtonEmphasis
import com.shieldstream.tv.ui.component.formatEpisodeDate
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer

internal val Green = Color(0xFF46D369)

internal val Grey = Color(0xFFB3B3B3)

internal val WatchedCountColor = Color.White.copy(alpha = 0.75f)

/** Cached bolt on a focused (white) row: a darker green keeps contrast. */
internal val CachedFocused = Color(0xFF0A8F3C)

internal enum class DetailsBackAction { DISMISS_ACTIONS, DISMISS_SOURCES, EXIT_DETAILS }

internal fun detailsBackAction(actionsOpen: Boolean, panelOpen: Boolean): DetailsBackAction = when {
    actionsOpen -> DetailsBackAction.DISMISS_ACTIONS
    panelOpen -> DetailsBackAction.DISMISS_SOURCES
    else -> DetailsBackAction.EXIT_DETAILS
}

internal fun detailsSourcesVisible(panelOpen: Boolean, actionsOpen: Boolean): Boolean = panelOpen && !actionsOpen

internal fun detailsMoreVisible(@Suppress("UNUSED_PARAMETER") pendingPlay: Boolean): Boolean = false

internal fun upcomingEpisodeDate(airDate: String?, today: String): String? =
    airDate?.takeIf { it.isNotBlank() && it > today }

@Composable
fun DetailsScreen(
    onBack: () -> Unit,
    onPlay: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenPerson: (Int) -> Unit = {},
    onOpenItem: (com.shieldstream.tv.model.CatalogItem) -> Unit = {},
    onOpenTrailer: (List<String>) -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    viewModel: DetailsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.events.collect { event ->
                when (event) {
                    DetailsEvent.OpenPlayer -> onPlay()
                }
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onScreenHidden() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onScreenResumed() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val s = state) {
            DetailsUiState.Loading -> CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
            is DetailsUiState.Error -> Text(
                text = s.message,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
            is DetailsUiState.Content -> DetailsContent(s, viewModel, onBack, onOpenItem, onOpenTrailer, onOpenDownloads)
        }
    }
}

@Composable
private fun DetailsContent(
    state: DetailsUiState.Content,
    viewModel: DetailsViewModel,
    onBack: () -> Unit,
    onOpenItem: (com.shieldstream.tv.model.CatalogItem) -> Unit,
    onOpenTrailer: (List<String>) -> Unit,
    onOpenDownloads: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val downloadList by viewModel.downloadList.collectAsStateWithLifecycle()
    val plannerProgress by viewModel.plannerProgress.collectAsStateWithLifecycle()
    val skipConfig by viewModel.skipConfig.collectAsStateWithLifecycle()
    val wifiOnlyDownloads by viewModel.wifiOnlyDownloads.collectAsStateWithLifecycle()
    var pendingCellularCache by remember { mutableStateOf<(() -> Unit)?>(null) }
    val runWithCellularCheck: (() -> Unit) -> Unit = { action ->
        if (context.isWifiOrUnmeteredConnected()) {
            action()
        } else {
            pendingCellularCache = action
        }
    }
    // El episodio sobre el que se estaba (enfocado), no solo el último abierto: "Más" actúa sobre ese.
    var focusedEpisode by remember { mutableStateOf<Episode?>(null) }
    val menuState = remember(state, focusedEpisode) {
        val focused = focusedEpisode?.takeIf { f -> state.isSeries && f.season == state.selectedSeason }
        if (focused != null) state.copy(selectedEpisode = focused) else state
    }
    var panelOpen by remember { mutableStateOf(false) }
    // La fuente elegida a mano falló (sin cambio automático): se vuelve con la lista abierta para elegir otra.
    val reopenSources by viewModel.reopenSources.collectAsStateWithLifecycle()
    LaunchedEffect(reopenSources) {
        if (reopenSources) {
            panelOpen = true
            viewModel.sourcesReopened()
        }
    }
    var actionsOpen by remember { mutableStateOf(false) }
    var openDownloadsDirectly by remember { mutableStateOf(false) }
    var cacheMenuOpen by rememberSaveable { mutableStateOf(false) }
    var seriesOpen by remember { mutableStateOf(false) }
    var castOpen by remember { mutableStateOf(false) }
    var restoreFocusToSeries by remember { mutableStateOf(false) }
    var skipDialogOpen by remember { mutableStateOf(false) }
    var ratingTarget by remember { mutableStateOf<TraktRatingTarget?>(null) }
    var episodeMenu by remember { mutableStateOf<Episode?>(null) }
    BackHandler(enabled = skipDialogOpen || actionsOpen || cacheMenuOpen || seriesOpen || castOpen || pendingCellularCache != null || episodeMenu != null || !panelOpen) {
        when {
            pendingCellularCache != null -> pendingCellularCache = null
            skipDialogOpen -> skipDialogOpen = false
            cacheMenuOpen -> cacheMenuOpen = false
            castOpen -> castOpen = false
            ratingTarget != null -> ratingTarget = null
            episodeMenu != null -> episodeMenu = null
            seriesOpen -> seriesOpen = false
            else -> when (detailsBackAction(actionsOpen, panelOpen)) {
                DetailsBackAction.DISMISS_ACTIONS -> {
                    actionsOpen = false
                    openDownloadsDirectly = false
                }
                DetailsBackAction.DISMISS_SOURCES -> panelOpen = false
                DetailsBackAction.EXIT_DETAILS -> onBack()
            }
        }
    }

    val playRequester = remember { FocusRequester() }
    val seriesRequester = remember { FocusRequester() }
    val episodeRequester = remember { FocusRequester() }
    var restoreEpisodeKey by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val adaptive = LocalAdaptiveLayout.current
    val inset = if (adaptive.isTv) 56.dp else adaptive.screenEdge
    val statusTop = if (adaptive.isTv) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    LaunchedEffect(Unit) {
        if (adaptive.isTv) {
            withFrameNanos { }
            runCatching { playRequester.requestFocus() }
        }
    }
    LaunchedEffect(panelOpen, actionsOpen, seriesOpen, episodeMenu, skipDialogOpen) {
        if (adaptive.isTv && !panelOpen && !actionsOpen && !seriesOpen && episodeMenu == null && !skipDialogOpen) {
            withFrameNanos { }
            when {
                restoreEpisodeKey != null -> {
                    val restored = runCatching { episodeRequester.requestFocus() }.getOrDefault(false)
                    restoreEpisodeKey = null
                    if (!restored) runCatching { playRequester.requestFocus() }
                }
                restoreFocusToSeries -> {
                    restoreFocusToSeries = false
                    runCatching { seriesRequester.requestFocus() }
                        .onFailure { runCatching { playRequester.requestFocus() } }
                }
                else -> runCatching { playRequester.requestFocus() }
            }
        }
    }

    val item = state.details.item
    val itemDownloads = remember(downloadList, item.id, item.type) {
        downloadList.filter { it.itemId == item.id && it.type == item.type }
    }
    val itemDownloadsById = remember(itemDownloads) { itemDownloads.associateBy { it.id } }
    val currentDownloadKey = if (state.isSeries) {
        state.selectedEpisode?.let { WatchProgress.episodeKey(item.id, it.season, it.number) }
    } else {
        WatchProgress.movieKey(item.id)
    }
    val currentDownload = currentDownloadKey?.let { itemDownloadsById[it] }
    val showCachedCount = remember(itemDownloads) { itemDownloads.count { it.isDone } }
    val isLocallyCached = currentDownload?.isDone == true
    val cacheLabel = if (adaptive.isTv) {
        null
    } else {
        when {
            currentDownload?.isActive == true ->
                localizedStringResource(StringsR.string.downloads_caching_percent, (currentDownload.progress * 100).toInt())
            currentDownload?.isDone == true ->
                if (state.isSeries && showCachedCount > 1) {
                    localizedStringResource(StringsR.string.downloads_cached_count, showCachedCount)
                } else {
                    localizedStringResource(StringsR.string.downloads_cached)
                }
            currentDownload?.status == com.shieldstream.tv.model.DownloadStatus.PAUSED ->
                localizedStringResource(StringsR.string.downloads_paused)
            state.isSeries && showCachedCount > 0 ->
                localizedStringResource(StringsR.string.downloads_cached_count, showCachedCount)
            else -> localizedStringResource(StringsR.string.downloads_offline_cache)
        }
    }
    val cacheIcon = when {
        currentDownload?.isActive == true -> AppIcons.Pause
        currentDownload?.isDone == true -> AppIcons.Check
        else -> LineIcons.Download
    }
    val handleCacheClick: (() -> Unit)? = if (adaptive.isTv) {
        null
    } else {
        {
            if (!state.isSeries && (currentDownload == null || currentDownload.status == com.shieldstream.tv.model.DownloadStatus.FAILED)) {
                runWithCellularCheck { viewModel.download() }
            } else {
                cacheMenuOpen = true
            }
        }
    }
    val interactive = !panelOpen && !actionsOpen && !cacheMenuOpen && !seriesOpen && !castOpen && pendingCellularCache == null && episodeMenu == null

    Box(Modifier.fillMaxSize().onBackKey(enabled = panelOpen && !actionsOpen && !seriesOpen) { panelOpen = false }) {
        val artworkUrl = item.posterUrl ?: item.backdropUrl
        if (artworkUrl != null) {
            if (adaptive.isTv) {
                BakedHeroBackdropImage(
                    url = artworkUrl,
                    stageHeightFraction = 0.96f,
                    heroWidthFraction = 0.43f,
                    topPaddingFraction = 0.030f,
                    endPaddingFraction = 0.075f,
                    verticalBias = -0.05f,
                    leftScrimAlpha = 0.78f,
                    leftScrimMidAlpha = 0.32f,
                    bottomScrimAlpha = 0.74f,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                AmbientBackdropImage(
                    url = artworkUrl,
                    modifier = Modifier.fillMaxSize(),
                )
                FeatheredBackdropStage(
                    heroUrl = artworkUrl,
                    ambientUrl = null,
                    stageHeight = if (adaptive.useBottomNav) 360.dp else 520.dp,
                    heroWidthFraction = if (adaptive.useBottomNav) 0.58f else 0.43f,
                    leftScrimAlpha = 0f,
                    topPadding = if (adaptive.isPhone) 8.dp else 16.dp,
                    endPadding = when {
                        adaptive.isPhone -> 12.dp
                        adaptive.isTablet -> 36.dp
                        else -> 72.dp
                    },
                    verticalBias = -0.05f,
                    fadeBottomToBlack = false,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = 0.78f),
                            0.32f to Color.Black.copy(alpha = 0.32f),
                            0.56f to Color.Transparent,
                        ),
                    ),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.14f),
                            0.52f to Color.Black.copy(alpha = 0.44f),
                            1f to Color.Black.copy(alpha = 0.74f),
                        ),
                    ),
                )
            }
        }

        val pageScroll = rememberScrollState()
        val pageScope = rememberCoroutineScope()
        ProvideMinimalScroll(margin = 72.dp) {
        Column(
            Modifier
                .zIndex(1f)
                .fillMaxSize()
                .verticalScroll(pageScroll)
                .padding(
                    top = (if (adaptive.showTouchControls) 64.dp else 44.dp) + statusTop,
                    bottom = 72.dp,
                ),
        ) {
            if (adaptive.useBottomNav) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = inset),
                ) {
                    InfoBlock(
                        details = state.details,
                        state = state,
                        skipConfig = skipConfig,
                        interactive = interactive,
                        isLocallyCached = isLocallyCached,
                        currentDownload = currentDownload,
                        showCachedCount = showCachedCount,
                        cacheLabel = cacheLabel,
                        cacheIcon = cacheIcon,
                        onCacheClick = handleCacheClick,
                        playRequester = playRequester,
                        seriesRequester = seriesRequester,
                        onPlay = { viewModel.play() },
                        onPlaySource = { source -> viewModel.playSource(source) },
                        onPlayFromStart = { viewModel.play(fromStart = true) },
                        onToggleMyList = { viewModel.toggleMyList() },
                        onOpenActions = { actionsOpen = true },
                        onOpenSeriesWorks = if (state.isSeries && state.hasMultiSeasonSeries) {
                            {
                                restoreFocusToSeries = true
                                seriesOpen = true
                                viewModel.ensureSeriesWorksLoaded()
                            }
                        } else {
                            null
                        },
                        onTrailer = state.details.trailerKey?.let { first -> { onOpenTrailer(state.details.trailerKeys.ifEmpty { listOf(first) }) } },
                        onCastToTv = if (!adaptive.isTv) { { castOpen = true } } else null,
                        onOpenSourcesPanel = { panelOpen = true },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(16.dp))
                    DoubanRatingCard(
                        rating = state.details.doubanRating,
                        fallbackScore = item.rating,
                        loading = state.detailsLoading,
                        compactFullWidth = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = inset),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    InfoBlock(
                        details = state.details,
                        state = state,
                        skipConfig = skipConfig,
                        interactive = interactive,
                        isLocallyCached = isLocallyCached,
                        currentDownload = currentDownload,
                        showCachedCount = showCachedCount,
                        cacheLabel = cacheLabel,
                        cacheIcon = cacheIcon,
                        onCacheClick = handleCacheClick,
                        playRequester = playRequester,
                        seriesRequester = seriesRequester,
                        onPlay = { viewModel.play() },
                        onPlaySource = { source -> viewModel.playSource(source) },
                        onPlayFromStart = { viewModel.play(fromStart = true) },
                        onToggleMyList = { viewModel.toggleMyList() },
                        onOpenActions = { actionsOpen = true },
                        onOpenSeriesWorks = if (state.isSeries && state.hasMultiSeasonSeries) {
                            {
                                restoreFocusToSeries = true
                                seriesOpen = true
                                viewModel.ensureSeriesWorksLoaded()
                            }
                        } else {
                            null
                        },
                        onTrailer = state.details.trailerKey?.let { first -> { onOpenTrailer(state.details.trailerKeys.ifEmpty { listOf(first) }) } },
                        onCastToTv = if (!adaptive.isTv) { { castOpen = true } } else null,
                        onOpenSourcesPanel = { panelOpen = true },
                        // Al volver a los botones desde abajo, la página sube del todo: si no, la sinopsis quedaba cortada.
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .onFocusChanged { if (adaptive.isTv && it.hasFocus && pageScroll.value > 0) pageScope.launch { pageScroll.scrollToTopFirmly() } },
                    )
                    DoubanRatingCard(
                        rating = state.details.doubanRating,
                        fallbackScore = item.rating,
                        loading = state.detailsLoading,
                        modifier = Modifier.padding(start = 24.dp, bottom = 6.dp),
                    )
                }
            }

            if (state.isSeries) {
                Spacer(Modifier.height(28.dp))
                SeasonsAndEpisodes(
                    state = state,
                    interactive = interactive,
                    restoreEpisodeKey = restoreEpisodeKey,
                    episodeRequester = episodeRequester,
                    downloads = itemDownloadsById,
                    onSeason = { viewModel.selectSeason(it) },
                    onEpisode = { viewModel.playEpisode(it) },
                    onEpisodeLongPress = { ep ->
                        restoreEpisodeKey = ep.season to ep.number
                        episodeMenu = ep
                    },
                    onEpisodeFocused = { focusedEpisode = it },
                )
            }

            state.collection?.let { saga ->
                Spacer(Modifier.height(28.dp))
                SectionTitle(localizedStringResource(StringsR.string.details_collection, saga.name))
                PosterStrip(
                    items = saga.parts,
                    highlightId = item.id,
                    onItem = { if (interactive && it.id != item.id) onOpenItem(it) },
                )
            }
        }
        }

        val topControlsVisible = !panelOpen && !actionsOpen && !cacheMenuOpen && !seriesOpen && !castOpen && pendingCellularCache == null && episodeMenu == null
        val indicator = downloadIndicatorState(
            downloadList,
            preparing = plannerProgress?.let { "${it.done + 1}/${it.total}" },
        )
        val hasBusyIndicator = !adaptive.isTv && indicator != null && indicator.busy
        if (topControlsVisible && (adaptive.showTouchControls || hasBusyIndicator)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(
                        start = inset,
                        end = inset,
                        top = (if (adaptive.isPhone) 12.dp else 16.dp) + statusTop,
                    )
                    .zIndex(5f),
            ) {
                if (adaptive.showTouchControls) {
                    TouchBackButton(onClick = onBack)
                }
                Spacer(Modifier.weight(1f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (hasBusyIndicator) {
                        DownloadIndicator(
                            state = indicator!!,
                            onClick = onOpenDownloads,
                        )
                    }
                    if (adaptive.isPhone) {
                        state.details.trailerKey?.let { first ->
                            PhoneTopCircleAction(
                                icon = AppIcons.Movie,
                                contentDescription = localizedStringResource(StringsR.string.details_trailer),
                                onClick = { onOpenTrailer(state.details.trailerKeys.ifEmpty { listOf(first) }) },
                            )
                        }
                        PhoneTopCircleAction(
                            icon = AppIcons.Tv,
                            contentDescription = localizedStringResource(StringsR.string.details_cast_to_tv),
                            onClick = { castOpen = true },
                        )
                        PhoneTopCircleAction(
                            icon = if (state.inMyList) AppIcons.Heart else AppIcons.HeartAdd,
                            contentDescription = localizedStringResource(
                                if (state.inMyList) StringsR.string.details_in_my_list else StringsR.string.details_my_list,
                            ),
                            tint = if (state.inMyList) AppColors.Accent else Color.White,
                            onClick = { viewModel.toggleMyList() },
                        )
                    }
                }
            }
        }

        Box(Modifier.fillMaxSize().zIndex(10f)) {
            AnimatedVisibility(
                visible = detailsSourcesVisible(panelOpen, actionsOpen || seriesOpen),
                enter = if (adaptive.isPhone) fadeIn(tween(180)) else fadeIn() + slideInHorizontally { it / 3 },
                exit = if (adaptive.isPhone) fadeOut(tween(160)) else fadeOut() + slideOutHorizontally { it / 3 },
            ) {
                SourcesPanel(
                    state = state,
                    onPick = { source ->
                        panelOpen = false
                        viewModel.playSource(source)
                    },
                    isBlocked = viewModel::isBlocked,
                    onToggleSpanishOnly = viewModel::toggleSpanishOnly,
                    onMarkBroken = viewModel::markSourceBroken,
                    autoPick = remember(state.sources, state.selectedEpisode, state.sourceExclusions, state.brokenSources, state.spanishOnly) {
                        viewModel.autoPlaySource()
                    },
                    onDismiss = { panelOpen = false },
                    sheetModifier = if (adaptive.isPhone) {
                        Modifier.animateEnterExit(
                            enter = slideInVertically(tween(220)) { it },
                            exit = slideOutVertically(tween(180)) { it },
                        )
                    } else {
                        Modifier
                    },
                )
            }
            AnimatedVisibility(
                visible = seriesOpen && !actionsOpen,
                enter = if (adaptive.isPhone) fadeIn(tween(180)) else fadeIn() + slideInHorizontally { it / 3 },
                exit = if (adaptive.isPhone) fadeOut(tween(160)) else fadeOut() + slideOutHorizontally { it / 3 },
            ) {
                SeriesWorksPanel(
                    currentTitle = item.title,
                    currentItemId = item.id,
                    seriesState = state.seriesWorks,
                    onSelect = { selected ->
                        seriesOpen = false
                        if (selected.id != item.id) onOpenItem(selected)
                    },
                    onRetry = { viewModel.loadSeriesWorks(force = true) },
                    onDismiss = { seriesOpen = false },
                    sheetModifier = if (adaptive.isPhone) {
                        Modifier.animateEnterExit(
                            enter = slideInVertically(tween(220)) { it },
                            exit = slideOutVertically(tween(180)) { it },
                        )
                    } else {
                        Modifier
                    },
                )
            }
            AnimatedVisibility(
                visible = castOpen && !actionsOpen && !seriesOpen,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(160)),
            ) {
                LanCastSheet(
                    item = item,
                    season = state.selectedEpisode?.season,
                    episode = state.selectedEpisode?.number,
                    onDismiss = { castOpen = false },
                    sheetModifier = Modifier.animateEnterExit(
                        enter = slideInVertically(tween(220)) { it },
                        exit = slideOutVertically(tween(180)) { it },
                    ),
                )
            }
            if (actionsOpen) {
                val target = ratingTarget
                when {
                    target != null -> RatingPickerDialog(
                        state = state,
                        target = target,
                        ratings = state.ratings,
                        onSave = { viewModel.setRating(target, it) },
                        onRetry = viewModel::loadRatings,
                        onDismiss = { ratingTarget = null },
                    )
                    else -> DetailsActions(
                        state = menuState,
                        onToggleSeasonWatched = {
                            viewModel.toggleSeasonWatched()
                            actionsOpen = false
                        },
                        onToggleMovieWatched = {
                            viewModel.toggleMovieWatched()
                            actionsOpen = false
                        },
                        onToggleEpisodeWatched = { episode ->
                            viewModel.toggleEpisodeWatched(episode)
                            actionsOpen = false
                        },
                        onToggleMyList = {
                            viewModel.toggleMyList()
                            actionsOpen = false
                        },
                        onToggleFollowing = {
                            viewModel.toggleFollowing()
                            actionsOpen = false
                        },
                        onRate = {
                            ratingTarget = it
                            viewModel.loadRatings()
                        },
                        onRandomEpisode = {
                            actionsOpen = false
                            viewModel.playRandomEpisode()
                        },
                        skipSummary = if (skipConfig.enabled && (skipConfig.introSec > 0 || skipConfig.outroSec > 0)) {
                            "${skipConfig.introSec}s / ${skipConfig.outroSec}s"
                        } else {
                            localizedStringResource(StringsR.string.details_skip_off)
                        },
                        onOpenSkipSettings = {
                            actionsOpen = false
                            skipDialogOpen = true
                        },
                        downloads = downloadList,
                        allowDownloads = !adaptive.isTv,
                        initialDownloadMenu = openDownloadsDirectly,
                        onDownload = { episodes, quality ->
                            actionsOpen = false
                            openDownloadsDirectly = false
                            runWithCellularCheck { viewModel.download(episodes, quality) }
                        },
                        onDownloadAction = { d ->
                            actionsOpen = false
                            openDownloadsDirectly = false
                            when {
                                d.isDone -> viewModel.deleteDownload(d.id)
                                d.isActive -> viewModel.pauseDownload(d.id)
                                else -> runWithCellularCheck { viewModel.resumeDownload(d.id) }
                            }
                        },
                        onDismiss = {
                            actionsOpen = false
                            openDownloadsDirectly = false
                        },
                    )
                }
            }

            if (cacheMenuOpen && !adaptive.isTv) {
                if (state.isSeries) {
                    EpisodeCachePickerDialog(
                        state = state,
                        downloadsById = itemDownloadsById,
                        showDownloadCount = itemDownloads.size,
                        onSelectSeason = { season -> viewModel.selectSeason(season) },
                        onStartCache = { episodes, quality ->
                            cacheMenuOpen = false
                            runWithCellularCheck { viewModel.download(episodes, quality) }
                        },
                        onOpenManager = {
                            onOpenDownloads()
                        },
                        onDismiss = { cacheMenuOpen = false },
                    )
                } else {
                    DetailsCacheMenuDialog(
                        state = state,
                        currentDownload = currentDownload,
                        showCachedCount = showCachedCount,
                        onPlayLocal = {
                            cacheMenuOpen = false
                            viewModel.play()
                        },
                        onDownloadCurrent = {
                            cacheMenuOpen = false
                            runWithCellularCheck { viewModel.download() }
                        },
                        onPauseCurrent = { id ->
                            cacheMenuOpen = false
                            viewModel.pauseDownload(id)
                        },
                        onResumeCurrent = { id ->
                            cacheMenuOpen = false
                            runWithCellularCheck { viewModel.resumeDownload(id) }
                        },
                        onDeleteCurrent = { id ->
                            cacheMenuOpen = false
                            viewModel.deleteDownload(id)
                        },
                        onOpenBatchOptions = {
                            cacheMenuOpen = false
                            openDownloadsDirectly = true
                            actionsOpen = true
                        },
                        onClearShowAll = {
                            cacheMenuOpen = false
                            viewModel.clearShowDownloads()
                        },
                        onOpenManager = {
                            onOpenDownloads()
                        },
                        onDismiss = { cacheMenuOpen = false },
                    )
                }
            }

            episodeMenu?.let { episode ->
                val episodeDownload = downloadList.firstOrNull {
                    it.id == WatchProgress.episodeKey(state.details.item.id, episode.season, episode.number)
                }
                EpisodeActions(
                    state = state,
                    episode = episode,
                    download = episodeDownload,
                    allowDownloads = !adaptive.isTv,
                    onDownload = {
                        episodeMenu = null
                        when {
                            episodeDownload?.isDone == true -> viewModel.deleteDownload(episodeDownload.id)
                            episodeDownload?.isActive == true -> viewModel.pauseDownload(episodeDownload.id)
                            episodeDownload != null && episodeDownload.status != com.shieldstream.tv.model.DownloadStatus.FAILED ->
                                runWithCellularCheck { viewModel.resumeDownload(episodeDownload.id) }
                            else -> runWithCellularCheck { viewModel.download(listOf(episode)) }
                        }
                    },
                    onCancelOrDeleteDownload = episodeDownload?.let { d ->
                        {
                            episodeMenu = null
                            viewModel.deleteDownload(d.id)
                        }
                    },
                    onPlay = {
                        episodeMenu = null
                        viewModel.playEpisode(episode)
                    },
                    onToggleWatched = {
                        viewModel.toggleEpisodeWatched(episode)
                        episodeMenu = null
                    },
                    onDismiss = { episodeMenu = null },
                )
            }
        }

        if (skipDialogOpen) {
            SkipSettingsDialog(
                enabled = skipConfig.enabled,
                introSec = skipConfig.introSec,
                outroSec = skipConfig.outroSec,
                onConfig = viewModel::saveSkipConfig,
                onDismiss = { skipDialogOpen = false },
            )
        }
        pendingCellularCache?.let { confirmedAction ->
            CellularCacheConfirmDialog(
                wifiOnlyEnabled = wifiOnlyDownloads,
                onConfirm = {
                    pendingCellularCache = null
                    confirmedAction()
                },
                onDismiss = { pendingCellularCache = null },
            )
        }
        state.message?.let { msg ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp, start = 24.dp, end = 24.dp)
                    .zIndex(20f)
                    .background(Color(0xE6141416), RoundedCornerShape(50))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(
                    text = msg,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
            }
        }
    }

    state.message?.let { msg ->
        LaunchedEffect(msg) {
            kotlinx.coroutines.delay(3500)
            viewModel.consumeMessage()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InfoBlock(
    details: CatalogDetails,
    state: DetailsUiState.Content,
    skipConfig: com.shieldstream.tv.domain.ManualSkipRepository.Config,
    interactive: Boolean,
    isLocallyCached: Boolean = false,
    currentDownload: com.shieldstream.tv.model.Download? = null,
    showCachedCount: Int = 0,
    cacheLabel: String? = null,
    cacheIcon: androidx.compose.ui.graphics.vector.ImageVector = LineIcons.Download,
    onCacheClick: (() -> Unit)? = null,
    playRequester: FocusRequester,
    seriesRequester: FocusRequester,
    onPlay: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onPlayFromStart: () -> Unit,
    onToggleMyList: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenActions: () -> Unit,
    onOpenSeriesWorks: (() -> Unit)?,
    onTrailer: (() -> Unit)?,
    onCastToTv: (() -> Unit)? = null,
    onOpenSourcesPanel: () -> Unit = {},
    onPlaySource: (com.shieldstream.tv.model.StreamSource) -> Unit,
    modifier: Modifier = Modifier,
) {
    val adaptive = LocalAdaptiveLayout.current
    val item = details.item
    val sourcesLoadingForPulse = state.sources is SourcesState.Idle || state.sources is SourcesState.Loading
    val skeletonPulse = rememberDetailsSkeletonPulse(active = state.detailsLoading || sourcesLoadingForPulse)
    val skeletonPrimary = Color.White.copy(alpha = 0.24f * skeletonPulse)
    val skeletonSecondary = Color.White.copy(alpha = 0.16f * skeletonPulse)
    Column(modifier.then(if (adaptive.useBottomNav) Modifier else Modifier.widthIn(max = 580.dp))) {
        if (details.logoUrl != null) {
            AsyncImage(
                model = details.logoUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                modifier = Modifier.heightIn(max = 110.dp).widthIn(max = 420.dp),
            )
        } else {
            Text(
                text = item.title,
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(if (adaptive.isPhone) 10.dp else 14.dp))

        MetaRow(
            details = details,
            state = state,
            skipConfig = skipConfig,
            onOpenSeriesWorks = if (adaptive.isPhone) onOpenSeriesWorks else null,
            interactive = interactive,
        )
        val tags = details.genres.take(4)
        val synopsis = item.overview.ifBlank { details.tagline.orEmpty() }
        // Reserve a stable minimum height for the metadata block so buttons and episodes below
        // do not jump downward when tags/cast/synopsis finish loading from Douban & CMS.
        Column(Modifier.heightIn(min = 148.dp)) {
            if (state.detailsLoading && tags.isEmpty()) {
                Spacer(Modifier.height(if (adaptive.isPhone) 10.dp else 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(56.dp, 48.dp, 52.dp).forEach { w ->
                        Box(
                            Modifier
                                .width(w)
                                .height(24.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(skeletonPrimary),
                        )
                    }
                }
            } else {
                val shownTags = if (tags.isNotEmpty()) tags else listOf(
                    localizedStringResource(
                        if (item.type == com.shieldstream.tv.model.MediaType.TV) StringsR.string.person_shows else StringsR.string.person_movies,
                    ),
                )
                Spacer(Modifier.height(if (adaptive.isPhone) 10.dp else 8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    shownTags.forEach { tag ->
                        Text(
                            text = tag,
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            if (state.detailsLoading && details.cast.isEmpty() && (item.type == com.shieldstream.tv.model.MediaType.TV || details.directors.isEmpty())) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .width(240.dp)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(skeletonSecondary),
                )
            } else {
                if (item.type != com.shieldstream.tv.model.MediaType.TV && details.directors.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = localizedStringResource(
                            StringsR.string.details_directed_by,
                            details.directors.take(2).joinToString(", ") { it.name },
                        ),
                        color = Grey,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (adaptive.useBottomNav) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (details.cast.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = localizedStringResource(
                            StringsR.string.details_starring,
                            details.cast.take(3).joinToString(", ") { it.name },
                        ),
                        color = Grey,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (adaptive.useBottomNav) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            details.nextEpisode?.let { next ->
                val nextCode = next.localizedCode()
                val release = remember(next, nextCode) {
                    listOf(nextCode, next.title, formatEpisodeDate(next.airDate, includeYear = true))
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = localizedStringResource(StringsR.string.details_coming_soon, release),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Modified build: synopsis, two lines by default, focusable expand/collapse button.
            if (synopsis.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                var expanded by remember { mutableStateOf(false) }
                var synopsisFocused by remember { mutableStateOf(false) }
                Text(
                    text = synopsis,
                    color = Color.White.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = localizedStringResource(if (expanded) StringsR.string.details_collapse else StringsR.string.details_expand),
                    color = if (synopsisFocused) Color.White else Color.White.copy(alpha = 0.82f),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .background(
                            if (synopsisFocused) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f),
                            RoundedCornerShape(6.dp),
                        )
                        .border(
                            if (synopsisFocused) 1.dp else 0.dp,
                            if (synopsisFocused) Color.White.copy(alpha = 0.30f) else Color.Transparent,
                            RoundedCornerShape(6.dp),
                        )
                        .onFocusChanged { synopsisFocused = it.isFocused }
                        .horizontalRowBoundary(stopLeft = true, stopRight = true)
                        .tvClickable(enabled = interactive) { expanded = !expanded }
                        .padding(
                            horizontal = if (adaptive.isTv) 10.dp else 14.dp,
                            vertical = if (adaptive.isTv) 4.dp else 8.dp,
                        ),
                )
            } else if (state.detailsLoading) {
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth(0.8f).height(15.dp).clip(RoundedCornerShape(4.dp)).background(skeletonPrimary))
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth(0.55f).height(15.dp).clip(RoundedCornerShape(4.dp)).background(skeletonSecondary))
            } else {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = localizedStringResource(StringsR.string.details_no_synopsis),
                    color = Color.White.copy(alpha = 0.45f),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Spacer(Modifier.height(18.dp))

        val sourcesReady = state.sources as? SourcesState.Ready
        val eligibleCount = remember(sourcesReady, state.sourceExclusions, state.brokenSources, state.spanishOnly) {
            if (sourcesReady != null) state.eligibleSources(sourcesReady.sources).size else 0
        }
        val sourcesLoading = state.sources is SourcesState.Idle ||
            state.sources is SourcesState.Loading ||
            (sourcesReady != null && eligibleCount == 0 && sourcesReady.pending.isNotEmpty())
        val noSourcesTerminal = (sourcesReady != null && eligibleCount == 0 && sourcesReady.pending.isEmpty()) ||
            state.sources is SourcesState.Error

        val progress = state.mainProgress
        val resumable = progress?.isResumable == true
        val episodeCode = state.selectedEpisode?.takeIf { state.isSeries }?.let { ep ->
            if (ep.season == 1) {
                " ${localizedStringResource(StringsR.string.details_more_episode, ep.number)}"
            } else {
                " ${ep.localizedCode()}"
            }
        }.orEmpty()
        val playLabel = when {
            state.pendingPlay -> localizedStringResource(StringsR.string.details_preparing)
            isLocallyCached && resumable -> localizedStringResource(StringsR.string.details_resume_episode, episodeCode)
            isLocallyCached && adaptive.isPhone -> localizedStringResource(StringsR.string.details_play_episode, episodeCode)
            isLocallyCached -> localizedStringResource(StringsR.string.downloads_play_offline)
            sourcesLoading -> localizedStringResource(StringsR.string.details_finding_sources)
            noSourcesTerminal -> localizedStringResource(StringsR.string.details_no_sources)
            resumable -> localizedStringResource(StringsR.string.details_resume_episode, episodeCode)
            else -> localizedStringResource(StringsR.string.details_play_episode, episodeCode)
        }
        val hasCacheButton = cacheLabel != null && onCacheClick != null
        val hasSeriesWorks = onOpenSeriesWorks != null
        val hasTrailer = onTrailer != null
        if (adaptive.isPhone) {
            val playLoading = state.pendingPlay || (sourcesLoading && !isLocallyCached)
            val primaryShape = RoundedCornerShape(10.dp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .background(
                            if (interactive) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.10f),
                            primaryShape,
                        )
                        .border(
                            1.dp,
                            if (interactive) Color.White.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.14f),
                            primaryShape,
                        )
                        .focusRequester(playRequester)
                        .tvClickable(enabled = interactive, onClick = onPlay)
                        .padding(horizontal = 14.dp),
                ) {
                    if (playLoading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = AppIcons.Play,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = playLabel,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasCacheButton) {
                    PhonePrimaryCacheButton(
                        label = cacheLabel!!,
                        currentDownload = currentDownload,
                        isLocallyCached = isLocallyCached,
                        showCachedCount = showCachedCount,
                        isSeries = state.isSeries,
                        enabled = interactive,
                        onClick = onCacheClick!!,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                    )
                }
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = if (adaptive.isTv) Modifier.wrapContentWidth(Alignment.Start, unbounded = true) else Modifier.fillMaxWidth(),
            ) {
                TvButton(
                    text = playLabel,
                    icon = AppIcons.Play,
                    loading = state.pendingPlay || (sourcesLoading && !isLocallyCached),
                    emphasis = TvButtonEmphasis.Primary,
                    onClick = onPlay,
                    enabled = interactive,
                    modifier = Modifier
                        .focusRequester(playRequester)
                        .then(if (adaptive.isTv) Modifier.horizontalRowBoundary(stopLeft = true, stopRight = false) else Modifier),
                )
                if (hasCacheButton) {
                    TvButton(
                        text = cacheLabel!!,
                        icon = cacheIcon,
                        onClick = onCacheClick!!,
                        enabled = interactive,
                    )
                }
                TvButton(
                    text = localizedStringResource(
                        if (state.inMyList) StringsR.string.details_in_my_list else StringsR.string.details_my_list,
                    ),
                    icon = if (state.inMyList) AppIcons.Check else AppIcons.Add,
                    onClick = onToggleMyList,
                    enabled = interactive,
                    modifier = if (adaptive.isTv) Modifier.horizontalRowBoundary(stopLeft = false, stopRight = !hasSeriesWorks && !hasTrailer) else Modifier,
                )
                if (onOpenSeriesWorks != null) {
                    TvButton(
                        text = localizedStringResource(StringsR.string.details_series_works),
                        icon = AppIcons.List,
                        onClick = onOpenSeriesWorks,
                        enabled = interactive,
                        modifier = Modifier
                            .focusRequester(seriesRequester)
                            .then(if (adaptive.isTv) Modifier.horizontalRowBoundary(stopLeft = false, stopRight = !hasTrailer) else Modifier),
                    )
                }
                if (onTrailer != null) {
                    TvButton(
                        text = localizedStringResource(StringsR.string.details_trailer),
                        icon = AppIcons.Movie,
                        onClick = onTrailer,
                        enabled = interactive,
                        modifier = if (adaptive.isTv) Modifier.horizontalRowBoundary(stopLeft = false, stopRight = onCastToTv == null) else Modifier,
                    )
                }
                if (onCastToTv != null) {
                    TvButton(
                        text = localizedStringResource(StringsR.string.details_cast_to_tv),
                        icon = AppIcons.Tv,
                        onClick = onCastToTv,
                        enabled = interactive,
                    )
                }
            }
        }
        val eligibleSourcesList = remember(sourcesReady, state.sourceExclusions, state.brokenSources, state.spanishOnly) {
            if (sourcesReady != null) state.eligibleSources(sourcesReady.sources) else emptyList()
        }
        val probedSources = remember(sourcesReady, state.sourceProbes) {
            sourcesReady?.sources.orEmpty().filter { state.sourceProbes[it.id]?.ok == true }
        }
        val showUnprobedFallback = state.probingDone && probedSources.isEmpty() && eligibleSourcesList.isNotEmpty()
        val displaySources = if (probedSources.isNotEmpty()) probedSources else if (showUnprobedFallback) eligibleSourcesList else emptyList()
        val savedSourceId = state.mainProgress?.sourceId
        val defaultSourceId = remember(displaySources, eligibleSourcesList, savedSourceId) {
            displaySources.firstOrNull { it.id == savedSourceId }?.id
                ?: eligibleSourcesList.firstOrNull { it.id == savedSourceId }?.id
                ?: displaySources.firstOrNull()?.id
                ?: eligibleSourcesList.firstOrNull()?.id
        }
        val probingInFlight = sourcesLoading ||
            (sourcesReady != null && !state.probingDone && probedSources.isEmpty() && eligibleCount > 0)
        Column(Modifier.fillMaxWidth().heightIn(min = 96.dp)) {
            Spacer(Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = when {
                        probedSources.isNotEmpty() ->
                            localizedStringResource(StringsR.string.details_probed_sources_ready) +
                                if (!state.probingDone) localizedStringResource(StringsR.string.details_probed_sources_checking_suffix) else ""
                        showUnprobedFallback -> localizedStringResource(StringsR.string.details_unprobed_sources_ready)
                        isLocallyCached -> localizedStringResource(StringsR.string.downloads_local_ready)
                        probingInFlight -> localizedStringResource(StringsR.string.details_probing_sources)
                        else -> localizedStringResource(StringsR.string.details_no_sources)
                    },
                    color = Grey,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f, fill = false),
                )

            }
            Spacer(Modifier.height(8.dp))
            when {
                displaySources.isNotEmpty() -> {
                    val sourcesRowState = androidx.compose.foundation.lazy.rememberLazyListState()
                    val firstSourceId = displaySources.firstOrNull()?.id
                    val fadeLeft by remember(sourcesRowState) { derivedStateOf { sourcesRowState.canScrollBackward } }
                    val fadeRight by remember(sourcesRowState) { derivedStateOf { sourcesRowState.canScrollForward } }
                    LaunchedEffect(state.details.item.key, state.selectedEpisode?.season, state.selectedEpisode?.number, firstSourceId) {
                        if (!sourcesRowState.isScrollInProgress) {
                            sourcesRowState.scrollToItem(0)
                        }
                    }
                    androidx.compose.foundation.lazy.LazyRow(
                        state = sourcesRowState,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 4.dp, end = 4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                if (fadeLeft) {
                                    val w = 48.dp.toPx().coerceAtMost(size.width * 0.25f)
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.25f),
                                                Color.Black.copy(alpha = 0.78f),
                                                Color.Black,
                                            ),
                                            startX = 0f,
                                            endX = w,
                                        ),
                                        topLeft = Offset.Zero,
                                        size = Size(w, size.height),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                                if (fadeRight) {
                                    val w = 56.dp.toPx().coerceAtMost(size.width * 0.25f)
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Black,
                                                Color.Black.copy(alpha = 0.75f),
                                                Color.Black.copy(alpha = 0.22f),
                                                Color.Transparent,
                                            ),
                                            startX = size.width - w,
                                            endX = size.width,
                                        ),
                                        topLeft = Offset(size.width - w, 0f),
                                        size = Size(w, size.height),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                            },
                    ) {
                        items(displaySources.size, key = { i -> displaySources[i].id }) { i ->
                            val src = displaySources[i]
                            val probe = state.sourceProbes[src.id]
                            ProbeCard(
                                label = probeSourceDisplayName(src, item.title),
                                detail = probe?.summary?.takeIf { it.isNotBlank() } ?: src.quality.label,
                                ok = probe?.ok == true,
                                pingMs = probe?.pingMs,
                                isSelected = src.id == defaultSourceId,
                                onClick = { onPlaySource(src) },
                                modifier = Modifier.horizontalRowBoundary(
                                    stopLeft = i == 0,
                                    stopRight = i == displaySources.lastIndex,
                                ),
                            )
                        }
                    }
                }
                probingInFlight -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(if (adaptive.isPhone) 2 else 3) {
                        Column(
                            Modifier
                                .width(if (adaptive.isPhone) 156.dp else 184.dp)
                                .height(58.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(skeletonSecondary)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(Modifier.width(96.dp).height(12.dp).clip(RoundedCornerShape(3.dp)).background(skeletonPrimary))
                            Spacer(Modifier.height(6.dp))
                            Box(Modifier.width(120.dp).height(10.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.12f * skeletonPulse)))
                        }
                    }
                }
                !isLocallyCached -> Text(
                    text = localizedStringResource(StringsR.string.details_no_probed_sources),
                    color = Color.White.copy(alpha = 0.45f),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        state.mainProgress?.takeIf { it.isResumable }?.let { p ->
            Spacer(Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = if (adaptive.isPhone) Modifier.fillMaxWidth() else Modifier,
            ) {
                WatchBar(
                    fraction = p.fraction,
                    modifier = if (adaptive.isPhone) Modifier.weight(1f) else Modifier.width(240.dp),
                )
                Spacer(Modifier.width(if (adaptive.isPhone) 10.dp else 12.dp))
                Text(
                    text = buildString {
                        state.selectedEpisode?.takeIf { state.isSeries }?.let { ep ->
                            val epText = if (ep.season == 1) {
                                localizedStringResource(StringsR.string.details_more_episode, ep.number)
                            } else {
                                ep.localizedCode()
                            }
                            append(epText).append(" · ")
                        }
                        val left = formatRuntime(((p.remainingMs + 59_999) / 60_000).toInt())
                        append(localizedStringResource(StringsR.string.details_remaining, left))
                    },
                    color = Color.White.copy(alpha = if (adaptive.isPhone) 0.92f else 1f),
                    style = if (adaptive.isPhone) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.heightIn(min = 22.dp), contentAlignment = Alignment.CenterStart) {
            SourcesStatus(state)
        }
    }
}

@Composable
private fun DoubanRatingCard(
    rating: DoubanRatingInfo?,
    fallbackScore: Float?,
    loading: Boolean,
    compactFullWidth: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val shownRating = rating ?: fallbackScore?.takeIf { it > 0f }?.let { score ->
        DoubanRatingInfo(score = score, starCount = score / 2f, voteCount = 0)
    }
    if (shownRating == null) return

    val cardShape = RoundedCornerShape(12.dp)
    val cardBg = Color(0xFF101218).copy(alpha = 0.78f)
    val borderCol = Color.White.copy(alpha = 0.14f)
    val starGold = Color(0xFFFFAC2D)
    val starDim = Color.White.copy(alpha = 0.22f)
    val barGold = Color(0xFFF6C26B)
    val pulse = rememberDetailsSkeletonPulse(active = loading && rating == null)
    val skelLight = Color.White.copy(alpha = 0.22f * pulse)
    val skelMuted = Color.White.copy(alpha = 0.14f * pulse)

    Column(
        modifier = modifier
            .then(if (compactFullWidth) Modifier.fillMaxWidth() else Modifier.width(236.dp))
            .clip(cardShape)
            .background(cardBg)
            .border(1.dp, borderCol, cardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = localizedStringResource(StringsR.string.details_douban_rating),
            color = Color.White.copy(alpha = 0.65f),
            style = MaterialTheme.typography.labelMedium,
        )
        Spacer(Modifier.height(8.dp))
        if (loading && rating == null) {
            Row(Modifier.height(42.dp), verticalAlignment = Alignment.CenterVertically) {
                if ((fallbackScore ?: 0f) > 0f) {
                    Text(
                        text = String.format(Lang.locale, "%.1f", fallbackScore),
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.width(84.dp).height(12.dp).clip(RoundedCornerShape(3.dp)).background(skelLight))
                    Box(Modifier.width(72.dp).height(10.dp).clip(RoundedCornerShape(3.dp)).background(skelMuted))
                }
            }
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(0.55f, 0.80f, 0.45f, 0.25f, 0.15f).forEach { w ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().height(16.dp),
                    ) {
                        Box(Modifier.width(20.dp).height(8.dp).clip(RoundedCornerShape(2.dp)).background(skelMuted))
                        Spacer(Modifier.width(4.dp))
                        Box(
                            Modifier
                                .weight(1f)
                                .height(7.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color.White.copy(alpha = 0.08f * pulse)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(w)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(skelLight),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.width(36.dp).height(8.dp).clip(RoundedCornerShape(2.dp)).background(skelMuted))
                    }
                }
            }
        } else {
            val active = shownRating
            Row(Modifier.height(42.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = String.format(Lang.locale, "%.1f", active.score),
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    val stars = (active.starCount.takeIf { it > 0f } ?: (active.score / 2f)).coerceIn(0f, 5f)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (index in 1..5) {
                            val fill = when {
                                stars >= index -> 1f
                                stars >= index - 0.5f -> 0.5f
                                else -> 0f
                            }
                            RatingStarIcon(fillFraction = fill, filledColor = starGold, emptyColor = starDim)
                        }
                    }
                    if (active.voteCount > 0) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = localizedStringResource(StringsR.string.details_douban_votes, active.voteCount),
                            color = Color(0xFF9FB4CC),
                            fontSize = 11.sp,
                        )
                    }
                }
            }
            if (active.starDistribution.size == 5) {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (star in 5 downTo 1) {
                        val ratio = active.starDistribution[star - 1].coerceIn(0f, 1f)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().height(16.dp),
                        ) {
                            Text(
                                text = "${star}星",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 11.sp,
                                modifier = Modifier.width(24.dp),
                            )
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(Color.White.copy(alpha = 0.10f)),
                            ) {
                                if (ratio > 0f) {
                                    Box(
                                        Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(ratio.coerceAtLeast(0.02f))
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(barGold),
                                    )
                                }
                            }
                            Text(
                                text = String.format(Lang.locale, "%.1f%%", ratio * 100f),
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 11.sp,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(42.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RatingStarIcon(
    fillFraction: Float,
    filledColor: Color,
    emptyColor: Color,
) {
    Canvas(modifier = Modifier.size(13.dp)) {
        val starPath = Path().apply {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outer = size.minDimension / 2f
            val inner = outer * 0.42f
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) outer else inner
                val angle = (-PI / 2.0) + i * (PI / 5.0)
                val x = cx + (r * cos(angle)).toFloat()
                val y = cy + (r * sin(angle)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        drawPath(path = starPath, color = emptyColor)
        if (fillFraction > 0f) {
            clipRect(right = size.width * fillFraction.coerceIn(0f, 1f)) {
                drawPath(path = starPath, color = filledColor)
            }
        }
    }
}

@Composable
private fun rememberDetailsSkeletonPulse(active: Boolean): Float {
    if (!active) return 1f
    val transition = rememberInfiniteTransition(label = "detailsSkeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_000), RepeatMode.Reverse),
        label = "detailsSkeletonPulse",
    )
    return pulse
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetaRow(
    details: CatalogDetails,
    state: DetailsUiState.Content,
    skipConfig: com.shieldstream.tv.domain.ManualSkipRepository.Config,
    onOpenSeriesWorks: (() -> Unit)? = null,
    interactive: Boolean = true,
) {
    val adaptive = LocalAdaptiveLayout.current
    val item = details.item
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(if (adaptive.isPhone) 10.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.heightIn(min = 24.dp),
    ) {
        item.rating?.takeIf { it > 0f }?.let {
            Text(
                text = localizedStringResource(StringsR.string.details_rating, it),
                color = Green,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            )
        }
        item.year?.let {
            Text(it.toString(), color = Color.White, style = MaterialTheme.typography.bodyMedium)
        }
        val duration = when {
            state.isSeries && details.seasons.size > 1 ->
                localizedStringResource(StringsR.string.details_season_count, details.seasons.size)
            state.isSeries && details.seasons.size == 1 -> {
                val epCount = details.seasons.first().episodeCount
                if (epCount > 0) {
                    if (com.shieldstream.tv.model.Lang.current == com.shieldstream.tv.model.AppLanguage.ES) {
                        "$epCount episodios"
                    } else {
                        "共 $epCount 集"
                    }
                } else {
                    details.runtimeMinutes?.let { formatRuntime(it) }
                }
            }
            else -> details.runtimeMinutes?.let { formatRuntime(it) }
        }
        duration?.let {
            Text(it, color = Color.White, style = MaterialTheme.typography.bodyMedium)
        }
        if (onOpenSeriesWorks != null) {
            val worksCount = (state.seriesWorks as? SeriesWorksState.Ready)?.items?.size ?: 0
            Text(
                text = if (worksCount >= 2) {
                    localizedStringResource(StringsR.string.details_series_switcher_count, worksCount)
                } else {
                    localizedStringResource(StringsR.string.details_series_switcher)
                },
                color = Color.White,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.16f))
                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(50))
                    .tvClickable(enabled = interactive, onClick = onOpenSeriesWorks)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
        (state.sources as? SourcesState.Ready)?.sources?.firstOrNull {
            !state.sourceExclusions.excludes(it) && (!state.spanishOnly || it.advertisesSpanishAudio)
        }?.let { best ->
            Badge(best.quality.label)
            if (best.hdrType != HdrType.SDR) {
                Badge(best.hdrType.label)
            }
        }
        if (skipConfig.active) {
            val skipLabel = buildString {
                if (skipConfig.introSec > 0) append("片头 ").append(skipConfig.introSec).append('s')
                if (skipConfig.outroSec > 0) {
                    if (isNotEmpty()) append(" / ")
                    append("片尾 -").append(skipConfig.outroSec).append('s')
                }
            }
            if (skipLabel.isNotEmpty()) {
                Badge(skipLabel)
            }
        }
    }
}

@Composable
private fun Badge(text: String) {
    val shape = RoundedCornerShape(4.dp)
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.92f),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.08f), shape)
            .border(1.dp, Color.White.copy(alpha = 0.30f), shape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

internal fun probeSourceDisplayName(
    source: com.shieldstream.tv.model.StreamSource,
    mediaTitle: String = "",
): String {
    val providerName = source.provider.removePrefix("CMS·").trim()
    val isCms = source.provider.startsWith("CMS")
    if (!isCms && providerName.isNotEmpty()) return providerName
    val rawTitle = source.title.trim()
    val fileSuffix = source.fileName?.trim()?.takeIf { it.isNotEmpty() }
    val titleSuffix = mediaTitle.trim().takeIf { it.isNotEmpty() }
    val stripped = listOfNotNull(fileSuffix, titleSuffix).firstNotNullOfOrNull { suffix ->
        when {
            rawTitle.endsWith(" · $suffix") -> rawTitle.removeSuffix(" · $suffix").trim()
            rawTitle == suffix -> ""
            else -> null
        }
    }
    return stripped?.takeIf { it.isNotEmpty() }
        ?: providerName.takeIf { it.isNotEmpty() }
        ?: rawTitle
}

@Composable
private fun ProbeCard(
    label: String,
    detail: String,
    ok: Boolean,
    pingMs: Long? = null,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val cardWidth = if (LocalAdaptiveLayout.current.isPhone) 156.dp else 184.dp
    val shape = RoundedCornerShape(10.dp)
    val dotColor = when {
        !ok -> Color.White.copy(alpha = 0.28f)
        pingMs != null && pingMs <= 350L -> AppColors.Success
        pingMs != null && pingMs <= 900L -> AppColors.Warning
        else -> AppColors.Success
    }
    val bgColor = when {
        focused -> Color.White.copy(alpha = 0.18f)
        isSelected -> Color.White.copy(alpha = 0.10f)
        else -> Color.White.copy(alpha = 0.05f)
    }
    val borderWidth = if (focused) 1.5.dp else 1.dp
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.42f)
        isSelected -> Color.White.copy(alpha = 0.24f)
        else -> Color.White.copy(alpha = 0.10f)
    }
    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .background(bgColor, shape)
            .border(
                width = borderWidth,
                color = borderColor,
                shape = shape,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(dotColor, CircleShape),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isSelected) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = localizedStringResource(StringsR.string.details_source_default_badge),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                    modifier = Modifier
                        .background(
                            color = Color.White.copy(alpha = 0.20f),
                            shape = RoundedCornerShape(4.dp),
                        )
                        .border(0.8.dp, Color.White.copy(alpha = 0.34f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = detail,
            color = when {
                ok -> Color(0xFF7EC8E3)
                focused -> Color.White.copy(alpha = 0.78f)
                else -> Color.White.copy(alpha = 0.5f)
            },
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (focused) FontWeight.Medium else FontWeight.Normal,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun WatchBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(alpha = 0.3f)),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(AppColors.Accent),
        )
    }
}

@Composable
private fun PhonePrimaryCacheButton(
    label: String,
    currentDownload: com.shieldstream.tv.model.Download?,
    isLocallyCached: Boolean,
    showCachedCount: Int,
    isSeries: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isActive = currentDownload?.isActive == true
    val isCached = isLocallyCached || (isSeries && showCachedCount > 0 && currentDownload == null)
    val isPaused = currentDownload?.status == com.shieldstream.tv.model.DownloadStatus.PAUSED
    val shape = RoundedCornerShape(10.dp)
    val bgColor = when {
        !enabled -> Color.White.copy(alpha = 0.08f)
        isActive || isCached -> Color(0xFF28181B)
        isPaused -> Color(0xFF282419)
        else -> Color(0xFF26262A)
    }
    val borderColor = when {
        !enabled -> Color.White.copy(alpha = 0.08f)
        isActive || isCached -> AppColors.Accent.copy(alpha = 0.72f)
        isPaused -> Color(0xFFF5B83D).copy(alpha = 0.60f)
        else -> Color.White.copy(alpha = 0.14f)
    }
    val textColor = if (!enabled) Color.White.copy(alpha = 0.35f) else Color.White
    Box(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(1.dp, borderColor, shape)
            .tvClickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
        ) {
            when {
                isActive -> AnimatedCachingCloudIcon(
                    modifier = Modifier.size(20.dp),
                    cloudColor = if (enabled) Color.White else Color.White.copy(alpha = 0.35f),
                )
                isCached -> CloudDoneCheckIcon(
                    modifier = Modifier.size(20.dp),
                    cloudColor = if (enabled) Color.White else Color.White.copy(alpha = 0.35f),
                    checkColor = if (enabled) AppColors.Accent else AppColors.Accent.copy(alpha = 0.45f),
                )
                isPaused -> Icon(
                    imageVector = AppIcons.CloudDownload,
                    contentDescription = label,
                    tint = if (enabled) Color(0xFFF5B83D) else Color.White.copy(alpha = 0.35f),
                    modifier = Modifier.size(20.dp),
                )
                else -> Icon(
                    imageVector = AppIcons.CloudDownload,
                    contentDescription = label,
                    tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f),
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                color = textColor,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isActive && currentDownload != null) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.14f)),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(currentDownload.progress.coerceIn(0.05f, 1f))
                        .background(AppColors.Accent),
                )
            }
        }
    }
}

@Composable
private fun PhoneTopCircleAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = Color.White,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.46f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .focusProperties { canFocus = false }
            .clickable(interactionSource = null, indication = null, onClick = onClick),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
    }
}

internal fun formatRuntime(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "$h h $m min"
    }
}

/**
 * Sube la página del todo. Con prioridad alta: el desplazamiento que hace el foco al llegar al botón ("traer a la
 * vista") tiene prioridad normal y, la segunda vez, cancelaba un animateScrollTo(0) normal a medio camino.
 */
private suspend fun androidx.compose.foundation.ScrollState.scrollToTopFirmly() {
    scroll(androidx.compose.foundation.MutatePriority.PreventUserInput) {
        var last = value.toFloat()
        androidx.compose.animation.core.animate(
            initialValue = last,
            targetValue = 0f,
            animationSpec = androidx.compose.animation.core.tween(durationMillis = 260),
        ) { current, _ ->
            scrollBy(current - last)
            last = current
        }
    }
}
