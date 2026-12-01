package com.shieldstream.tv.details

import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.shieldstream.tv.domain.NewEpisodes
import com.shieldstream.tv.model.Download
import com.shieldstream.tv.model.DownloadStatus
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.strings.localizedCode
import com.shieldstream.tv.model.WatchProgress
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.ProvidePivotScroll
import com.shieldstream.tv.ui.component.formatEpisodeDate
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout

// Ficha → temporadas y episodios, con lo visto.

internal data class EpisodeWatchedAction(val episode: Episode, val watched: Boolean)

/**
 * The episode the dock can mark watched: the one currently selected. [EpisodeWatchedAction.watched] mirrors
 * [WatchProgress.isWatched] so the action reads "watched" or "mark watched" for that single episode.
 */
internal fun episodeWatchedAction(state: DetailsUiState.Content): EpisodeWatchedAction? {
    if (!state.isSeries) return null
    val episode = state.selectedEpisode ?: return null
    return EpisodeWatchedAction(episode, state.progressOf(episode)?.isWatched == true)
}

internal fun seasonAllWatched(state: DetailsUiState.Content): Boolean {
    val episodes = (state.episodes as? EpisodesState.Ready)?.episodes.orEmpty()
    return episodes.isNotEmpty() && episodes.all { state.progressOf(it)?.isWatched == true }
}

internal const val EPISODE_RANGE_PAGE_SIZE = 30

internal data class EpisodeRange(
    val index: Int,
    val label: String,
    val episodes: List<Episode>,
)

internal fun chunkEpisodeRanges(
    episodes: List<Episode>,
    pageSize: Int = EPISODE_RANGE_PAGE_SIZE,
): List<EpisodeRange> {
    if (episodes.isEmpty()) return emptyList()
    val safeSize = pageSize.coerceAtLeast(1)
    if (episodes.size <= safeSize) {
        val label = if (episodes.size == 1) "${episodes.first().number}" else "${episodes.first().number}-${episodes.last().number}"
        return listOf(EpisodeRange(0, label, episodes))
    }
    return episodes.chunked(safeSize).mapIndexed { idx, chunk ->
        val label = if (chunk.size == 1) "${chunk.first().number}" else "${chunk.first().number}-${chunk.last().number}"
        EpisodeRange(idx, label, chunk)
    }
}

internal fun rangeIndexForEpisode(
    ranges: List<EpisodeRange>,
    selectedEpisode: Episode?,
): Int {
    if (ranges.isEmpty() || selectedEpisode == null) return 0
    return ranges.indexOfFirst { r ->
        r.episodes.any { it.season == selectedEpisode.season && it.number == selectedEpisode.number }
    }.coerceAtLeast(0)
}

internal fun orderEpisodes(episodes: List<Episode>, descending: Boolean): List<Episode> =
    if (descending) {
        episodes.sortedWith(compareByDescending<Episode> { it.season }.thenByDescending { it.number })
    } else {
        episodes.sortedWith(compareBy<Episode> { it.season }.thenBy { it.number })
    }

/** What the long-press modal's toggle will do: unwatched episodes get marked, watched ones unmarked. */
internal fun episodeMenuTogglesToWatched(state: DetailsUiState.Content, episode: Episode): Boolean =
    state.progressOf(episode)?.isWatched != true

@Composable
internal fun episodeWatchedLabel(episode: Episode, watched: Boolean): String = localizedStringResource(
    if (watched) StringsR.string.details_episode_watched else StringsR.string.details_mark_episode_watched,
    episode.localizedCode(),
)

@Composable
internal fun seasonWatchedLabel(state: DetailsUiState.Content): String? {
    val season = state.selectedSeason ?: return null
    val episodes = (state.episodes as? EpisodesState.Ready)?.episodes.orEmpty()
    if (episodes.isEmpty()) return null
    return if (seasonAllWatched(state)) {
        localizedStringResource(StringsR.string.details_season_watched, season)
    } else {
        localizedStringResource(StringsR.string.details_mark_season_watched, season)
    }
}

