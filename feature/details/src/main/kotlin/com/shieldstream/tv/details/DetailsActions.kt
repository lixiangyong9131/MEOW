package com.shieldstream.tv.details

import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.domain.TraktRatingTarget
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.input.pointer.pointerInput
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.shieldstream.tv.model.CatalogItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.model.Episode
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.model.DownloadQuality
import com.shieldstream.tv.model.DownloadStatus
import com.shieldstream.tv.model.Download
import com.shieldstream.tv.strings.localizedCode
import com.shieldstream.tv.strings.localizedLabel
import com.shieldstream.tv.strings.localizedShortCode
import com.shieldstream.tv.model.WatchProgress
import com.shieldstream.tv.ui.component.ActionMenuDialog
import com.shieldstream.tv.ui.component.ActionMenuItem
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.CacheStatusPill
import com.shieldstream.tv.ui.component.BottomActionDialog
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.TvButtonEmphasis
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.tvClickable
import java.util.Locale

// Ficha → botones de acción, panel «Más» y descargas.

@Composable
internal fun DetailsActions(
    state: DetailsUiState.Content,
    onToggleSeasonWatched: () -> Unit,
    onToggleMovieWatched: () -> Unit,
    onToggleEpisodeWatched: (Episode) -> Unit,
    onToggleMyList: () -> Unit,
    onToggleFollowing: () -> Unit,
    onRate: (TraktRatingTarget) -> Unit,
    onRandomEpisode: () -> Unit,
    skipSummary: String? = null,
    onOpenSkipSettings: (() -> Unit)? = null,
    downloads: List<Download>,
    allowDownloads: Boolean = true,
    initialDownloadMenu: Boolean = false,
    onDownload: (List<Episode>, DownloadQuality) -> Unit,
    onDownloadAction: (Download) -> Unit,
    onDismiss: () -> Unit,
) {
    var downloadMenu by remember(initialDownloadMenu) { mutableStateOf(allowDownloads && initialDownloadMenu) }
    MoreSidePanel(
        title = state.details.item.title,
        subtitle = state.selectedEpisode?.takeIf { state.isSeries }?.localizedLabel(),
        onBack = { if (downloadMenu && !initialDownloadMenu) downloadMenu = false else onDismiss() },
    ) {
        if (downloadMenu) {
            DownloadOptions(state = state, downloads = downloads, onDownload = onDownload)
            return@MoreSidePanel
        }
        val requester = remember { FocusRequester() }
        LaunchedEffect(Unit) { requester.requestFocusWithRetry() }
        val item = state.details.item
        val ratings = state.ratings as? TraktRatingsState.Ready
        val episode = state.selectedEpisode?.takeIf { state.isSeries }
        val key = if (episode != null) WatchProgress.episodeKey(item.id, episode.season, episode.number) else WatchProgress.movieKey(item.id)
        val download = downloads.firstOrNull { it.id == key }
        var firstAssigned = false
        fun first(): Modifier = if (!firstAssigned) { firstAssigned = true; Modifier.focusRequester(requester) } else Modifier

        if (state.isSeries) {
            if (episode != null) {
                MoreSectionHeader(episode.localizedShortCode())
                val watched = state.progressOf(episode)?.isWatched == true
                MoreRow(
                    text = episodeWatchedLabel(episode, watched),
                    icon = if (watched) AppIcons.Check else LineIcons.Eye,
                    highlighted = watched,
                    onClick = { onToggleEpisodeWatched(episode) },
                    modifier = first(),
                )
                // La descarga de ESTE episodio siempre va aquí: descargarlo, o pausar/borrar si ya está. Varios episodios
                // o la temporada van en la sección de la serie ("Descargar varios…").
                if (allowDownloads) {
                    if (download == null || download.status == DownloadStatus.FAILED) {
                        MoreRow(
                            text = localizedStringResource(StringsR.string.downloads_download_episode),
                            icon = LineIcons.Download,
                            detail = download?.error,
                            onClick = { onDownload(listOf(episode), DownloadQuality.BEST) },
                        )
                    } else {
                        DownloadMoreRow(download, onOpenOptions = { downloadMenu = true }, onDownloadAction = onDownloadAction)
                    }
                }
                val target = TraktRatingTarget.Episode(item.id, episode.season, episode.number)
                MoreRow(
                    text = ratingTargetLabel(state, target) + ratingSuffix(ratings?.episodeRating),
                    icon = LineIcons.Star,
                    onClick = { onRate(target) },
                )
            }
            MoreSectionHeader(localizedStringResource(StringsR.string.details_more_series))
            seasonWatchedLabel(state)?.let { label ->
                val all = seasonAllWatched(state)
                MoreRow(label, if (all) AppIcons.Check else LineIcons.Eye, onToggleSeasonWatched, highlighted = all, modifier = first())
            }
            MoreRow(
                text = if (state.following) localizedStringResource(StringsR.string.details_following) else localizedStringResource(StringsR.string.details_follow),
                icon = if (state.following) AppIcons.Check else LineIcons.Bookmark,
                highlighted = state.following,
                onClick = onToggleFollowing,
                modifier = first(),
            )
            onOpenSkipSettings?.let { openSkip ->
                MoreRow(
                    text = localizedStringResource(StringsR.string.details_skip_settings),
                    icon = AppIcons.FastForward,
                    detail = skipSummary,
                    onClick = openSkip,
                )
            }
            if (allowDownloads) {
                MoreRow(
                    text = localizedStringResource(StringsR.string.downloads_download_several),
                    icon = LineIcons.Download,
                    detail = localizedStringResource(StringsR.string.downloads_options_hint),
                    onClick = { downloadMenu = true },
                )
            }
            val show = TraktRatingTarget.Show(item.id)
            MoreRow(ratingTargetLabel(state, show) + ratingSuffix(ratings?.overallRating), LineIcons.Star, { onRate(show) })
            if (state.details.seasons.isNotEmpty()) {
                MoreRow(localizedStringResource(StringsR.string.details_random_episode), AppIcons.Bolt, onRandomEpisode)
            }
        } else {
            val watched = state.mainProgress?.isWatched == true
            MoreRow(
                text = localizedStringResource(if (watched) StringsR.string.details_watched else StringsR.string.details_mark_watched),
                icon = if (watched) AppIcons.Check else LineIcons.Eye,
                highlighted = watched,
                onClick = onToggleMovieWatched,
                modifier = first(),
            )
            if (allowDownloads) {
                DownloadMoreRow(download, onOpenOptions = { downloadMenu = true }, onDownloadAction = onDownloadAction)
            }
            val movie = TraktRatingTarget.Movie(item.id)
            MoreRow(ratingTargetLabel(state, movie) + ratingSuffix(ratings?.overallRating), LineIcons.Star, { onRate(movie) })
            onOpenSkipSettings?.let { openSkip ->
                MoreRow(
                    text = localizedStringResource(StringsR.string.details_skip_settings),
                    icon = AppIcons.FastForward,
                    detail = skipSummary,
                    onClick = openSkip,
                )
            }
        }
    }
}

