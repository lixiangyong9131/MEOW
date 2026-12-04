package com.shieldstream.desktop.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.desktop.data.DesktopCatalogService
import com.shieldstream.desktop.data.DesktopCategoryFilterSelection
import com.shieldstream.desktop.data.DesktopCategoryFilters
import com.shieldstream.desktop.data.DesktopMyListStore
import com.shieldstream.desktop.data.DesktopSystemUtils
import com.shieldstream.desktop.data.DesktopWatchProgressEntry
import com.shieldstream.desktop.data.DesktopWatchProgressStore
import com.shieldstream.desktop.data.RemoteImage
import com.shieldstream.desktop.theme.DesktopColors
import com.shieldstream.desktop.theme.DesktopShapes
import com.shieldstream.desktop.theme.handCursor
import com.shieldstream.desktop.theme.tr
import com.shieldstream.desktop.ui.components.DesktopContinueRow
import com.shieldstream.desktop.ui.components.DesktopMediaRow
import com.shieldstream.desktop.ui.components.DesktopPosterCard
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.HomeFilter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DesktopHomeScreen(
    filter: HomeFilter,
    listState: LazyListState = rememberLazyListState(),
    catalogService: DesktopCatalogService,
    watchProgressStore: DesktopWatchProgressStore,
    myListStore: DesktopMyListStore,
    onOpenDetails: (CatalogItem) -> Unit,
    onQuickPlay: (CatalogItem) -> Unit,
    onResumeContinue: (DesktopWatchProgressEntry, Boolean) -> Unit,
    onOpenCategoryAll: (HomeFilter, CatalogRow) -> Unit,
    onOpenContinueAll: (HomeFilter) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var featured by remember(filter) { mutableStateOf<List<FeaturedItem>>(emptyList()) }
    var rows by remember(filter) { mutableStateOf<List<CatalogRow>>(emptyList()) }
    var loading by remember(filter) { mutableStateOf(true) }
    var errorMsg by remember(filter) { mutableStateOf<String?>(null) }

    // Category filtering (when on TV / MOVIES / ANIME)
    var filterExpanded by remember(filter) { mutableStateOf(false) }
    var selection by remember(filter) { mutableStateOf(DesktopCategoryFilterSelection()) }
    var filteredItems by remember(filter) { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var filteredPage by remember(filter) { mutableIntStateOf(1) }
    var filteredLoading by remember(filter) { mutableStateOf(false) }
    var filteredHasMore by remember(filter) { mutableStateOf(true) }

    val progressEntries by watchProgressStore.entries.collectAsState()
    val continueItems = remember(progressEntries, filter, rows, featured) {
        DesktopCatalogService.filterContinueWatching(
            entries = watchProgressStore.continueWatchingItems(),
            filter = filter,
            isAnime = catalogService::isAnimeItem,
        )
    }
    val myList by myListStore.items.collectAsState()
    val myListKeys = remember(myList) { myList.map { it.key }.toSet() }

    fun loadHomeData(forceRefresh: Boolean) {
        scope.launch {
            loading = true
            errorMsg = null
            if (forceRefresh) catalogService.clearCatalogCache()
            runCatching {
                val fJob = launch {
                    featured = runCatching { catalogService.getFeatured(filter, forceRefresh) }.getOrDefault(emptyList())
                }
                val r = catalogService.getHome(filter, forceRefresh)
                fJob.join()
                rows = r
            }.onFailure {
                errorMsg = it.message ?: tr("加载片库失败，请检查网络连接", "Failed to load catalog")
            }
            loading = false
        }
    }

    LaunchedEffect(filter) {
        loadHomeData(forceRefresh = false)
    }

    LaunchedEffect(filter, selection) {
        if (filter == HomeFilter.ALL || !selection.isActive) {
            filteredItems = emptyList()
            filteredPage = 1
            filteredHasMore = true
            return@LaunchedEffect
        }
        filteredLoading = true
        filteredPage = 1
        val page1 = runCatching { catalogService.browseCategoryFilter(filter, selection, 1) }.getOrDefault(emptyList())
        filteredItems = page1
        filteredHasMore = page1.size >= 15
        filteredLoading = false
    }

    Column(modifier = Modifier.fillMaxSize().background(DesktopColors.Background)) {
        // Top header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val sectionTitle = when (filter) {
                HomeFilter.ALL -> tr("精选推荐", "Discover")
                HomeFilter.TV -> tr("剧集频道", "TV Series")
                HomeFilter.MOVIES -> tr("电影频道", "Movies")
                HomeFilter.ANIME -> tr("动漫番剧", "Anime")
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = sectionTitle,
                    color = DesktopColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (filter != HomeFilter.ALL) {
                    HeaderChipButton(
                        icon = Icons.Rounded.FilterList,
                        label = if (selection.isActive) tr("筛选中", "Filtered") else tr("分类筛选", "Filters"),
                        active = filterExpanded || selection.isActive,
                        onClick = { filterExpanded = !filterExpanded },
                    )
                    if (selection.isActive) {
                        HeaderChipButton(
                            icon = Icons.Rounded.Close,
                            label = tr("清除筛选", "Clear"),
                            active = false,
                            onClick = { selection = DesktopCategoryFilterSelection() },
                        )
                    }
                }
            }

            HeaderChipButton(
                icon = Icons.Rounded.Refresh,
                label = tr("刷新片库", "Refresh"),
                active = false,
                onClick = {
                    loadHomeData(forceRefresh = true)
                    onShowToast(tr("正在刷新片库...", "Refreshing catalog..."))
                },
            )
        }

        if (filter != HomeFilter.ALL && filterExpanded) {
            CategoryFilterPanel(
                filter = filter,
                selection = selection,
                onChange = { selection = it },
            )
        }

        if (filter != HomeFilter.ALL && selection.isActive) {
            FilteredResultsGrid(
                items = filteredItems,
                loading = filteredLoading,
                hasMore = filteredHasMore,
                isSaved = { it.key in myListKeys },
                onToggleMyList = { item ->
                    val added = myListStore.toggle(item)
                    onShowToast(if (added) tr("已加入我的片单", "Added to My List") else tr("已移出我的片单", "Removed from My List"))
                },
                onOpenDetails = onOpenDetails,
                onQuickPlay = onQuickPlay,
                onCopyTitle = { item ->
                    DesktopSystemUtils.copyToClipboard(item.title)
                    onShowToast(tr("已复制片名: ${item.title}", "Copied: ${item.title}"))
                },
                onLoadMore = {
                    if (!filteredLoading && filteredHasMore) {
                        scope.launch {
                            filteredLoading = true
                            val nextPage = filteredPage + 1
                            val more = runCatching { catalogService.browseCategoryFilter(filter, selection, nextPage) }
                                .getOrDefault(emptyList())
                            val existing = filteredItems.map { it.key }.toSet()
                            val unique = more.filter { it.key !in existing }
                            if (unique.isNotEmpty()) {
                                filteredItems = filteredItems + unique
                                filteredPage = nextPage
                            }
                            filteredHasMore = unique.isNotEmpty()
                            filteredLoading = false
                        }
                    }
                },
            )
        } else if (loading && rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = DesktopColors.Accent)
                    Text(tr("正在加载片库...", "Loading catalog..."), color = DesktopColors.TextSecondary, fontSize = 14.sp)
                }
            }
        } else if (errorMsg != null && rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(errorMsg.orEmpty(), color = DesktopColors.Error, fontSize = 14.sp)
                    HeaderChipButton(
                        icon = Icons.Rounded.Refresh,
                        label = tr("重试", "Retry"),
                        active = true,
                        onClick = { loadHomeData(forceRefresh = true) },
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                if (featured.isNotEmpty()) {
                    item(key = "hero_${filter.name}") {
                        DesktopHeroCarousel(
                            items = featured,
                            isSaved = { it.key in myListKeys },
                            onPlay = onQuickPlay,
                            onDetails = onOpenDetails,
                            onToggleMyList = { item ->
                                val added = myListStore.toggle(item)
                                onShowToast(if (added) tr("已加入我的片单", "Added to My List") else tr("已移出我的片单", "Removed from My List"))
                            },
                        )
                    }
                }

                if (continueItems.isNotEmpty()) {
                    item(key = "continue_watching_${filter.name}") {
                        DesktopContinueRow(
                            title = tr("继续观看", "Continue Watching"),
                            items = continueItems,
                            onResume = onResumeContinue,
                            onOpenDetails = onOpenDetails,
                            onRemove = { entry ->
                                watchProgressStore.removeFromContinueWatching(entry.itemKey)
                                onShowToast(tr("已从继续观看移除", "Removed from Continue Watching"))
                            },
                            onSeeAll = { onOpenContinueAll(filter) },
                        )
                    }
                }

                items(rows, key = { it.id }) { row ->
                    DesktopMediaRow(
                        title = row.title,
                        items = row.items,
                        style = row.style,
                        isSaved = { it.key in myListKeys },
                        onToggleMyList = { item ->
                            val added = myListStore.toggle(item)
                            onShowToast(if (added) tr("已加入我的片单", "Added to My List") else tr("已移出我的片单", "Removed from My List"))
                        },
                        onOpenDetails = onOpenDetails,
                        onQuickPlay = onQuickPlay,
                        onCopyTitle = { item ->
                            DesktopSystemUtils.copyToClipboard(item.title)
                            onShowToast(tr("已复制片名: ${item.title}", "Copied: ${item.title}"))
                        },
                        onSeeAll = { onOpenCategoryAll(filter, row) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DesktopHeroCarousel(
    items: List<FeaturedItem>,
    isSaved: (CatalogItem) -> Boolean,
    onPlay: (CatalogItem) -> Unit,
    onDetails: (CatalogItem) -> Unit,
    onToggleMyList: (CatalogItem) -> Unit,
) {
    var index by remember(items) { mutableIntStateOf(0) }
    var hovered by remember { mutableStateOf(false) }

    LaunchedEffect(items, hovered) {
        if (items.size <= 1 || hovered) return@LaunchedEffect
        while (true) {
            delay(7_000L)
            index = (index + 1) % items.size
        }
    }

    val current = items[index.coerceIn(0, items.lastIndex)]
    val item = current.item
    val saved = isSaved(item)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp)
            .height(370.dp)
            .clip(DesktopShapes.Panel)
            .background(DesktopColors.Surface)
            .border(1.dp, DesktopColors.Border, DesktopShapes.Panel)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false },
    ) {
        RemoteImage(
            url = item.backdropUrl ?: item.posterUrl,
            contentDescription = item.title,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to DesktopColors.Background.copy(alpha = 0.96f),
                        0.45f to DesktopColors.Background.copy(alpha = 0.72f),
                        1f to Color.Transparent,
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.5f to Color.Transparent,
                        1f to DesktopColors.Background.copy(alpha = 0.92f),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.62f)
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item.rating?.takeIf { it > 0f }?.let { score ->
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
                item.year?.let {
                    Text(it.toString(), color = DesktopColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                current.durationText?.let {
                    Text(it, color = DesktopColors.TextSecondary, fontSize = 13.sp)
                }
                if (item.genres.isNotEmpty()) {
                    Text(item.genres.take(3).joinToString(" · "), color = DesktopColors.TextSecondary, fontSize = 13.sp)
                }
            }

            Text(
                text = item.title,
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (item.overview.isNotBlank()) {
                Text(
                    text = item.overview,
                    color = DesktopColors.TextPrimary.copy(alpha = 0.85f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                HeroButton(
                    icon = Icons.Rounded.PlayArrow,
                    label = tr("立即播放", "Play"),
                    primary = true,
                    onClick = { onPlay(item) },
                )
                HeroButton(
                    icon = Icons.Rounded.Info,
                    label = tr("详情与选集", "Details"),
                    primary = false,
                    onClick = { onDetails(item) },
                )
                HeroButton(
                    icon = if (saved) Icons.Rounded.Check else Icons.Rounded.Add,
                    label = if (saved) tr("已在片单", "In My List") else tr("加入片单", "My List"),
                    primary = false,
                    onClick = { onToggleMyList(item) },
                )
            }
        }

        if (items.size > 1) {
            // Left/right arrows
            if (hovered) {
                HeroArrowButton(
                    icon = Icons.Rounded.ChevronLeft,
                    modifier = Modifier.align(Alignment.CenterStart).padding(12.dp),
                    onClick = { index = if (index == 0) items.lastIndex else index - 1 },
                )
                HeroArrowButton(
                    icon = Icons.Rounded.ChevronRight,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(12.dp),
                    onClick = { index = (index + 1) % items.size },
                )
            }

            // Indicator dots
            Row(
                modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.indices.forEach { i ->
                    Box(
                        modifier = Modifier
                            .width(if (i == index) 20.dp else 8.dp)
                            .height(8.dp)
                            .clip(DesktopShapes.Pill)
                            .background(if (i == index) DesktopColors.Accent else Color.White.copy(alpha = 0.35f))
                            .handCursor()
                            .clickable { index = i },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun HeroButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg = when {
        primary && hovered -> DesktopColors.AccentHover
        primary -> DesktopColors.Accent
        hovered -> DesktopColors.SurfaceHover
        else -> DesktopColors.SurfaceElevated.copy(alpha = 0.88f)
    }
    Row(
        modifier = Modifier
            .clip(DesktopShapes.Control)
            .background(bg)
            .border(1.dp, if (primary) Color.Transparent else DesktopColors.BorderStrong, DesktopShapes.Control)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(19.dp))
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun HeroArrowButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(if (hovered) DesktopColors.Accent else DesktopColors.PillScrim)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HeaderChipButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg = when {
        active -> DesktopColors.Accent.copy(alpha = 0.22f)
        hovered -> DesktopColors.SurfaceHover
        else -> DesktopColors.SurfaceElevated
    }
    val border = if (active) DesktopColors.Accent else DesktopColors.Border
    Row(
        modifier = Modifier
            .clip(DesktopShapes.Pill)
            .background(bg)
            .border(1.dp, border, DesktopShapes.Pill)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = if (active) DesktopColors.Accent else DesktopColors.TextSecondary, modifier = Modifier.size(15.dp))
        Text(label, color = DesktopColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryFilterPanel(
    filter: HomeFilter,
    selection: DesktopCategoryFilterSelection,
    onChange: (DesktopCategoryFilterSelection) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp)
            .padding(bottom = 12.dp)
            .clip(DesktopShapes.Card)
            .background(DesktopColors.Surface)
            .border(1.dp, DesktopColors.Border, DesktopShapes.Card)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FilterGroupRow(tr("排序", "Sort")) {
            DesktopCategoryFilters.sorts.forEach { opt ->
                FilterChip(
                    label = opt.label,
                    selected = selection.sort == opt.doubanTag,
                    onClick = { onChange(selection.copy(sort = opt.doubanTag)) },
                )
            }
        }
        FilterGroupRow(tr("地区", "Region")) {
            FilterChip(
                label = tr("全部", "All"),
                selected = selection.region == null,
                onClick = { onChange(selection.copy(region = null)) },
            )
            DesktopCategoryFilters.regionsFor(filter).forEach { opt ->
                FilterChip(
                    label = opt.label,
                    selected = selection.region == opt.doubanTag,
                    onClick = { onChange(selection.toggleRegion(opt.doubanTag)) },
                )
            }
        }
        FilterGroupRow(tr("类型", "Genre")) {
            FilterChip(
                label = tr("全部", "All"),
                selected = selection.genres.isEmpty(),
                onClick = { onChange(selection.copy(genres = emptySet())) },
            )
            DesktopCategoryFilters.genresFor(filter).forEach { opt ->
                FilterChip(
                    label = opt.label,
                    selected = opt.doubanTag in selection.genres,
                    onClick = { onChange(selection.toggleGenre(opt.doubanTag)) },
                )
            }
        }
        FilterGroupRow(tr("年代", "Era")) {
            FilterChip(
                label = tr("全部", "All"),
                selected = selection.era == null,
                onClick = { onChange(selection.copy(era = null)) },
            )
            DesktopCategoryFilters.eras.forEach { opt ->
                FilterChip(
                    label = opt.label,
                    selected = selection.era == opt.doubanTag,
                    onClick = { onChange(selection.toggleEra(opt.doubanTag)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterGroupRow(
    title: String,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = title,
            color = DesktopColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(42.dp).padding(top = 6.dp),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg = when {
        selected -> DesktopColors.Accent
        hovered -> DesktopColors.SurfaceHover
        else -> DesktopColors.SurfaceElevated
    }
    Box(
        modifier = Modifier
            .clip(DesktopShapes.Pill)
            .background(bg)
            .border(1.dp, if (selected) DesktopColors.Accent else DesktopColors.Border, DesktopShapes.Pill)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else DesktopColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun FilteredResultsGrid(
    items: List<CatalogItem>,
    loading: Boolean,
    hasMore: Boolean,
    isSaved: (CatalogItem) -> Boolean,
    onToggleMyList: (CatalogItem) -> Unit,
    onOpenDetails: (CatalogItem) -> Unit,
    onQuickPlay: (CatalogItem) -> Unit,
    onCopyTitle: (CatalogItem) -> Unit,
    onLoadMore: () -> Unit,
) {
    val gridState = rememberLazyGridState()
    val nearEnd by remember {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            items.isNotEmpty() && last >= items.size - 6
        }
    }
    LaunchedEffect(nearEnd, items.size) {
        if (nearEnd && hasMore && !loading) onLoadMore()
    }

    if (loading && items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = DesktopColors.Accent)
        }
    } else if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(tr("当前筛选条件下暂无结果", "No matching titles"), color = DesktopColors.TextSecondary, fontSize = 14.sp)
        }
    } else {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = 164.dp),
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(items, key = { it.key }) { item ->
                DesktopPosterCard(
                    item = item,
                    saved = isSaved(item),
                    onClick = { onOpenDetails(item) },
                    onQuickPlay = { onQuickPlay(item) },
                    onToggleMyList = { onToggleMyList(item) },
                    onCopyTitle = { onCopyTitle(item) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (loading) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(28.dp))
                    }
                }
            }
        }
    }
}