@Composable
internal fun SeasonsAndEpisodes(
    state: DetailsUiState.Content,
    interactive: Boolean,
    restoreEpisodeKey: Pair<Int, Int>? = null,
    episodeRequester: FocusRequester? = null,
    downloads: Map<String, Download> = emptyMap(),
    onSeason: (Int) -> Unit,
    onEpisode: (Episode) -> Unit,
    onEpisodeLongPress: (Episode) -> Unit,
    onEpisodeFocused: (Episode) -> Unit = {},
) {
    val adaptive = LocalAdaptiveLayout.current
    val inset = if (adaptive.isTv) 56.dp else adaptive.screenEdge
    val seasons = state.details.seasons
    val loadedEpisodes = (state.episodes as? EpisodesState.Ready)?.episodes.orEmpty()
    val watched = loadedEpisodes.count { state.progressOf(it)?.isWatched == true }
    var descending by rememberSaveable(state.details.item.id) { mutableStateOf(false) }
    val orderLabel = localizedStringResource(
        if (descending) StringsR.string.details_episodes_order_desc else StringsR.string.details_episodes_order_asc,
    )
    Column {
        if (seasons.size > 1) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = inset),
            ) {
                ProvidePivotScroll(leading = 0.dp) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        itemsIndexed(seasons, key = { _, s -> s.number }) { idx, season ->
                            SeasonChip(
                                label = localizedStringResource(StringsR.string.details_season_number, season.number),
                                selected = season.number == state.selectedSeason,
                                enabled = interactive,
                                onClick = { onSeason(season.number) },
                                modifier = Modifier.horizontalRowBoundary(
                                    stopLeft = idx == 0,
                                    stopRight = idx == seasons.lastIndex,
                                ),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = inset, end = inset, bottom = 10.dp),
            ) {
                Text(
                    text = localizedStringResource(StringsR.string.details_episodes),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
                if (loadedEpisodes.isNotEmpty()) {
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = localizedStringResource(StringsR.string.details_watched_count_short, watched, loadedEpisodes.size),
                        color = WatchedCountColor,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (loadedEpisodes.size > 1) {
                    Spacer(Modifier.width(14.dp))
                    SeasonChip(
                        label = orderLabel,
                        selected = descending,
                        enabled = interactive,
                        onClick = { descending = !descending },
                        modifier = Modifier.horizontalRowBoundary(stopLeft = true, stopRight = true),
                    )
                }
            }
        }
        if (seasons.size > 1 && loadedEpisodes.isNotEmpty()) {
            // Con varias temporadas el recuento va aquí: al lado de las pestañas lo tapaban al desplazarlas.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = inset, end = inset, bottom = 4.dp),
            ) {
                Text(
                    text = localizedStringResource(StringsR.string.details_watched_count_short, watched, loadedEpisodes.size),
                    color = WatchedCountColor,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (loadedEpisodes.size > 1) {
                    Spacer(Modifier.width(14.dp))
                    SeasonChip(
                        label = orderLabel,
                        selected = descending,
                        enabled = interactive,
                        onClick = { descending = !descending },
                        modifier = Modifier.horizontalRowBoundary(stopLeft = true, stopRight = true),
                    )
                }
            }
        }
        if (loadedEpisodes.isNotEmpty()) {
            Text(
                text = localizedStringResource(
                    if (adaptive.isTv) StringsR.string.details_hold_ok_for_episode_options else StringsR.string.downloads_touch_episode_hint,
                ),
                color = Color.White.copy(alpha = 0.38f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(start = inset).height(18.dp),
            )
        } else if (adaptive.isTv) {
            Spacer(Modifier.height(18.dp))
        }
        when (val eps = state.episodes) {
            EpisodesState.Loading -> Column(Modifier.padding(horizontal = inset, vertical = 12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(if (adaptive.isPhone) 4 else 6) {
                        Column(
                            Modifier
                                .width(if (adaptive.isPhone) 72.dp else 84.dp)
                                .height(if (adaptive.isPhone) 54.dp else 62.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.10f)),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(Modifier.width(28.dp).height(18.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.22f)))
                        }
                    }
                }
            }
            is EpisodesState.Error -> Text(eps.message, color = Grey, modifier = Modifier.padding(start = inset, top = 12.dp))
            is EpisodesState.Ready -> if (eps.episodes.isEmpty()) {
                Text(
                    text = localizedStringResource(StringsR.string.details_no_episodes_fallback),
                    color = Grey,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = inset, end = inset, top = 12.dp),
                )
            } else {
                val displayedEpisodes = remember(eps.episodes, descending) {
                    orderEpisodes(eps.episodes, descending)
                }
                val ranges = remember(displayedEpisodes) {
                    chunkEpisodeRanges(displayedEpisodes)
                }
                var selectedRangeIndex by rememberSaveable(state.details.item.id, state.selectedSeason, descending) {
                    mutableStateOf(rangeIndexForEpisode(ranges, state.selectedEpisode))
                }
                LaunchedEffect(state.selectedEpisode, ranges) {
                    val match = rangeIndexForEpisode(ranges, state.selectedEpisode)
                    if (match in ranges.indices && selectedRangeIndex !in ranges.indices) {
                        selectedRangeIndex = match
                    }
                }
                val safeRangeIdx = selectedRangeIndex.coerceIn(0, (ranges.size - 1).coerceAtLeast(0))
                val activeEpisodes = ranges.getOrNull(safeRangeIdx)?.episodes.orEmpty()

                if (ranges.size > 1) {
                    Spacer(Modifier.height(6.dp))
                    ProvidePivotScroll(leading = inset) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = inset),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            itemsIndexed(ranges, key = { _, r -> r.index }) { idx, range ->
                                SeasonChip(
                                    label = range.label,
                                    selected = idx == safeRangeIdx,
                                    enabled = interactive,
                                    onClick = { selectedRangeIndex = idx },
                                    modifier = Modifier.horizontalRowBoundary(
                                        stopLeft = idx == 0,
                                        stopRight = idx == ranges.lastIndex,
                                    ),
                                )
                            }
                        }
                    }
                }

                ProvidePivotScroll(leading = inset) {
                    val episodeRowBoundary = remember(safeRangeIdx, descending) { FlowRowFocusBoundary() }
                    val gap = if (adaptive.isPhone) 10.dp else 14.dp
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalArrangement = Arrangement.spacedBy(gap),
                        modifier = Modifier.padding(horizontal = inset, vertical = 12.dp),
                    ) {
                        activeEpisodes.forEachIndexed { idx, ep ->
                            val itemKey = "${descending}_${safeRangeIdx}_${idx}_${ep.season}_${ep.number}"
                            key(descending, safeRangeIdx, idx, ep.season, ep.number) {
                                val restoreMod = if (episodeRequester != null && restoreEpisodeKey == (ep.season to ep.number)) {
                                    Modifier.focusRequester(episodeRequester)
                                } else {
                                    Modifier
                                }
                                EpisodeCard(
                                    episode = ep,
                                    progress = state.progressOf(ep),
                                    download = if (adaptive.isTv) null else downloads[WatchProgress.episodeKey(state.details.item.id, ep.season, ep.number)],
                                    selected = ep == state.selectedEpisode,
                                    loading = ep == state.selectedEpisode && state.pendingPlay,
                                    enabled = interactive,
                                    compact = adaptive.isPhone,
                                    touchSized = !adaptive.isTv,
                                    onClick = { onEpisode(ep) },
                                    onLongClick = { onEpisodeLongPress(ep) },
                                    onFocused = { onEpisodeFocused(ep) },
                                    modifier = restoreMod.flowRowFocusItem(episodeRowBoundary, itemKey),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeasonChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    // Same filled style as the other chips: faint, brighter when selected, inverted on focus.
    val bg = when {
        focused -> Color.White
        selected -> Color.White.copy(alpha = 0.22f)
        else -> Color.White.copy(alpha = 0.08f)
    }
    Text(
        text = label,
        color = when {
            focused -> Color.Black
            selected -> Color.White
            else -> Color.White.copy(alpha = 0.75f)
        },
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .then(if (!focused && !selected) Modifier.border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(20.dp)) else Modifier)
            .tvClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
    )
}

@Composable
private fun EpisodeCard(
    episode: Episode,
    progress: WatchProgress?,
    download: Download? = null,
    selected: Boolean,
    loading: Boolean,
    enabled: Boolean,
    compact: Boolean = false,
    touchSized: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onFocused: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, tween(100), label = "episodeScale")
    val shape = RoundedCornerShape(8.dp)
    val watched = progress?.isWatched == true
    val cardWidth = when {
        compact -> 78.dp
        touchSized -> 88.dp
        else -> 84.dp
    }
    val cardHeight = when {
        compact -> 60.dp
        touchSized -> 68.dp
        else -> 62.dp
    }
    Box(
        modifier
            .width(cardWidth)
            .height(cardHeight)
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .onPreviewKeyEvent { event ->
                if (enabled && event.type == KeyEventType.KeyDown && (event.key == Key.Menu || event.key == Key.Bookmark)) {
                    onLongClick()
                    true
                } else {
                    false
                }
            }
            .then(if (enabled) Modifier.tvClickable(onLongClick = onLongClick, onClick = onClick) else Modifier.tvClickable(enabled = false) {})
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(if (selected || focused) Color(0xFF2E2E34) else Color(0xFF1C1C20))
            .then(
                when {
                    focused -> Modifier.border(2.dp, Color.White, shape)
                    selected -> Modifier.border(1.dp, Color.White.copy(alpha = 0.4f), shape)
                    download?.isDone == true -> Modifier.border(1.dp, Color(0xFF34D399).copy(alpha = 0.45f), shape)
                    else -> Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 6.dp),
            ) {
                Text(
                    text = "${episode.number}",
                    color = if (watched) Green else if (selected || focused) Color.White else Color.White.copy(alpha = 0.88f),
                    style = (if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                        .copy(fontWeight = FontWeight.Bold),
                )
                if (watched) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = localizedStringResource(StringsR.string.details_episode_watched_short),
                        color = Green,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            when {
                download?.isDone == true -> Text(
                    text = localizedStringResource(StringsR.string.downloads_episode_cached_short),
                    color = Color(0xFF86EFAC),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xCC144732))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
                download?.isActive == true -> Text(
                    text = "${(download.progress * 100).toInt()}%",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xCCE50914))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
                download?.status == DownloadStatus.PAUSED -> Text(
                    text = localizedStringResource(StringsR.string.downloads_episode_paused_short),
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
            if (progress != null && !watched && progress.fraction > 0.01f) {
                WatchBar(
                    fraction = progress.fraction,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                )
            } else if (download?.isActive == true && download.progress > 0.01f) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.2f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(download.progress)
                            .height(3.dp)
                            .background(Color(0xFFE50914)),
                    )
                }
            }
        }
    }
}