/** Fila de descarga del episodio/película: según el estado, descargar (con opciones), pausar, reanudar o borrar. */
@Composable
private fun DownloadMoreRow(download: Download?, onOpenOptions: () -> Unit, onDownloadAction: (Download) -> Unit) {
    when {
        download == null || download.status == DownloadStatus.FAILED -> MoreRow(
            text = localizedStringResource(StringsR.string.downloads_download_options),
            icon = LineIcons.Download,
            detail = download?.error,
            onClick = onOpenOptions,
        )
        download.isDone -> MoreRow(
            text = localizedStringResource(StringsR.string.downloads_delete),
            icon = LineIcons.Delete,
            detail = localizedStringResource(StringsR.string.downloads_downloaded),
            onClick = { onDownloadAction(download) },
        )
        download.isActive -> MoreRow(
            text = localizedStringResource(StringsR.string.downloads_pause),
            icon = AppIcons.Pause,
            detail = localizedStringResource(StringsR.string.downloads_downloading, (download.progress * 100).toInt()),
            progress = download.progress,
            onClick = { onDownloadAction(download) },
        )
        else -> MoreRow(
            text = localizedStringResource(StringsR.string.downloads_resume),
            icon = LineIcons.Download,
            detail = localizedStringResource(StringsR.string.downloads_paused),
            progress = download.progress,
            onClick = { onDownloadAction(download) },
        )
    }
}

/**
 * Opciones de descarga: este episodio, los siguientes, la temporada entera o solo lo que no has visto; y la calidad
 * (lo mejor, o 1080p/720p para que ocupe menos).
 */
