package com.shieldstream.tv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.domain.SeriesPlaybackContext
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.PlaybackMedia
import com.shieldstream.tv.model.PlaybackVideoInfo
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.model.WatchProgress
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedCode
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.PlaybackMediaBadges
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import kotlin.math.abs

private enum class PortraitCompanionTab {
    EPISODES,
    SOURCES,
}

private val PortraitSpeedValues = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

/**
 * Half-screen companion panel shown below the 16:9 video stage in phone portrait mode (Plan B),
 * housing playback actions, speed chips, episode selection, and source switching.
 */
@Composable
internal fun PortraitPlayerCompanionPanel(
    title: String,
    videoInfo: PlaybackVideoInfo?,
    seriesContext: SeriesPlaybackContext?,
    currentMedia: PlaybackMedia?,
    pickerSeason: Int,
    pickerEpisodes: List<Episode>,
    pickerLoading: Boolean,
    episodeProgress: Map<String, WatchProgress>,
    sources: List<StreamSource>,
    activeSourceIndex: Int,
    playbackSpeed: Float,
    hasEpisodes: Boolean,
    hasNextEpisode: Boolean,
    navBottom: Dp,
    onEnterFullscreen: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onSelectEpisode: (Episode) -> Unit,
    onSelectSource: (Int) -> Unit,
    onNextSource: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onOpenTracks: () -> Unit,
    onOpenSkip: () -> Unit,
    onPlayNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTab by rememberSaveable(hasEpisodes) {
        mutableStateOf(if (hasEpisodes) PortraitCompanionTab.EPISODES else PortraitCompanionTab.SOURCES)
    }
    if (!hasEpisodes && selectedTab == PortraitCompanionTab.EPISODES && sources.isNotEmpty()) {
        selectedTab = PortraitCompanionTab.SOURCES
    }
    var speedExpanded by rememberSaveable { mutableStateOf(false) }

    val activeSourceLabel = sources.getOrNull(activeSourceIndex)?.let { src ->
        src.provider?.removePrefix("CMS·")?.ifBlank { null }
            ?: src.title.substringBefore(" · ").ifBlank { src.title }
    }

    Column(
        modifier = modifier
            .background(Color(0xFF0E0E12))
            .padding(bottom = navBottom),
    ) {
        // Title + Fullscreen bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title.ifBlank { currentMedia?.title.orEmpty() },
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val metaParts = buildList {
                    if (sources.isNotEmpty() && !activeSourceLabel.isNullOrBlank()) {
                        add(
                            localizedStringResource(
                                StringsR.string.player_source_badge,
                                activeSourceIndex + 1,
                                sources.size,
                                activeSourceLabel,
                            ),
                        )
                    }
                    videoInfo?.let { info ->
                        info.resolutionLabel?.let(::add)
                    }
                }
                if (metaParts.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = metaParts.joinToString(" · "),
                        color = Color.White.copy(alpha = 0.62f),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    videoInfo?.let {
                        Spacer(Modifier.height(4.dp))
                        PlaybackMediaBadges(it)
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.14f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
                    .tvClickable(onClick = onEnterFullscreen)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Fullscreen,
                    contentDescription = localizedStringResource(StringsR.string.player_fullscreen),
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = localizedStringResource(StringsR.string.player_fullscreen),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                )
            }
        }

        // Quick playback tool strip
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            val speedText = if (abs(playbackSpeed - 1f) < 0.01f) {
                "${localizedStringResource(StringsR.string.player_speed)} 1x"
            } else {
                "${localizedStringResource(StringsR.string.player_speed)} ${playbackSpeed.toString().removeSuffix(".0")}x"
            }
            CompanionToolChip(
                text = speedText,
                selected = speedExpanded || abs(playbackSpeed - 1f) >= 0.01f,
                onClick = { speedExpanded = !speedExpanded },
            )
            CompanionToolChip(
                text = localizedStringResource(StringsR.string.player_audio) + "/" +
                    localizedStringResource(StringsR.string.player_subtitles),
                onClick = onOpenTracks,
            )
            if (sources.size > 1) {
                CompanionToolChip(
                    text = localizedStringResource(StringsR.string.player_next_source),
                    onClick = onNextSource,
                )
            }
            CompanionToolChip(
                text = localizedStringResource(StringsR.string.player_skip_intro_short) + "/" +
                    localizedStringResource(StringsR.string.player_skip_outro_short),
                onClick = onOpenSkip,
            )
            if (hasNextEpisode) {
                CompanionToolChip(
                    text = localizedStringResource(StringsR.string.player_next_episode),
                    onClick = onPlayNext,
                )
            }
        }

        if (speedExpanded) {
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                PortraitSpeedValues.forEach { spd ->
                    val active = abs(playbackSpeed - spd) < 0.01f
                    val label = "${spd.toString().removeSuffix(".0")}x"
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) AppColors.Accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.07f))
                            .border(
                                1.dp,
                                if (active) AppColors.Accent else Color.White.copy(alpha = 0.12f),
                                RoundedCornerShape(8.dp),
                            )
                            .tvClickable { onSelectSpeed(spd) }
                            .padding(vertical = 7.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (active) Color.White else Color.White.copy(alpha = 0.78f),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            ),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))

        // Section tabs: Episodes / Switch Source
        if (hasEpisodes || sources.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                if (hasEpisodes) {
                    PortraitTabTitle(
                        text = localizedStringResource(StringsR.string.player_episodes),
                        selected = selectedTab == PortraitCompanionTab.EPISODES,
                        onClick = { selectedTab = PortraitCompanionTab.EPISODES },
                    )
                }
                if (sources.isNotEmpty()) {
                    PortraitTabTitle(
                        text = localizedStringResource(StringsR.string.player_portrait_sources_count, sources.size),
                        selected = selectedTab == PortraitCompanionTab.SOURCES,
                        onClick = { selectedTab = PortraitCompanionTab.SOURCES },
                    )
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                selectedTab == PortraitCompanionTab.EPISODES && hasEpisodes -> {
                    PortraitEpisodesBody(
                        seriesContext = seriesContext,
                        currentMedia = currentMedia,
                        pickerSeason = pickerSeason,
                        episodes = pickerEpisodes,
                        loading = pickerLoading,
                        episodeProgress = episodeProgress,
                        onSelectSeason = onSelectSeason,
                        onSelectEpisode = onSelectEpisode,
                    )
                }
                sources.isNotEmpty() -> {
                    PortraitSourcesBody(
                        sources = sources,
                        activeSourceIndex = activeSourceIndex,
                        onSelectSource = onSelectSource,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompanionToolChip(
    text: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        color = if (selected) Color.White else Color.White.copy(alpha = 0.85f),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AppColors.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
            .border(
                1.dp,
                if (selected) AppColors.Accent else Color.White.copy(alpha = 0.12f),
                RoundedCornerShape(8.dp),
            )
            .tvClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun PortraitTabTitle(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .tvClickable(onClick = onClick)
            .padding(vertical = 2.dp),
    ) {
        Text(
            text = text,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.56f),
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .width(24.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) AppColors.Accent else Color.Transparent),
        )
    }
}

@Composable
private fun PortraitEpisodesBody(
    seriesContext: SeriesPlaybackContext?,
    currentMedia: PlaybackMedia?,
    pickerSeason: Int,
    episodes: List<Episode>,
    loading: Boolean,
    episodeProgress: Map<String, WatchProgress>,
    onSelectSeason: (Int) -> Unit,
    onSelectEpisode: (Episode) -> Unit,
) {
    val seasons = remember(seriesContext?.seasons, pickerSeason) {
        val list = seriesContext?.seasons.orEmpty().filter { it.episodeCount > 0 }.map { it.number }
        if (list.isNotEmpty()) list else listOf(pickerSeason)
    }
    val currentSeason = currentMedia?.season ?: pickerSeason
    val currentEpisode = currentMedia?.episode
    val activeEpObj = remember(episodes, currentSeason, currentEpisode, pickerSeason) {
        if (pickerSeason == currentSeason && currentEpisode != null) {
            episodes.firstOrNull { it.number == currentEpisode }
        } else {
            null
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (seasons.size > 1) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(seasons.size, key = { idx -> seasons[idx] }) { idx ->
                    val season = seasons[idx]
                    val selected = season == pickerSeason
                    Text(
                        text = localizedStringResource(StringsR.string.player_portrait_season_chip, season),
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f))
                            .tvClickable { onSelectSeason(season) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        activeEpObj?.let { ep ->
            if (ep.title.isNotBlank()) {
                Text(
                    text = "${ep.localizedCode()} · ${ep.title}",
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
                Spacer(Modifier.height(6.dp))
            }
        }
        when {
            loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AppColors.Accent, modifier = Modifier.size(28.dp))
                }
            }
            episodes.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = localizedStringResource(StringsR.string.player_portrait_no_episodes),
                        color = Color.White.copy(alpha = 0.55f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            else -> {
                val showId = seriesContext?.item?.id.orEmpty()
                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(episodes, key = { "${it.season}_${it.number}" }) { ep ->
                        val isPlaying = ep.season == currentSeason && ep.number == currentEpisode
                        val progress = if (showId.isNotEmpty()) {
                            episodeProgress[WatchProgress.episodeKey(showId, ep.season, ep.number)]
                        } else {
                            null
                        }
                        val watched = progress?.isWatched == true
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(46.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        isPlaying -> AppColors.Accent.copy(alpha = 0.24f)
                                        watched -> Color.White.copy(alpha = 0.05f)
                                        else -> Color.White.copy(alpha = 0.10f)
                                    },
                                )
                                .border(
                                    width = if (isPlaying) 1.5.dp else 1.dp,
                                    color = if (isPlaying) AppColors.Accent else Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(8.dp),
                                )
                                .tvClickable { onSelectEpisode(ep) },
                        ) {
                            Text(
                                text = ep.number.toString(),
                                color = when {
                                    isPlaying -> Color.White
                                    watched -> Color.White.copy(alpha = 0.45f)
                                    else -> Color.White.copy(alpha = 0.9f)
                                },
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium,
                                ),
                            )
                            if (watched && !isPlaying) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(5.dp)
                                        .size(5.dp)
                                        .background(Color.White.copy(alpha = 0.35f), CircleShape),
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
private fun PortraitSourcesBody(
    sources: List<StreamSource>,
    activeSourceIndex: Int,
    onSelectSource: (Int) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(sources, key = { idx, src -> "${src.id}_$idx" }) { idx, src ->
            val selected = idx == activeSourceIndex
            val label = src.provider?.removePrefix("CMS·")?.ifBlank { null }
                ?: src.title.substringBefore(" · ").ifBlank { src.title }
            val detail = src.title.substringAfter(" · ", "").ifBlank { src.quality.label }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) AppColors.Accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f))
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) AppColors.Accent else Color.White.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(10.dp),
                    )
                    .tvClickable { onSelectSource(idx) }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                Text(
                    text = "${idx + 1}",
                    color = if (selected) AppColors.Accent else Color.White.copy(alpha = 0.55f),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = label,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (detail.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = detail,
                            color = Color.White.copy(alpha = 0.6f),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (selected) {
                    Icon(
                        imageVector = AppIcons.Check,
                        contentDescription = null,
                        tint = AppColors.Accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
