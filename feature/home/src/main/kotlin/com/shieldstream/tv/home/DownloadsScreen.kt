package com.shieldstream.tv.home

import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.shieldstream.tv.domain.DownloadsRepository
import com.shieldstream.tv.domain.NextEpisode
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.SeriesPlaybackContext
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.DownloadStatus
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.PlaybackMedia
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.Season
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.ActionMenuDialog
import com.shieldstream.tv.ui.component.ActionMenuItem
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.CellularCacheConfirmDialog
import com.shieldstream.tv.ui.component.LabeledPosterCard
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.TouchBackButton
import com.shieldstream.tv.ui.component.batchDownloadProgress
import com.shieldstream.tv.ui.component.isWifiOrUnmeteredConnected
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val repository: DownloadsRepository,
    private val holder: SelectedContentHolder,
    private val texts: Texts,
) : ViewModel() {
    val downloads: StateFlow<List<Download>> = repository.downloads

    /**
     * Reproduce el fichero descargado directamente (no hay nada que resolver: es un fichero local), con la misma
     * clave de progreso que desde la ficha para que "Seguir viendo" y Trakt sigan funcionando.
     */
    fun play(download: Download): Boolean {
        val path = repository.localFileFor(download.id) ?: return false
        val source = StreamSource(
            id = "LOCAL:${download.id}",
            title = texts.get(StringsR.string.downloads_local_source),
            infoHash = "",
            fileIdx = null,
            magnet = "",
            quality = Quality.UNKNOWN,
            hdrType = HdrType.SDR,
            sizeBytes = File(path).length(),
            seeders = null,
            isCached = true,
            directUrl = Uri.fromFile(File(path)).toString(),
            provider = texts.get(StringsR.string.downloads_title),
        )
        val cachedPlan = buildCachedSeriesPlan(
            current = download,
            allDownloads = repository.downloads.value,
            hasLocalFile = { id -> repository.localFileFor(id) != null },
            fallbackEpisodeTitle = { epNum -> texts.get(StringsR.string.details_more_episode, epNum.toString()) },
            fallbackSeasonName = { seasonNum -> texts.get(StringsR.string.details_season_number, seasonNum) },
        )
        holder.playQueue(
            sources = listOf(source),
            label = listOfNotNull(download.title, download.episodeLabel).joinToString(" · "),
            progressKey = download.id,
            media = PlaybackMedia(
                type = download.type,
                imdbId = download.imdbId,
                title = download.title,
                originalTitle = download.originalTitle,
                year = download.year,
                season = download.season,
                episode = download.episode,
            ),
            next = cachedPlan?.next,
            seriesContext = cachedPlan?.seriesContext,
        )
        return true
    }

    fun pause(id: String) = repository.pause(id)
    fun resume(id: String) = repository.resume(id)
    fun delete(id: String) = repository.delete(id)
    fun deleteAllForItem(itemId: String) {
        repository.downloads.value
            .filter { it.itemId == itemId }
            .forEach { repository.delete(it.id) }
    }

    fun playItem(item: CatalogItem): Boolean {
        val candidate = repository.downloads.value
            .filter { it.itemId == item.id && it.type == item.type && it.isDone && repository.localFileFor(it.id) != null }
            .sortedWith(compareBy<Download> { it.season ?: Int.MAX_VALUE }.thenBy { it.episode ?: Int.MAX_VALUE }.thenByDescending { it.createdAt })
            .firstOrNull() ?: return false
        return play(candidate)
    }
}

internal data class CachedSeriesPlan(
    val next: NextEpisode?,
    val seriesContext: SeriesPlaybackContext,
)