@Composable
private fun DownloadOptions(
    state: DetailsUiState.Content,
    downloads: List<Download>,
    onDownload: (List<Episode>, DownloadQuality) -> Unit,
) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { requester.requestFocusWithRetry() }
    var quality by remember { mutableStateOf(DownloadQuality.BEST) }
    val qualityLabel = localizedStringResource(
        when (quality) {
            DownloadQuality.BEST -> StringsR.string.downloads_quality_best
            DownloadQuality.FHD -> StringsR.string.downloads_quality_1080
            DownloadQuality.HD -> StringsR.string.downloads_quality_720
        },
    )
    MoreSectionHeader(localizedStringResource(StringsR.string.downloads_download_options))
    var assigned = false
    fun first(): Modifier = if (!assigned) { assigned = true; Modifier.focusRequester(requester) } else Modifier
    if (!state.isSeries) {
        MoreRow(
            text = localizedStringResource(StringsR.string.downloads_download_movie),
            icon = LineIcons.Download,
            onClick = { onDownload(emptyList(), quality) },
            modifier = first(),
        )
    } else {
        val today = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }
        val season = (state.episodes as? EpisodesState.Ready)?.episodes.orEmpty()
            .filter { it.airDate.isNullOrBlank() || it.airDate!! <= today }
        val downloadedKeys = downloads.filter { it.status != DownloadStatus.FAILED }.map { it.id }.toSet()
        fun key(e: Episode) = WatchProgress.episodeKey(state.details.item.id, e.season, e.number)
        val pending = season.filter { key(it) !in downloadedKeys }
        val current = state.selectedEpisode
        if (current != null && key(current) !in downloadedKeys) {
            MoreRow(
                text = localizedStringResource(StringsR.string.downloads_option_episode, current.localizedCode()),
                icon = LineIcons.Download,
                detail = current.title,
                onClick = { onDownload(listOf(current), quality) },
                modifier = first(),
            )
        }
        if (current != null) {
            val next = season.dropWhile { it != current }.drop(1).filter { key(it) !in downloadedKeys }.take(NEXT_EPISODES)
            if (next.size > 1) {
                MoreRow(
                    text = localizedStringResource(StringsR.string.downloads_option_next, next.size),
                    icon = LineIcons.Download,
                    detail = "${next.first().localizedCode()} – ${next.last().localizedCode()}",
                    onClick = { onDownload(next, quality) },
                    modifier = first(),
                )
            }
        }
        state.selectedSeason?.let { number ->
            if (pending.isNotEmpty()) {
                MoreRow(
                    text = localizedStringResource(StringsR.string.downloads_option_season, number),
                    icon = LineIcons.Download,
                    detail = localizedStringResource(StringsR.string.downloads_option_count, pending.size),
                    onClick = { onDownload(pending, quality) },
                    modifier = first(),
                )
            }
            if (pending.isEmpty()) {
                Text(
                    localizedStringResource(StringsR.string.downloads_season_all_done, number),
                    color = Grey,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                )
            }
            val unwatched = pending.filter { state.progressOf(it)?.isWatched != true }
            if (unwatched.isNotEmpty() && unwatched.size != pending.size) {
                MoreRow(
                    text = localizedStringResource(StringsR.string.downloads_option_unwatched, number),
                    icon = LineIcons.Eye,
                    detail = localizedStringResource(StringsR.string.downloads_option_count, unwatched.size),
                    onClick = { onDownload(unwatched, quality) },
                )
            }
        }
    }
    MoreSectionHeader(localizedStringResource(StringsR.string.downloads_quality))
    MoreRow(
        text = "‹  $qualityLabel  ›",
        icon = AppIcons.Hdr,
        detail = localizedStringResource(StringsR.string.downloads_quality_hint),
        onClick = { quality = DownloadQuality.entries[(quality.ordinal + 1) % DownloadQuality.entries.size] },
        onShift = { d -> quality = DownloadQuality.entries[((quality.ordinal + d) % 3 + 3) % 3] },
        modifier = first(),
    )
}

private const val NEXT_EPISODES = 5

/** Netflix TV style right-hand side drawer with hairline border and crisp inverted focus rows. */
@Composable
internal fun MoreSidePanel(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val adaptive = LocalAdaptiveLayout.current
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .pointerInput(Unit) { detectTapGestures { onBack() } }
            .onBackKey(enabled = true, onBack = onBack),
    ) {
        Row(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .then(
                    if (adaptive.isPhone) Modifier.fillMaxWidth(0.92f).widthIn(max = 420.dp)
                    else Modifier.width(460.dp),
                )
                .pointerInput(Unit) { detectTapGestures { } }
                .background(Color(0xFA101012)),
        ) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.10f)))
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 34.dp, start = 24.dp, end = 24.dp, bottom = 36.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 6.dp),
                ) {
                    Box(
                        Modifier
                            .width(4.dp)
                            .height(22.dp)
                            .background(AppColors.Accent, RoundedCornerShape(2.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            title,
                            color = Color.White,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        subtitle?.let {
                            Text(
                                it,
                                color = Color.White.copy(alpha = 0.62f),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.10f)))
                Spacer(Modifier.height(6.dp))
                content()
            }
        }
    }
}

@Composable
private fun MoreSectionHeader(text: String) {
    Text(
        text.uppercase(java.util.Locale.getDefault()),
        color = Color.White.copy(alpha = 0.45f),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
        modifier = Modifier.padding(start = 10.dp, top = 16.dp, bottom = 6.dp),
    )
}

