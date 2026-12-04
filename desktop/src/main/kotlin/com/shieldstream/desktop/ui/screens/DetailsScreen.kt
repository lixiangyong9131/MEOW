package com.shieldstream.desktop.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.desktop.data.DesktopCatalogService
import com.shieldstream.desktop.data.DesktopMyListStore
import com.shieldstream.desktop.data.DesktopSkipStore
import com.shieldstream.desktop.data.DesktopSystemUtils
import com.shieldstream.desktop.data.DesktopWatchProgressStore
import com.shieldstream.desktop.data.RemoteImage
import com.shieldstream.desktop.data.SkipRange
import com.shieldstream.desktop.theme.DesktopColors
import com.shieldstream.desktop.theme.DesktopShapes
import com.shieldstream.desktop.theme.handCursor
import com.shieldstream.desktop.theme.tr
import com.shieldstream.desktop.ui.components.ContextMenuAction
import com.shieldstream.desktop.ui.components.desktopRightClickMenu
import com.shieldstream.tv.model.CatalogDetails
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.DoubanRatingInfo
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DesktopDetailsScreen(
    initialItem: CatalogItem,
    catalogService: DesktopCatalogService,
    watchProgressStore: DesktopWatchProgressStore,
    myListStore: DesktopMyListStore,
    skipStore: DesktopSkipStore,
    onBack: () -> Unit,
    onSelectItem: (CatalogItem) -> Unit,
    onPlay: (
        item: CatalogItem,
        episodes: List<Episode>,
        selectedEpisode: Episode?,
        sources: List<StreamSource>,
        selectedSource: StreamSource,
        resumeMs: Long,
    ) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var activeItem by remember(initialItem.key) { mutableStateOf(initialItem) }
    var details by remember(activeItem.key) { mutableStateOf(CatalogDetails(activeItem)) }
    var loadingDetails by remember(activeItem.key) { mutableStateOf(true) }

    var seriesWorks by remember(activeItem.key) { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var loadingSeriesWorks by remember(activeItem.key) { mutableStateOf(false) }
    var selectedSeason by remember(activeItem.key) { mutableIntStateOf(1) }
    var episodes by remember(activeItem.key) { mutableStateOf<List<Episode>>(emptyList()) }
    var loadingEpisodes by remember(activeItem.key) { mutableStateOf(false) }

    var selectedEpisode by remember(activeItem.key) { mutableStateOf<Episode?>(null) }
    var sources by remember(activeItem.key) { mutableStateOf<List<StreamSource>>(emptyList()) }
    var searchingSources by remember(activeItem.key) { mutableStateOf(false) }
    var sourceRefreshTick by remember(activeItem.key) { mutableIntStateOf(0) }
    var showSkipDialog by remember { mutableStateOf(false) }

    val myList by myListStore.items.collectAsState()
    val saved = remember(myList, activeItem.key) { myList.any { it.key == activeItem.key } }
    val progressEntries by watchProgressStore.entries.collectAsState()
    val latestProgress = remember(progressEntries, activeItem.key) {
        watchProgressStore.latestForItem(activeItem.key)
    }
    val skipRanges by skipStore.ranges.collectAsState()
    val skipRange = remember(skipRanges, activeItem.key) { skipStore.get(activeItem.key) }
    val externalPlayers = remember { DesktopSystemUtils.detectExternalPlayers() }

    val looksMultiSeason = remember(details.item.title, activeItem.type) {
        activeItem.type == MediaType.TV && MULTI_SEASON_TITLE_REGEX.containsMatchIn(details.item.title)
    }

    LaunchedEffect(activeItem.key) {
        loadingDetails = true
        val loaded = runCatching { catalogService.getDetails(activeItem) }.getOrNull()
        if (loaded != null) {
            details = loaded
            selectedSeason = loaded.seasons.firstOrNull()?.number ?: 1
        }
        loadingDetails = false

        val targetItem = loaded?.item ?: activeItem
        if (targetItem.type == MediaType.TV) {
            launch {
                loadingSeriesWorks = true
                seriesWorks = runCatching { catalogService.getSeriesWorks(targetItem) }.getOrDefault(emptyList())
                loadingSeriesWorks = false
            }
        }
    }

    LaunchedEffect(activeItem.key, selectedSeason, loadingDetails) {
        if (activeItem.type != MediaType.TV || loadingDetails) return@LaunchedEffect
        loadingEpisodes = true
        val eps = runCatching { catalogService.getEpisodes(details.item, selectedSeason) }.getOrDefault(emptyList())
        episodes = eps
        val resumeEp = latestProgress?.episode?.let { epNum -> eps.firstOrNull { it.number == epNum } }
        if (selectedEpisode == null || eps.none { it.number == selectedEpisode?.number }) {
            selectedEpisode = resumeEp ?: eps.firstOrNull()
        }
        loadingEpisodes = false
    }

    LaunchedEffect(activeItem.key, selectedEpisode?.number, sourceRefreshTick) {
        if (activeItem.type == MediaType.TV && selectedEpisode == null && loadingEpisodes) return@LaunchedEffect
        searchingSources = true
        sources = emptyList()
        catalogService.getStreamsFlow(details.item, selectedEpisode).collect { latest ->
            sources = latest
        }
        searchingSources = false
    }

    fun playWithSource(source: StreamSource, fromStart: Boolean = false) {
        val ep = selectedEpisode
        val resumeMs = if (fromStart) 0L else {
            if (ep != null) {
                watchProgressStore.progressForEpisode(activeItem.key, ep.season, ep.number)?.takeIf { !it.isWatched }?.positionMs ?: 0L
            } else {
                latestProgress?.takeIf { !it.isWatched }?.positionMs ?: 0L
            }
        }
        onPlay(details.item, episodes, ep, sources, source, resumeMs)
    }

    Box(modifier = Modifier.fillMaxSize().background(DesktopColors.Background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            // Hero Header
            item(key = "hero_${activeItem.key}") {
                Box(modifier = Modifier.fillMaxWidth().heightIn(min = 390.dp, max = 440.dp)) {
                    RemoteImage(
                        url = details.item.backdropUrl ?: details.item.posterUrl,
                        contentDescription = details.item.title,
                        modifier = Modifier.matchParentSize(),
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to DesktopColors.Background.copy(alpha = 0.45f),
                                    0.5f to DesktopColors.Background.copy(alpha = 0.78f),
                                    1f to DesktopColors.Background,
                                ),
                            ),
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    0f to DesktopColors.Background.copy(alpha = 0.92f),
                                    0.6f to DesktopColors.Background.copy(alpha = 0.65f),
                                    1f to Color.Transparent,
                                ),
                            ),
                    )

                    // Top back button
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(24.dp)
                            .clip(DesktopShapes.Pill)
                            .background(DesktopColors.PillScrim)
                            .border(1.dp, DesktopColors.BorderStrong, DesktopShapes.Pill)
                            .handCursor()
                            .clickable(onClick = onBack)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text(tr("返回", "Back"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp, vertical = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        RemoteImage(
                            url = details.item.posterUrl,
                            contentDescription = details.item.title,
                            modifier = Modifier
                                .width(155.dp)
                                .aspectRatio(2f / 3f)
                                .clip(DesktopShapes.Card)
                                .border(1.dp, DesktopColors.BorderStrong, DesktopShapes.Card),
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = details.item.title,
                                color = Color.White,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                details.item.rating?.takeIf { it > 0f }?.let { score ->
                                    Row(
                                        modifier = Modifier
                                            .clip(DesktopShapes.Badge)
                                            .background(DesktopColors.PillScrim)
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(Icons.Rounded.Star, null, tint = DesktopColors.Warning, modifier = Modifier.size(13.dp))
                                        Text(String.format("%.1f", score), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                details.item.year?.let {
                                    Text(it.toString(), color = DesktopColors.TextSecondary, fontSize = 13.sp)
                                }
                                details.runtimeMinutes?.let {
                                    Text(tr("${it} 分钟", "${it} min"), color = DesktopColors.TextSecondary, fontSize = 13.sp)
                                }
                                if (details.genres.isNotEmpty()) {
                                    Text(details.genres.take(4).joinToString(" · "), color = DesktopColors.TextSecondary, fontSize = 13.sp)
                                }
                            }

                            if (details.item.type != MediaType.TV && details.directors.isNotEmpty()) {
                                Text(
                                    text = tr(
                                        "导演：${details.directors.take(2).joinToString(" / ") { it.name }}",
                                        "Directed by: ${details.directors.take(2).joinToString(", ") { it.name }}",
                                    ),
                                    color = DesktopColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (details.cast.isNotEmpty()) {
                                Text(
                                    text = tr(
                                        "主演：${details.cast.take(5).joinToString(" / ") { it.name }}",
                                        "Starring: ${details.cast.take(5).joinToString(", ") { it.name }}",
                                    ),
                                    color = DesktopColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            if (details.item.overview.isNotBlank()) {
                                Text(
                                    text = details.item.overview,
                                    color = DesktopColors.TextPrimary.copy(alpha = 0.88f),
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val firstSource = sources.firstOrNull()
                                val playLabel = when {
                                    searchingSources && firstSource == null -> tr("正在解析片源...", "Finding sources...")
                                    selectedEpisode != null -> tr("播放第 ${selectedEpisode?.number} 集", "Play Ep ${selectedEpisode?.number}")
                                    latestProgress != null && !latestProgress.isWatched -> tr("继续播放", "Resume")
                                    else -> tr("立即播放", "Play")
                                }
                                ActionButton(
                                    icon = Icons.Rounded.PlayArrow,
                                    label = playLabel,
                                    primary = true,
                                    enabled = firstSource != null,
                                    onClick = { firstSource?.let { playWithSource(it, fromStart = false) } },
                                )
                                ActionButton(
                                    icon = if (saved) Icons.Rounded.Check else Icons.Rounded.Add,
                                    label = if (saved) tr("已在片单", "In My List") else tr("加入片单", "My List"),
                                    primary = false,
                                    onClick = {
                                        val added = myListStore.toggle(details.item)
                                        onShowToast(if (added) tr("已加入我的片单", "Added to My List") else tr("已移出我的片单", "Removed from My List"))
                                    },
                                )
                                ActionButton(
                                    icon = Icons.Rounded.FastForward,
                                    label = if (skipRange.introSeconds > 0 || skipRange.outroSeconds > 0) {
                                        tr("片头 ${skipRange.introSeconds}s / 片尾 ${skipRange.outroSeconds}s", "Skip ${skipRange.introSeconds}s/${skipRange.outroSeconds}s")
                                    } else {
                                        tr("跳过片头片尾", "Skip Intro/Outro")
                                    },
                                    primary = false,
                                    onClick = { showSkipDialog = true },
                                )
                            }
                        }

                        DesktopDoubanRatingCard(
                            rating = details.doubanRating,
                            fallbackScore = details.item.rating,
                            loading = loadingDetails,
                        )
                    }
                }
            }

            // Same Series (同系列) section
            if (seriesWorks.size > 1 || (looksMultiSeason && loadingSeriesWorks)) {
                item(key = "series_works_${activeItem.key}") {
                    Column(modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(tr("同系列", "Same Series"), color = DesktopColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            if (loadingSeriesWorks) {
                                CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                            }
                        }
                        if (seriesWorks.size > 1) {
                            Spacer(Modifier.height(12.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                seriesWorks.forEach { work ->
                                    SeriesWorkCard(
                                        item = work,
                                        isCurrent = work.id == activeItem.id,
                                        onClick = {
                                            if (work.id != activeItem.id) {
                                                activeItem = work
                                                onSelectItem(work)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Episodes section
            if (activeItem.type == MediaType.TV) {
                item(key = "episodes_${activeItem.key}_$selectedSeason") {
                    Column(modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = tr("选集列表", "Episodes"),
                                color = DesktopColors.TextPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (details.seasons.size > 1) {
                                details.seasons.forEach { s ->
                                    FilterChip(
                                        label = s.name,
                                        selected = s.number == selectedSeason,
                                        onClick = { selectedSeason = s.number },
                                    )
                                }
                            }
                            if (loadingEpisodes) {
                                CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            }
                        }
                        Spacer(Modifier.height(12.dp))

                        if (episodes.isEmpty() && !loadingEpisodes) {
                            Text(tr("暂未获取到分集信息，将按整部影片解析片源", "No episode metadata found"), color = DesktopColors.TextMuted, fontSize = 13.sp)
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                episodes.forEach { ep ->
                                    val isSelected = selectedEpisode?.number == ep.number
                                    val epProgress = watchProgressStore.progressForEpisode(activeItem.key, ep.season, ep.number)
                                    EpisodeCard(
                                        episode = ep,
                                        selected = isSelected,
                                        fraction = epProgress?.fraction ?: 0f,
                                        watched = epProgress?.isWatched == true,
                                        onClick = {
                                            selectedEpisode = ep
                                            if (isSelected && sources.isNotEmpty()) {
                                                playWithSource(sources.first(), fromStart = false)
                                            }
                                        },
                                        onPlayFromStart = {
                                            selectedEpisode = ep
                                            sources.firstOrNull()?.let { playWithSource(it, fromStart = true) }
                                        },
                                        onToggleWatched = {
                                            val nextWatched = epProgress?.isWatched != true
                                            watchProgressStore.markEpisodeWatched(details.item, ep.season, ep.number, ep.title, nextWatched)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Sources list (streaming live from CmsStreams)
            item(key = "sources_${activeItem.key}_${selectedEpisode?.number}") {
                Column(modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = tr("可用片源 (${sources.size})", "Available Sources (${sources.size})"),
                                color = DesktopColors.TextPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (searchingSources) {
                                CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(tr("正在探测 CMS 线路...", "Searching CMS lines..."), color = DesktopColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                        HeaderChipButton(
                            icon = Icons.Rounded.Refresh,
                            label = tr("重新搜源", "Re-scan"),
                            active = false,
                            onClick = { sourceRefreshTick++ },
                        )
                    }
                    Spacer(Modifier.height(10.dp))

                    if (sources.isEmpty() && !searchingSources) {
                        Text(
                            text = tr("未搜索到可用直连片源，可在设置中检查或新增 CMS 采集站。", "No playable sources found. Check CMS sources in Settings."),
                            color = DesktopColors.TextSecondary,
                            fontSize = 13.sp,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            sources.forEach { src ->
                                SourceRow(
                                    source = src,
                                    externalPlayers = externalPlayers,
                                    onPlay = { playWithSource(src, fromStart = false) },
                                    onOpenExternal = { player ->
                                        val url = src.directUrl.orEmpty()
                                        val ok = DesktopSystemUtils.launchExternalPlayer(player, url)
                                        if (!ok) onShowToast(tr("无法打开外部播放器", "Failed to open external player"))
                                    },
                                    onCopyUrl = {
                                        val url = src.directUrl.orEmpty()
                                        DesktopSystemUtils.copyToClipboard(url)
                                        onShowToast(tr("已复制流地址", "Copied stream URL"))
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSkipDialog) {
        SkipRangeDialog(
            initial = skipRange,
            onDismiss = { showSkipDialog = false },
            onSave = { updated ->
                skipStore.set(activeItem.key, updated)
                showSkipDialog = false
                onShowToast(tr("已保存跳过设置", "Saved skip range"))
            },
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    primary: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg = when {
        !enabled -> DesktopColors.SurfaceElevated.copy(alpha = 0.45f)
        primary && hovered -> DesktopColors.AccentHover
        primary -> DesktopColors.Accent
        hovered -> DesktopColors.SurfaceHover
        else -> DesktopColors.SurfaceElevated
    }
    Row(
        modifier = Modifier
            .clip(DesktopShapes.Control)
            .background(bg)
            .border(1.dp, if (primary) Color.Transparent else DesktopColors.BorderStrong, DesktopShapes.Control)
            .then(if (enabled) Modifier.handCursor() else Modifier)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, null, tint = if (enabled) Color.White else DesktopColors.TextMuted, modifier = Modifier.size(18.dp))
        Text(label, color = if (enabled) Color.White else DesktopColors.TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun EpisodeCard(
    episode: Episode,
    selected: Boolean,
    fraction: Float,
    watched: Boolean,
    onClick: () -> Unit,
    onPlayFromStart: () -> Unit,
    onToggleWatched: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg = when {
        selected -> DesktopColors.Accent.copy(alpha = 0.2f)
        hovered -> DesktopColors.SurfaceHover
        else -> DesktopColors.SurfaceElevated
    }
    val borderColor = when {
        selected -> DesktopColors.Accent
        hovered -> DesktopColors.BorderStrong
        else -> DesktopColors.Border
    }

    Column(
        modifier = Modifier
            .width(128.dp)
            .clip(DesktopShapes.Control)
            .background(bg)
            .border(1.dp, borderColor, DesktopShapes.Control)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .desktopRightClickMenu {
                listOf(
                    ContextMenuAction(tr("播放第 ${episode.number} 集", "Play Ep ${episode.number}"), Icons.Rounded.PlayArrow) { onClick() },
                    ContextMenuAction(tr("从头播放本集", "Play from Beginning")) { onPlayFromStart() },
                    ContextMenuAction(
                        if (watched) tr("标记为未看", "Mark Unwatched") else tr("标记为已看", "Mark Watched"),
                        Icons.Rounded.Check,
                        dividerBefore = true,
                    ) { onToggleWatched() },
                )
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = tr("第 ${episode.number} 集", "Ep ${episode.number}"),
                color = if (selected) Color.White else DesktopColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (watched) {
                Icon(Icons.Rounded.Check, null, tint = DesktopColors.Success, modifier = Modifier.size(14.dp))
            }
        }
        if (episode.title.isNotBlank() && !episode.title.contains("第")) {
            Text(
                text = episode.title,
                color = DesktopColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (fraction > 0.02f && !watched) {
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(2.5.dp).background(Color.White.copy(alpha = 0.2f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0.05f, 1f)).background(DesktopColors.Accent))
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SourceRow(
    source: StreamSource,
    externalPlayers: List<com.shieldstream.desktop.data.ExternalPlayerOption>,
    onPlay: () -> Unit,
    onOpenExternal: (com.shieldstream.desktop.data.ExternalPlayerOption?) -> Unit,
    onCopyUrl: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DesktopShapes.Control)
            .background(if (hovered) DesktopColors.SurfaceHover else DesktopColors.Surface)
            .border(1.dp, if (hovered) DesktopColors.BorderStrong else DesktopColors.Border, DesktopShapes.Control)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .desktopRightClickMenu {
                buildList {
                    add(ContextMenuAction(tr("使用内置播放器播放", "Play in Built-in Player"), Icons.Rounded.PlayArrow) { onPlay() })
                    externalPlayers.forEach { player ->
                        add(ContextMenuAction(tr("用 ${player.label} 打开", "Open in ${player.label}"), Icons.AutoMirrored.Rounded.OpenInNew) {
                            onOpenExternal(player)
                        })
                    }
                    add(ContextMenuAction(tr("复制播放链接", "Copy Stream URL"), Icons.Rounded.ContentCopy, dividerBefore = true) { onCopyUrl() })
                }
            }
            .clickable(onClick = onPlay)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(DesktopColors.Accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = DesktopColors.Accent, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = source.title,
                    color = DesktopColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${source.provider} · ${source.displayLabel}",
                    color = DesktopColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            externalPlayers.firstOrNull()?.let { player ->
                SmallIconPill(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    label = player.label,
                    onClick = { onOpenExternal(player) },
                )
            }
            SmallIconPill(
                icon = Icons.Rounded.ContentCopy,
                label = tr("复制", "Copy"),
                onClick = onCopyUrl,
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SmallIconPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .clip(DesktopShapes.Pill)
            .background(if (hovered) DesktopColors.SurfaceElevated else DesktopColors.BackgroundRaised)
            .border(1.dp, DesktopColors.Border, DesktopShapes.Pill)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, tint = DesktopColors.TextSecondary, modifier = Modifier.size(13.dp))
        Text(label, color = DesktopColors.TextSecondary, fontSize = 11.sp)
    }
}

@Composable
fun SkipRangeDialog(
    initial: SkipRange,
    onDismiss: () -> Unit,
    onSave: (SkipRange) -> Unit,
) {
    var introText by remember { mutableStateOf(initial.introSeconds.toString()) }
    var outroText by remember { mutableStateOf(initial.outroSeconds.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DesktopColors.SurfaceElevated,
        titleContentColor = DesktopColors.TextPrimary,
        textContentColor = DesktopColors.TextSecondary,
        title = { Text(tr("设置跳过片头 / 片尾", "Skip Intro / Outro")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("单位为秒（0 表示不跳过）：", "Seconds to skip (0 = disabled):"), fontSize = 13.sp)
                OutlinedTextField(
                    value = introText,
                    onValueChange = { introText = it.filter(Char::isDigit).take(4) },
                    label = { Text(tr("片头秒数（例如 90）", "Intro seconds (e.g. 90)")) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = outroText,
                    onValueChange = { outroText = it.filter(Char::isDigit).take(4) },
                    label = { Text(tr("片尾提前跳过秒数（例如 120）", "Outro seconds before end (e.g. 120)")) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    SkipRange(
                        introSeconds = introText.toIntOrNull() ?: 0,
                        outroSeconds = outroText.toIntOrNull() ?: 0,
                    ),
                )
            }) {
                Text(tr("保存", "Save"), color = DesktopColors.Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("取消", "Cancel"), color = DesktopColors.TextSecondary)
            }
        },
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SeriesWorkCard(
    item: CatalogItem,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val borderColor = when {
        isCurrent -> DesktopColors.Accent
        hovered -> Color.White.copy(alpha = 0.8f)
        else -> DesktopColors.Border
    }
    Column(
        modifier = Modifier
            .width(126.dp)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .handCursor()
            .clickable(enabled = !isCurrent, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(DesktopShapes.Card)
                .background(DesktopColors.Placeholder)
                .border(if (isCurrent || hovered) 1.8.dp else 1.dp, borderColor, DesktopShapes.Card),
        ) {
            RemoteImage(
                url = item.posterUrl,
                contentDescription = item.title,
                modifier = Modifier.fillMaxSize(),
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(DesktopShapes.Badge)
                        .background(DesktopColors.Accent)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(tr("当前", "Current"), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            item.rating?.takeIf { it > 0f }?.let { score ->
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(DesktopShapes.Badge)
                        .background(DesktopColors.PillScrim)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(Icons.Rounded.Star, null, tint = DesktopColors.Warning, modifier = Modifier.size(10.dp))
                    Text(String.format("%.1f", score), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            color = if (isCurrent) DesktopColors.Accent else DesktopColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        item.year?.let {
            Text(it.toString(), color = DesktopColors.TextSecondary, fontSize = 11.sp)
        }
    }
}

private val MULTI_SEASON_TITLE_REGEX = Regex(
    "(?:第[一二三四五六七八九十百零两\\d]+[季部]|(?:Season|Series|Part)\\s*[IVX\\d]+|年番\\s*\\d*|特别篇|前传|后传|番外)",
    RegexOption.IGNORE_CASE,
)

@Composable
private fun DesktopDoubanRatingCard(
    rating: DoubanRatingInfo?,
    fallbackScore: Float?,
    loading: Boolean,
    modifier: Modifier = Modifier,
) {
    val shown = rating ?: fallbackScore?.takeIf { it > 0f }?.let { score ->
        DoubanRatingInfo(score = score, starCount = score / 2f, voteCount = 0)
    } ?: return

    val cardShape = RoundedCornerShape(12.dp)
    val starGold = Color(0xFFFFAC2D)
    val starDim = Color.White.copy(alpha = 0.22f)
    val barGold = Color(0xFFF6C26B)

    Column(
        modifier = modifier
            .width(236.dp)
            .clip(cardShape)
            .background(Color(0xFF101218).copy(alpha = 0.84f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), cardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = tr("豆瓣评分", "Douban Rating"),
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = String.format("%.1f", shown.score),
                color = Color.White,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(12.dp))
            Column {
                val stars = (shown.starCount.takeIf { it > 0f } ?: (shown.score / 2f)).coerceIn(0f, 5f)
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
                if (shown.voteCount > 0) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = tr("${shown.voteCount} 人评价", "${shown.voteCount} votes"),
                        color = Color(0xFF9FB4CC),
                        fontSize = 11.sp,
                    )
                } else if (loading && rating == null) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = tr("正在加载评分详情...", "Loading ratings..."),
                        color = Color.White.copy(alpha = 0.45f),
                        fontSize = 11.sp,
                    )
                }
            }
        }
        if (shown.starDistribution.size == 5) {
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (star in 5 downTo 1) {
                    val ratio = shown.starDistribution[star - 1].coerceIn(0f, 1f)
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
                            text = String.format("%.1f%%", ratio * 100f),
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