internal fun buildCachedSeriesPlan(
    current: Download,
    allDownloads: List<Download>,
    hasLocalFile: (String) -> Boolean,
    fallbackEpisodeTitle: (Int) -> String,
    fallbackSeasonName: (Int) -> String,
): CachedSeriesPlan? {
    val currentSeason = current.season ?: return null
    val currentEpisode = current.episode ?: return null
    if (current.type != MediaType.TV) return null

    val ordered = allDownloads
        .filter {
            it.itemId == current.itemId &&
                it.type == MediaType.TV &&
                it.isDone &&
                it.season != null &&
                it.episode != null &&
                hasLocalFile(it.id)
        }
        .sortedWith(
            compareBy<Download> { it.season }
                .thenBy { it.episode }
                .thenByDescending { it.createdAt },
        )
        .distinctBy { it.season to it.episode }
    if (ordered.isEmpty()) return null

    val episodes = ordered.map { ep ->
        val s = ep.season!!
        val e = ep.episode!!
        val parsedTitle = ep.episodeLabel
            ?.substringAfter(" · ", missingDelimiterValue = "")
            ?.trim()
            ?.ifBlank { null }
            ?: fallbackEpisodeTitle(e)
        Episode(
            season = s,
            number = e,
            title = parsedTitle,
            overview = "",
            stillUrl = ep.backdropUrl ?: ep.posterUrl,
            runtimeMinutes = null,
            airDate = null,
        )
    }
    val seasons = episodes
        .groupBy { it.season }
        .entries
        .sortedBy { it.key }
        .map { (seasonNumber, list) ->
            Season(
                number = seasonNumber,
                name = fallbackSeasonName(seasonNumber),
                episodeCount = list.size,
            )
        }
    val currentIndex = episodes.indexOfFirst { it.season == currentSeason && it.number == currentEpisode }
    val nextEp = if (currentIndex >= 0) episodes.getOrNull(currentIndex + 1) else null
    val next = nextEp?.let {
        val code = "S%02dE%02d".format(Locale.US, it.season, it.number)
        NextEpisode(
            showId = current.itemId,
            season = it.season,
            episode = it.number,
            label = if (it.title.isNotBlank()) "$code · ${it.title}" else code,
        )
    }
    val seriesContext = SeriesPlaybackContext(
        item = CatalogItem(
            id = current.itemId,
            type = current.type,
            title = current.title,
            overview = "",
            posterUrl = current.posterUrl,
            backdropUrl = current.backdropUrl,
            year = current.year,
            rating = null,
            imdbId = current.imdbId,
        ),
        originalTitle = current.originalTitle,
        seasons = seasons,
        episodes = episodes,
    )
    return CachedSeriesPlan(next = next, seriesContext = seriesContext)
}

/** Pantalla completa de Descargas (o filtrada a una serie concreta desde "En caché"). */
@Composable
fun DownloadsRoute(
    onPlay: () -> Unit,
    onBack: (() -> Unit)? = null,
    filterItemId: String? = null,
    filterTitle: String? = null,
    onOpenDetails: ((CatalogItem) -> Unit)? = null,
    onOpenShow: ((CatalogItem) -> Unit)? = null,
    viewModel: DownloadsViewModel = hiltViewModel(),
) {
    val adaptive = LocalAdaptiveLayout.current
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val filteredSample = remember(downloads, filterItemId) {
        filterItemId?.let { id -> downloads.firstOrNull { it.itemId == id } }
    }
    val hasFilteredItems = remember(downloads, filterItemId) {
        filterItemId != null && downloads.any { it.itemId == filterItemId }
    }
    val headerTitle = when {
        filterItemId != null -> listOfNotNull(
            filterTitle?.takeIf { it.isNotBlank() } ?: filteredSample?.title,
            localizedStringResource(StringsR.string.home_cached),
        ).joinToString(" · ")
        else -> localizedStringResource(StringsR.string.downloads_title)
    }
    val statusTop = if (adaptive.isTv) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(top = (if (adaptive.isPhone) 16.dp else 36.dp) + statusTop),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = adaptive.screenEdge, end = adaptive.screenEdge, bottom = 8.dp),
        ) {
            if (onBack != null && adaptive.showTouchControls) {
                TouchBackButton(onClick = onBack)
                Spacer(Modifier.width(12.dp))
            }
            Text(
                headerTitle,
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (adaptive.showTouchControls && filterItemId != null && onOpenDetails != null && filteredSample != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    localizedStringResource(StringsR.string.home_view_details),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.14f))
                        .tvClickable {
                            onOpenDetails(
                                CatalogItem(
                                    id = filteredSample.itemId,
                                    imdbId = filteredSample.imdbId,
                                    type = filteredSample.type,
                                    title = filteredSample.title,
                                    overview = "",
                                    posterUrl = filteredSample.posterUrl,
                                    backdropUrl = filteredSample.backdropUrl,
                                    year = filteredSample.year,
                                    rating = null,
                                ),
                            )
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
            if (adaptive.showTouchControls && hasFilteredItems && filterItemId != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    localizedStringResource(StringsR.string.downloads_show_clear_all),
                    color = Color(0xFFFF8A80),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x33FF5252))
                        .tvClickable { viewModel.deleteAllForItem(filterItemId) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
        Box(Modifier.weight(1f)) {
            DownloadsScreen(
                onPlay = onPlay,
                filterItemId = filterItemId,
                onOpenShow = onOpenShow,
                viewModel = viewModel,
            )
        }
    }
}