@Composable
internal fun MoreRow(
    text: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    highlighted: Boolean = false,
    progress: Float? = null,
    onShift: ((Int) -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val fg = Color.White
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .then(
                if (onShift != null) {
                    Modifier.onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft -> { onShift(-1); true }
                            Key.DirectionRight -> { onShift(1); true }
                            else -> false
                        }
                    }
                } else {
                    Modifier
                },
            )
            .padding(vertical = 2.dp)
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f), RoundedCornerShape(6.dp))
            .border(if (focused) 1.dp else 0.dp, if (focused) Color.White.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(6.dp))
            .tvClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text,
                color = fg,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (focused || highlighted) FontWeight.SemiBold else FontWeight.Medium,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            detail?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    color = if (focused) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.58f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            progress?.let { p ->
                Spacer(Modifier.height(5.dp))
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.2f))) {
                    Box(Modifier.fillMaxWidth(p).height(3.dp).background(AppColors.Accent))
                }
            }
        }
        if (highlighted) {
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .size(7.dp)
                    .background(
                        AppColors.Accent,
                        androidx.compose.foundation.shape.CircleShape,
                    ),
            )
        }
    }
}

/**
 * Long-press on an episode card opens this modal instead of silently toggling the watched flag: the
 * gesture had no feedback, so an accidental hold could mark or unmark an episode with no way to tell.
 */
@Composable
internal fun EpisodeActions(
    state: DetailsUiState.Content,
    episode: Episode,
    download: Download?,
    allowDownloads: Boolean = true,
    onDownload: () -> Unit,
    onCancelOrDeleteDownload: (() -> Unit)? = null,
    onPlay: () -> Unit,
    onToggleWatched: () -> Unit,
    onDismiss: () -> Unit,
) {
    val watched = state.progressOf(episode)?.isWatched == true
    val actions = buildList {
        add(ActionMenuItem(localizedStringResource(StringsR.string.details_cancel), LineIcons.Close, onDismiss))
        add(ActionMenuItem(localizedStringResource(StringsR.string.details_episode_play), AppIcons.Play, onPlay))
        if (allowDownloads) {
            when {
                download?.isDone == true -> add(
                    ActionMenuItem(localizedStringResource(StringsR.string.downloads_clear_cache), LineIcons.Delete, onDownload),
                )
                download?.isActive == true -> {
                    add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_pause), AppIcons.Pause, onDownload))
                    onCancelOrDeleteDownload?.let { cancel ->
                        add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_cancel_task), LineIcons.Delete, cancel))
                    }
                }
                download != null && download.status != DownloadStatus.FAILED -> {
                    add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_resume), LineIcons.Download, onDownload))
                    onCancelOrDeleteDownload?.let { cancel ->
                        add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_cancel_task), LineIcons.Delete, cancel))
                    }
                }
                else -> add(
                    ActionMenuItem(localizedStringResource(StringsR.string.downloads_download_episode), LineIcons.Download, onDownload),
                )
            }
        }
        add(
            ActionMenuItem(
                text = localizedStringResource(
                    if (episodeMenuTogglesToWatched(state, episode)) {
                        StringsR.string.details_episode_mark_watched
                    } else {
                        StringsR.string.details_episode_mark_unwatched
                    },
                ),
                icon = if (watched) AppIcons.Check else LineIcons.Eye,
                onClick = onToggleWatched,
            ),
        )
    }
    ActionMenuDialog(
        title = episode.localizedLabel(),
        onDismiss = onDismiss,
        scrimAlpha = 0.88f,
        consumeOpeningKeyRelease = true,
        actions = actions,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EpisodeCachePickerDialog(
    state: DetailsUiState.Content,
    downloadsById: Map<String, Download>,
    showDownloadCount: Int,
    onSelectSeason: (Int) -> Unit,
    onStartCache: (List<Episode>, DownloadQuality) -> Unit,
    onOpenManager: () -> Unit,
    onDismiss: () -> Unit,
) {
    val item = state.details.item
    val seasons = state.details.seasons
    val loadedEpisodes = (state.episodes as? EpisodesState.Ready)?.episodes.orEmpty()
    val today = remember { java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date()) }
    val selectable = remember(loadedEpisodes, downloadsById, today) {
        loadedEpisodes.filter { ep ->
            val aired = ep.airDate.isNullOrBlank() || ep.airDate!! <= today
            val d = downloadsById[WatchProgress.episodeKey(item.id, ep.season, ep.number)]
            aired && (d == null || d.status == DownloadStatus.FAILED)
        }
    }
    val selectableKeys = remember(selectable) {
        selectable.map { WatchProgress.episodeKey(item.id, it.season, it.number) }.toSet()
    }
    var selectedKeys by remember(item.id) { mutableStateOf<Set<String>>(emptySet()) }
    var quality by remember { mutableStateOf(DownloadQuality.BEST) }
    val selectedEpisodes = remember(loadedEpisodes, selectedKeys, selectableKeys) {
        loadedEpisodes.filter { ep ->
            val key = WatchProgress.episodeKey(item.id, ep.season, ep.number)
            key in selectedKeys && key in selectableKeys
        }
    }

    val adaptive = LocalAdaptiveLayout.current
    val tileW = if (adaptive.isPhone) 78.dp else 74.dp
    val tileH = if (adaptive.isPhone) 60.dp else 56.dp
    val sheetTitle = "${localizedStringResource(StringsR.string.downloads_picker_title)} · ${item.title}"

    val sheetContainer: @Composable (@Composable ColumnScope.() -> Unit) -> Unit = { body ->
        if (adaptive.showTouchControls) {
            MobileBottomSheet(
                title = sheetTitle,
                onDismiss = onDismiss,
                content = body,
            )
        } else {
            BottomActionDialog(
                title = sheetTitle,
                onDismiss = onDismiss,
                scrimAlpha = 0.88f,
                bottomPadding = 28.dp,
                content = body,
            )
        }
    }

    sheetContainer {
        Text(
            text = localizedStringResource(StringsR.string.downloads_picker_hint),
            color = Color.White.copy(alpha = 0.65f),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        if (seasons.size > 1) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            ) {
                items(seasons, key = { it.number }) { s ->
                    val active = s.number == state.selectedSeason
                    Text(
                        text = localizedStringResource(StringsR.string.details_season_number, s.number),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier
                            .background(if (active) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                            .border(if (active) 1.dp else 0.dp, if (active) Color.White.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(16.dp))
                            .tvClickable { onSelectSeason(s.number) }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }

        val qualityLabel = localizedStringResource(
            when (quality) {
                DownloadQuality.BEST -> StringsR.string.downloads_quality_best
                DownloadQuality.FHD -> StringsR.string.downloads_quality_1080
                DownloadQuality.HD -> StringsR.string.downloads_quality_720
            },
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        ) {
            PickerChip(
                text = localizedStringResource(StringsR.string.downloads_picker_select_next5),
                enabled = selectable.isNotEmpty(),
                onClick = {
                    val anchor = state.selectedEpisode
                    val startPool = if (anchor != null) {
                        val after = selectable.dropWhile { it.season == anchor.season && it.number < anchor.number }
                        after.ifEmpty { selectable }
                    } else {
                        selectable
                    }
                    selectedKeys = startPool.take(5)
                        .map { WatchProgress.episodeKey(item.id, it.season, it.number) }
                        .toSet()
                },
            )
            PickerChip(
                text = localizedStringResource(StringsR.string.downloads_picker_select_season),
                enabled = selectable.isNotEmpty(),
                onClick = { selectedKeys = selectableKeys },
            )
            if (selectedEpisodes.isNotEmpty()) {
                PickerChip(
                    text = localizedStringResource(StringsR.string.downloads_picker_clear_selection),
                    enabled = true,
                    onClick = { selectedKeys = emptySet() },
                )
            }
            PickerChip(
                text = "‹ $qualityLabel ›",
                enabled = true,
                onClick = {
                    quality = DownloadQuality.entries[(quality.ordinal + 1) % DownloadQuality.entries.size]
                },
            )
        }

        when (state.episodes) {
            EpisodesState.Loading -> Box(
                Modifier.fillMaxWidth().height(140.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            }
            is EpisodesState.Error -> Text(
                text = state.episodes.message,
                color = Color(0xFFFF8A80),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 18.dp),
            )
            is EpisodesState.Ready -> {
                if (loadedEpisodes.isEmpty()) {
                    Text(
                        text = localizedStringResource(StringsR.string.details_no_episodes_fallback),
                        color = Color.White.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 18.dp),
                    )
                } else {
                    if (adaptive.showTouchControls) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 72.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .padding(vertical = 4.dp),
                        ) {
                            gridItems(loadedEpisodes, key = { WatchProgress.episodeKey(item.id, it.season, it.number) }) { ep ->
                                val key = WatchProgress.episodeKey(item.id, ep.season, ep.number)
                                val d = downloadsById[key]
                                val isDone = d?.isDone == true
                                val isActive = d?.isActive == true
                                val isPaused = d != null && !isDone && !isActive && d.status != DownloadStatus.FAILED
                                val canPick = key in selectableKeys
                                val checked = key in selectedKeys && canPick
                                val shape = RoundedCornerShape(8.dp)
                                val bg = when {
                                    isDone -> Color(0xFF28181B)
                                    isActive || isPaused -> Color(0xFF3A191D)
                                    checked -> Color.White.copy(alpha = 0.18f)
                                    else -> Color.White.copy(alpha = 0.06f)
                                }
                                val borderColor = when {
                                    isDone -> AppColors.Accent.copy(alpha = 0.72f)
                                    isActive -> AppColors.Accent
                                    checked -> Color.White.copy(alpha = 0.34f)
                                    else -> Color.White.copy(alpha = 0.12f)
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(tileH)
                                        .clip(shape)
                                        .background(bg)
                                        .border(1.dp, borderColor, shape)
                                        .tvClickable(enabled = canPick) {
                                            selectedKeys = if (checked) selectedKeys - key else selectedKeys + key
                                        },
                                ) {
                                    Text(
                                        text = "${ep.number}",
                                        color = when {
                                            checked -> Color.White
                                            isDone -> Color.White.copy(alpha = 0.88f)
                                            canPick -> Color.White
                                            else -> Color.White.copy(alpha = 0.55f)
                                        },
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        modifier = Modifier.align(Alignment.Center),
                                    )
                                    if (isDone) {
                                        CacheStatusPill(
                                            text = "",
                                            isCaching = false,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(3.dp),
                                        )
                                    } else if (isActive) {
                                        CacheStatusPill(
                                            text = "${(d!!.progress * 100).toInt()}%",
                                            isCaching = true,
                                            progress = d.progress,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(3.dp),
                                        )
                                    } else {
                                        val cornerText = when {
                                            isPaused -> "⏸"
                                            checked -> "✓"
                                            else -> ""
                                        }
                                        if (cornerText.isNotEmpty()) {
                                            Text(
                                                text = cornerText,
                                                color = when {
                                                    checked -> Color.White
                                                    isActive -> Color(0xFFFF8A80)
                                                    else -> Color.White.copy(alpha = 0.7f)
                                                },
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(top = 3.dp, end = 5.dp),
                                            )
                                        }
                                    }
                                    if (isActive) {
                                        Box(
                                            Modifier
                                                .align(Alignment.BottomStart)
                                                .fillMaxWidth()
                                                .height(2.dp)
                                                .background(Color.White.copy(alpha = 0.15f)),
                                        ) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth(d!!.progress.coerceIn(0f, 1f))
                                                    .fillMaxHeight()
                                                    .background(AppColors.Accent),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            ) {
                                loadedEpisodes.forEach { ep ->
                                    val key = WatchProgress.episodeKey(item.id, ep.season, ep.number)
                                    val d = downloadsById[key]
                                    val isDone = d?.isDone == true
                                    val isActive = d?.isActive == true
                                    val isPaused = d != null && !isDone && !isActive && d.status != DownloadStatus.FAILED
                                    val canPick = key in selectableKeys
                                    val checked = key in selectedKeys && canPick
                                    val shape = RoundedCornerShape(8.dp)
                                    val bg = when {
                                        isDone -> Color(0xFF28181B)
                                        isActive || isPaused -> Color(0xFF3A191D)
                                        checked -> Color.White.copy(alpha = 0.18f)
                                        else -> Color.White.copy(alpha = 0.06f)
                                    }
                                    val borderColor = when {
                                        isDone -> AppColors.Accent.copy(alpha = 0.72f)
                                        isActive -> AppColors.Accent
                                        checked -> Color.White.copy(alpha = 0.34f)
                                        else -> Color.White.copy(alpha = 0.12f)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .width(tileW)
                                            .height(tileH)
                                            .clip(shape)
                                            .background(bg)
                                            .border(1.dp, borderColor, shape)
                                            .tvClickable(enabled = canPick) {
                                                selectedKeys = if (checked) selectedKeys - key else selectedKeys + key
                                            },
                                    ) {
                                        Text(
                                            text = "${ep.number}",
                                            color = when {
                                                checked -> Color.White
                                                isDone -> Color.White.copy(alpha = 0.90f)
                                                canPick -> Color.White
                                                else -> Color.White.copy(alpha = 0.55f)
                                            },
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                            modifier = Modifier.align(Alignment.Center),
                                        )
                                        val cornerText = when {
                                            isDone -> "✓"
                                            isActive -> "${(d!!.progress * 100).toInt()}%"
                                            isPaused -> "⏸"
                                            checked -> "✓"
                                            else -> ""
                                        }
                                        if (cornerText.isNotEmpty()) {
                                            Text(
                                                text = cornerText,
                                                color = when {
                                                    checked -> Color.White
                                                    isDone -> AppColors.Accent
                                                    isActive -> Color(0xFFFF8A80)
                                                    else -> Color.White.copy(alpha = 0.7f)
                                                },
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(top = 3.dp, end = 5.dp),
                                            )
                                        }
                                        if (isActive) {
                                            Box(
                                                Modifier
                                                    .align(Alignment.BottomStart)
                                                    .fillMaxWidth()
                                                    .height(2.dp)
                                                    .background(Color.White.copy(alpha = 0.15f)),
                                            ) {
                                                Box(
                                                    Modifier
                                                        .fillMaxWidth(d!!.progress.coerceIn(0f, 1f))
                                                        .fillMaxHeight()
                                                        .background(AppColors.Accent),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        if (adaptive.showTouchControls) {
            val startEnabled = selectedEpisodes.isNotEmpty()
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                        .tvClickable(onClick = onOpenManager)
                        .padding(horizontal = 12.dp),
                ) {
                    Icon(
                        AppIcons.List,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = localizedStringResource(StringsR.string.downloads_picker_manage, showDownloadCount),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (startEnabled) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f))
                        .then(
                            if (startEnabled) Modifier.border(1.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(12.dp)) else Modifier,
                        )
                        .tvClickable(enabled = startEnabled) { onStartCache(selectedEpisodes, quality) }
                        .padding(horizontal = 12.dp),
                ) {
                    val fg = if (startEnabled) Color.White else Color.White.copy(alpha = 0.4f)
                    Icon(
                        LineIcons.Download,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = localizedStringResource(StringsR.string.downloads_picker_start_button),
                        color = fg,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (selectedEpisodes.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(19.dp)
                                .clip(CircleShape)
                                .background(AppColors.Accent),
                        ) {
                            Text(
                                text = "${selectedEpisodes.size}",
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                style = TextStyle(
                                    fontSize = 10.sp,
                                    lineHeight = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) {
                TvButton(
                    text = localizedStringResource(StringsR.string.downloads_picker_manage, showDownloadCount),
                    icon = AppIcons.List,
                    onClick = onOpenManager,
                )
                Spacer(Modifier.weight(1f))
                TvButton(
                    text = if (selectedEpisodes.isNotEmpty()) {
                        localizedStringResource(StringsR.string.downloads_picker_start, selectedEpisodes.size)
                    } else {
                        localizedStringResource(StringsR.string.downloads_picker_start_empty)
                    },
                    icon = LineIcons.Download,
                    emphasis = TvButtonEmphasis.Primary,
                    enabled = selectedEpisodes.isNotEmpty(),
                    onClick = { onStartCache(selectedEpisodes, quality) },
                )
            }
        }
    }
}

@Composable
private fun PickerChip(text: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text = text,
        color = if (enabled) Color.White else Color.White.copy(alpha = 0.35f),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = if (enabled) 0.14f else 0.05f))
            .then(if (enabled) Modifier.tvClickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
internal fun DetailsCacheMenuDialog(
    state: DetailsUiState.Content,
    currentDownload: Download?,
    showCachedCount: Int,
    onPlayLocal: () -> Unit,
    onDownloadCurrent: () -> Unit,
    onPauseCurrent: (String) -> Unit,
    onResumeCurrent: (String) -> Unit,
    onDeleteCurrent: (String) -> Unit,
    onOpenBatchOptions: () -> Unit,
    onClearShowAll: () -> Unit,
    onOpenManager: () -> Unit,
    onDismiss: () -> Unit,
) {
    val item = state.details.item
    val episode = state.selectedEpisode?.takeIf { state.isSeries }
    val title = buildString {
        append(item.title)
        episode?.let { append(" · ").append(it.localizedCode()) }
    }
    val actions = buildList {
        if (currentDownload?.isDone == true) {
            add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_play_offline), AppIcons.Play, onPlayLocal))
            if (episode != null) {
                add(
                    ActionMenuItem(
                        localizedStringResource(StringsR.string.downloads_clear_episode_cache, episode.localizedCode()),
                        LineIcons.Delete,
                    ) { onDeleteCurrent(currentDownload.id) },
                )
            } else {
                add(
                    ActionMenuItem(localizedStringResource(StringsR.string.downloads_clear_cache), LineIcons.Delete) {
                        onDeleteCurrent(currentDownload.id)
                    },
                )
            }
        } else if (currentDownload?.isActive == true) {
            add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_pause), AppIcons.Pause) { onPauseCurrent(currentDownload.id) })
            add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_delete), LineIcons.Delete) { onDeleteCurrent(currentDownload.id) })
        } else if (currentDownload != null) {
            add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_resume), LineIcons.Download) { onResumeCurrent(currentDownload.id) })
            add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_delete), LineIcons.Delete) { onDeleteCurrent(currentDownload.id) })
        } else {
            val labelRes = if (episode != null) StringsR.string.downloads_download_episode else StringsR.string.downloads_download_movie
            add(ActionMenuItem(localizedStringResource(labelRes), LineIcons.Download, onDownloadCurrent))
        }
        if (state.isSeries) {
            add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_download_several), LineIcons.Download, onOpenBatchOptions))
            if (showCachedCount > 0) {
                add(
                    ActionMenuItem(
                        localizedStringResource(StringsR.string.downloads_clear_show_cache, showCachedCount),
                        LineIcons.Delete,
                        onClearShowAll,
                    ),
                )
            }
        }
        add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_open_manager), AppIcons.List, onOpenManager))
        add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_cancel), LineIcons.Close, onDismiss))
    }
    ActionMenuDialog(
        title = title,
        onDismiss = onDismiss,
        scrimAlpha = 0.88f,
        actions = actions,
    )
}