@HiltViewModel
class DownloadsPolicyViewModel @Inject constructor(
    settings: SettingsRepository,
) : ViewModel() {
    val wifiOnlyDownloads: StateFlow<Boolean> = settings.wifiOnlyDownloads
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)
}

@Composable
fun DownloadsScreen(
    onPlay: () -> Unit,
    filterItemId: String? = null,
    onOpenShow: ((CatalogItem) -> Unit)? = null,
    viewModel: DownloadsViewModel = hiltViewModel(),
    policyViewModel: DownloadsPolicyViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val wifiOnlyDownloads by policyViewModel.wifiOnlyDownloads.collectAsStateWithLifecycle()
    val allDownloads by viewModel.downloads.collectAsStateWithLifecycle()
    val downloads = remember(allDownloads, filterItemId) {
        if (filterItemId == null) allDownloads else allDownloads.filter { it.itemId == filterItemId }
    }
    var menu by remember { mutableStateOf<Download?>(null) }
    var pendingResumeId by remember { mutableStateOf<String?>(null) }
    var wasMenuOpen by remember { mutableStateOf(false) }
    var lastDownloadId by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val rowRequester = remember { FocusRequester() }
    LaunchedEffect(downloads.isNotEmpty()) { if (downloads.isNotEmpty()) first.requestFocusWithRetry() }
    LaunchedEffect(menu) {
        if (menu != null) {
            wasMenuOpen = true
        } else if (wasMenuOpen) {
            wasMenuOpen = false
            androidx.compose.runtime.withFrameNanos { }
            val restored = lastDownloadId != null && runCatching { rowRequester.requestFocus() }.getOrDefault(false)
            if (!restored) runCatching { first.requestFocus() }
        }
    }

    if (downloads.isEmpty()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp, vertical = 48.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.widthIn(max = 360.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f)),
                ) {
                    Icon(
                        imageVector = AppIcons.CloudDownload,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier.size(34.dp),
                    )
                }
                Text(
                    text = localizedStringResource(StringsR.string.downloads_empty_title),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = localizedStringResource(StringsR.string.downloads_empty),
                    color = Color.White.copy(alpha = 0.62f),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    } else {
        val adaptive = LocalAdaptiveLayout.current
        val edge = adaptive.screenEdge
        if (filterItemId == null && adaptive.showTouchControls && onOpenShow != null) {
            val groupedShows = remember(downloads) {
                val byKey = LinkedHashMap<Pair<String, MediaType>, MutableList<Download>>()
                downloads.sortedWith(compareBy<Download> { !it.isActive }.thenByDescending { it.createdAt })
                    .forEach { d -> byKey.getOrPut(d.itemId to d.type) { mutableListOf() }.add(d) }
                byKey.values.toList()
            }
            val columns = if (adaptive.isPhone) 3 else 5
            val horizontalPad = if (adaptive.isPhone) 16 else 28
            val gap = if (adaptive.isPhone) 10 else 14
            val cardWidth = ((adaptive.screenWidthDp - horizontalPad * 2 - gap * (columns - 1)) / columns).coerceAtLeast(88).dp
            var showMenu by remember { mutableStateOf<CatalogItem?>(null) }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(horizontal = edge, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(gap.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                gridItems(groupedShows, key = { "${it.first().type.name}_${it.first().itemId}" }) { group ->
                    val lead = group.first()
                    val item = CatalogItem(
                        id = lead.itemId,
                        imdbId = lead.imdbId,
                        type = lead.type,
                        title = lead.title,
                        overview = "",
                        posterUrl = lead.posterUrl,
                        backdropUrl = lead.backdropUrl,
                        year = lead.year,
                        rating = null,
                    )
                    val doneCount = group.count { it.isDone }
                    val groupProgress = remember(group) { batchDownloadProgress(group) }
                    val episodeCount = if (lead.type == MediaType.TV) {
                        group.mapNotNull { d -> d.episode?.let { ep -> (d.season ?: 1) to ep } }
                            .distinct()
                            .size
                            .coerceAtLeast(doneCount.takeIf { it > 0 } ?: group.size)
                    } else {
                        0
                    }
                    val badgeText = when {
                        groupProgress != null -> "${(groupProgress * 100).toInt().coerceIn(0, 99)}%"
                        episodeCount > 0 -> "$episodeCount"
                        else -> ""
                    }
                    val totalBytes = group.sumOf { maxOf(it.totalBytes, it.downloadedBytes) }
                    val labelText = if (totalBytes > 0L) gb(totalBytes) else ""
                    LabeledPosterCard(
                        item = item,
                        badge = badgeText,
                        badgeDot = false,
                        badgeIcon = if (groupProgress != null) AppIcons.CloudDownload else AppIcons.CloudDone,
                        badgeAnimating = groupProgress != null,
                        badgeProgress = groupProgress,
                        label = labelText,
                        width = cardWidth,
                        onClick = { onOpenShow(item) },
                        onLongClick = { showMenu = item },
                    )
                }
            }
            showMenu?.let { target ->
                ActionMenuDialog(
                    title = target.title,
                    onDismiss = { showMenu = null },
                    actions = listOf(
                        ActionMenuItem(localizedStringResource(StringsR.string.home_view_details), AppIcons.List) {
                            showMenu = null
                            onOpenShow(target)
                        },
                        ActionMenuItem(localizedStringResource(StringsR.string.downloads_show_clear_all), LineIcons.Delete) {
                            viewModel.deleteAllForItem(target.id)
                            showMenu = null
                        },
                        ActionMenuItem(localizedStringResource(StringsR.string.downloads_close_menu), LineIcons.Close) {
                            showMenu = null
                        },
                    ),
                )
            }
            return
        }
        val sorted = remember(downloads, filterItemId) {
            if (filterItemId != null) {
                downloads.sortedWith(
                    compareBy<Download> { it.season ?: Int.MAX_VALUE }
                        .thenBy { it.episode ?: Int.MAX_VALUE }
                        .thenByDescending { it.createdAt },
                )
            } else {
                downloads.sortedWith(compareBy<Download> { !it.isActive }.thenByDescending { it.createdAt })
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = edge, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(sorted, key = { it.id }) { d ->
                var rowMod: Modifier = Modifier.onFocusChanged { if (it.isFocused) lastDownloadId = d.id }
                if (d.id == sorted.first().id) rowMod = rowMod.focusRequester(first)
                if (d.id == lastDownloadId) rowMod = rowMod.focusRequester(rowRequester)
                DownloadRow(
                    download = d,
                    onClick = {
                        lastDownloadId = d.id
                        if (d.isDone) {
                            if (viewModel.play(d)) onPlay()
                        } else {
                            menu = d
                        }
                    },
                    onLongClick = {
                        lastDownloadId = d.id
                        menu = d
                    },
                    onCancelOrDelete = if (adaptive.showTouchControls) {
                        { viewModel.delete(d.id) }
                    } else {
                        null
                    },
                    modifier = rowMod,
                )
            }
        }
    }

    menu?.let { d ->
        val actions = buildList {
            if (d.isDone) {
                add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_play), AppIcons.Play) {
                    menu = null
                    if (viewModel.play(d)) onPlay()
                })
                add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_clear_cache), LineIcons.Delete) {
                    viewModel.delete(d.id)
                    menu = null
                })
            } else {
                if (d.isActive) {
                    add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_pause), AppIcons.Pause) {
                        viewModel.pause(d.id)
                        menu = null
                    })
                }
                if (d.status == DownloadStatus.PAUSED || d.status == DownloadStatus.FAILED) {
                    add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_resume), LineIcons.Download) {
                        menu = null
                        if (context.isWifiOrUnmeteredConnected()) {
                            viewModel.resume(d.id)
                        } else {
                            pendingResumeId = d.id
                        }
                    })
                }
                add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_cancel_task), LineIcons.Delete) {
                    viewModel.delete(d.id)
                    menu = null
                })
            }
            add(ActionMenuItem(localizedStringResource(StringsR.string.downloads_close_menu), LineIcons.Close) { menu = null })
        }
        ActionMenuDialog(
            title = listOfNotNull(d.title, d.episodeLabel).joinToString(" · "),
            actions = actions,
            onDismiss = { menu = null },
            consumeOpeningKeyRelease = true,
        )
    }

    pendingResumeId?.let { targetId ->
        CellularCacheConfirmDialog(
            wifiOnlyEnabled = wifiOnlyDownloads,
            onConfirm = {
                pendingResumeId = null
                viewModel.resume(targetId)
            },
            onDismiss = { pendingResumeId = null },
        )
    }
}