/** Touch bottom sheet with swipe-down handle, header close button, and navigation-bar padding. */
@Composable
internal fun MobileBottomSheet(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    sheetModifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val scope = rememberCoroutineScope()
    val dragOffsetY = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableStateOf(0f) }
    val dismissThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = sheetModifier
                .fillMaxWidth()
                .onSizeChanged { sheetHeightPx = it.height.toFloat() }
                .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(Color(0xFF121216))
                .border(
                    1.dp,
                    Color.White.copy(alpha = 0.10f),
                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                )
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp + navBottom),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(dismissThresholdPx) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragOffsetY.value > dismissThresholdPx) {
                                    scope.launch {
                                        val target = sheetHeightPx.coerceAtLeast(1800f)
                                        dragOffsetY.animateTo(target, tween(150, easing = FastOutLinearInEasing))
                                        onDismiss()
                                    }
                                } else {
                                    scope.launch { dragOffsetY.animateTo(0f, tween(150)) }
                                }
                            },
                            onDragCancel = {
                                scope.launch { dragOffsetY.animateTo(0f, tween(150)) }
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                val next = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                scope.launch { dragOffsetY.snapTo(next) }
                            },
                        )
                    },
            ) {
                Box(
                    Modifier
                        .padding(top = 10.dp, bottom = 6.dp)
                        .width(38.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.28f))
                        .align(Alignment.CenterHorizontally),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                color = Color.White.copy(alpha = 0.62f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                            .tvClickable(onClick = onDismiss),
                    ) {
                        Icon(
                            LineIcons.Close,
                            contentDescription = localizedStringResource(StringsR.string.downloads_close_menu),
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            content()
        }
    }
}