@Composable
private fun DownloadRow(
    download: Download,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCancelOrDelete: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val adaptive = LocalAdaptiveLayout.current
    val touchLayout = adaptive.showTouchControls
    var focused by remember { mutableStateOf(false) }
    val fg = Color.White
    val sub = if (focused) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.6f)
    val scope = rememberCoroutineScope()
    val revealWidthPx = with(LocalDensity.current) { 78.dp.toPx() }
    val offsetX = remember(download.id) { Animatable(0f) }

    val rowContent: @Composable (Modifier) -> Unit = { rowMod ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = rowMod
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .background(if (focused) Color.White.copy(alpha = 0.16f) else Color(0xFF121214), RoundedCornerShape(10.dp))
                .border(if (focused) 1.dp else 0.dp, if (focused) Color.White.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(10.dp))
                .tvClickable(
                    onClick = {
                        if (offsetX.value < -10f) {
                            scope.launch { offsetX.animateTo(0f, tween(180)) }
                        } else {
                            onClick()
                        }
                    },
                    onLongClick = onLongClick,
                )
                .padding(10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(if (touchLayout) 136.dp else 160.dp)
                    .height(if (touchLayout) 78.dp else 90.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White.copy(alpha = 0.08f)),
            ) {
                AsyncImage(
                    model = download.backdropUrl ?: download.posterUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (touchLayout && download.isDone) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.62f)),
                    ) {
                        Icon(
                            AppIcons.Play,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(if (touchLayout) 14.dp else 18.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    download.title,
                    color = fg,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                download.episodeLabel?.let {
                    Text(it, color = sub, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(6.dp))
                val status = when (download.status) {
                    DownloadStatus.DONE -> localizedStringResource(StringsR.string.downloads_downloaded)
                    DownloadStatus.RUNNING -> localizedStringResource(StringsR.string.downloads_downloading, (download.progress * 100).toInt())
                    DownloadStatus.QUEUED -> localizedStringResource(StringsR.string.downloads_queued)
                    DownloadStatus.PAUSED -> localizedStringResource(StringsR.string.downloads_paused)
                    DownloadStatus.FAILED -> localizedStringResource(StringsR.string.downloads_failed) + (download.error?.let { " · $it" } ?: "")
                }
                val size = if (download.isDone) {
                    gb(download.totalBytes.coerceAtLeast(download.downloadedBytes))
                } else if (download.totalBytes > 0) {
                    localizedStringResource(StringsR.string.downloads_size, gb(download.downloadedBytes), gb(download.totalBytes))
                } else {
                    ""
                }
                Text(
                    listOf(status, size).filter { it.isNotBlank() }.joinToString(" · "),
                    color = if (download.status == DownloadStatus.FAILED && !focused) Color(0xFFFF8A80) else sub,
                    style = if (touchLayout) {
                        MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp)
                    } else {
                        MaterialTheme.typography.bodySmall
                    },
                    maxLines = if (touchLayout) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!download.isDone) {
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.15f)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(download.progress)
                                .height(4.dp)
                                .background(AppColors.Accent),
                        )
                    }
                }
            }
            if (!touchLayout && download.isDone) {
                Spacer(Modifier.width(12.dp))
                Icon(AppIcons.Play, contentDescription = null, tint = fg, modifier = Modifier.size(26.dp))
            }
        }
    }

    if (onCancelOrDelete == null) {
        rowContent(modifier)
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFB71C1C)),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(78.dp)
                    .fillMaxHeight()
                    .tvClickable {
                        scope.launch { offsetX.snapTo(0f) }
                        onCancelOrDelete()
                    },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = if (download.isDone) LineIcons.Delete else LineIcons.Close,
                        contentDescription = localizedStringResource(
                            if (download.isDone) StringsR.string.downloads_delete else StringsR.string.downloads_cancel_task,
                        ),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = localizedStringResource(
                            if (download.isDone) StringsR.string.downloads_delete else StringsR.string.downloads_cancel_task,
                        ),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                    )
                }
            }
            rowContent(
                Modifier
                    .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                    .pointerInput(download.id, revealWidthPx) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val target = if (offsetX.value < -revealWidthPx * 0.4f) -revealWidthPx else 0f
                                scope.launch { offsetX.animateTo(target, tween(180)) }
                            },
                            onDragCancel = {
                                val target = if (offsetX.value < -revealWidthPx * 0.4f) -revealWidthPx else 0f
                                scope.launch { offsetX.animateTo(target, tween(180)) }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val next = (offsetX.value + dragAmount).coerceIn(-revealWidthPx, 0f)
                                scope.launch { offsetX.snapTo(next) }
                            },
                        )
                    },
            )
        }
    }
}

private fun gb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.getDefault(), "%.1f GB", mb / 1024.0)
    } else {
        String.format(Locale.getDefault(), "%.0f MB", mb.coerceAtLeast(1.0))
    }
}