@Composable
internal fun SeriesWorksPanel(
    currentTitle: String,
    currentItemId: String,
    seriesState: SeriesWorksState,
    onSelect: (CatalogItem) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    sheetModifier: Modifier = Modifier,
) {
    val adaptive = LocalAdaptiveLayout.current
    val works = (seriesState as? SeriesWorksState.Ready)?.items.orEmpty()
    val panelTitle = localizedStringResource(StringsR.string.details_series_works_title)
    val subtitle = if (works.isNotEmpty()) {
        localizedStringResource(StringsR.string.details_series_works_subtitle, currentTitle, works.size)
    } else {
        currentTitle
    }
    val body: @Composable ColumnScope.() -> Unit = {
        val requester = remember { FocusRequester() }
        when (seriesState) {
            SeriesWorksState.Idle, SeriesWorksState.Loading -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 20.dp),
                ) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = localizedStringResource(StringsR.string.details_series_works_loading),
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            is SeriesWorksState.Error -> {
                Text(
                    text = seriesState.message,
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                )
                if (adaptive.isTv) {
                    LaunchedEffect(Unit) { requester.requestFocusWithRetry() }
                }
                MoreRow(
                    text = localizedStringResource(StringsR.string.details_series_works_retry),
                    icon = AppIcons.List,
                    onClick = onRetry,
                    modifier = Modifier.focusRequester(requester),
                )
            }
            is SeriesWorksState.Ready -> {
                if (works.isEmpty()) {
                    Text(
                        text = localizedStringResource(StringsR.string.details_series_works_empty),
                        color = Color.White.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp),
                    )
                } else {
                    if (adaptive.isTv) {
                        LaunchedEffect(works.size) { requester.requestFocusWithRetry() }
                    }
                    works.forEachIndexed { idx, work ->
                        SeriesWorkRow(
                            item = work,
                            isCurrent = work.id == currentItemId,
                            onClick = { onSelect(work) },
                            modifier = if (idx == 0) Modifier.focusRequester(requester) else Modifier,
                        )
                    }
                }
            }
        }
    }
    if (adaptive.isPhone) {
        MobileBottomSheet(
            title = panelTitle,
            subtitle = subtitle,
            onDismiss = onDismiss,
            sheetModifier = sheetModifier,
        ) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = (adaptive.screenHeightDp * 0.62f).dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                body()
            }
        }
    } else {
        MoreSidePanel(
            title = panelTitle,
            subtitle = subtitle,
            onBack = onDismiss,
            content = body,
        )
    }
}

@Composable
private fun SeriesWorkRow(
    item: CatalogItem,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val fg = Color.White
    val subColor = if (focused) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.62f)
    val meta = buildList {
        item.year?.let { add(it.toString()) }
        item.rating?.takeIf { it > 0f }?.let { add(String.format(Locale.US, "豆瓣 %.1f", it)) }
        if (isCurrent) add(localizedStringResource(StringsR.string.details_series_works_current))
    }.joinToString(" · ").ifBlank { item.overview }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .padding(vertical = 3.dp)
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f), RoundedCornerShape(6.dp))
            .border(if (focused) 1.dp else 0.dp, if (focused) Color.White.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(6.dp))
            .tvClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (!item.posterUrl.isNullOrBlank()) {
            AsyncImage(
                model = item.posterUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(40.dp)
                    .height(56.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = 0.08f)),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                color = fg,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (focused || isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = meta,
                    color = subColor,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isCurrent) {
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .size(7.dp)
                    .background(
                        AppColors.Accent,
                        androidx.compose.foundation.shape.CircleShape,
                    ),
            )
        }
    }
}
