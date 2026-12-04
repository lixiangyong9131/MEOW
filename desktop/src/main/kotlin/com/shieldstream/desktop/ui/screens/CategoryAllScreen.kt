package com.shieldstream.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.desktop.data.DesktopCatalogService
import com.shieldstream.desktop.data.DesktopMyListStore
import com.shieldstream.desktop.data.DesktopSystemUtils
import com.shieldstream.desktop.data.DesktopWatchProgressEntry
import com.shieldstream.desktop.data.DesktopWatchProgressStore
import com.shieldstream.desktop.theme.DesktopColors
import com.shieldstream.desktop.theme.DesktopShapes
import com.shieldstream.desktop.theme.handCursor
import com.shieldstream.desktop.theme.tr
import com.shieldstream.desktop.ui.components.DesktopContinueCard
import com.shieldstream.desktop.ui.components.DesktopPosterCard
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.RowStyle
import kotlinx.coroutines.launch

@Composable
fun DesktopCategoryAllScreen(
    filter: HomeFilter,
    rowId: String,
    title: String,
    initialItems: List<CatalogItem>,
    style: RowStyle,
    catalogService: DesktopCatalogService,
    myListStore: DesktopMyListStore,
    onBack: () -> Unit,
    onOpenDetails: (CatalogItem) -> Unit,
    onQuickPlay: (CatalogItem) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var items by remember(filter, rowId) { mutableStateOf(initialItems) }
    var page by remember(filter, rowId) { mutableIntStateOf(1) }
    var loadingMore by remember(filter, rowId) { mutableStateOf(false) }
    var hasMore by remember(filter, rowId) { mutableStateOf(style != RowStyle.TOP10) }

    val myList by myListStore.items.collectAsState()
    val myListKeys = remember(myList) { myList.map { it.key }.toSet() }

    val gridState = rememberLazyGridState()
    val nearEnd by remember(items.size) {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            items.isNotEmpty() && last >= items.size - 8
        }
    }

    fun loadNextPage() {
        if (loadingMore || !hasMore || style == RowStyle.TOP10) return
        loadingMore = true
        scope.launch {
            val nextPage = page + 1
            val more = runCatching { catalogService.loadMoreRow(filter, rowId, nextPage) }.getOrDefault(emptyList())
            val seen = items.map { it.key }.toSet()
            val fresh = more.filter { it.key !in seen }
            if (fresh.isNotEmpty()) {
                items = items + fresh
                page = nextPage
            } else {
                hasMore = false
            }
            loadingMore = false
        }
    }

    LaunchedEffect(nearEnd, items.size) {
        if (nearEnd) loadNextPage()
    }

    Column(modifier = Modifier.fillMaxSize().background(DesktopColors.Background)) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                BackPillButton(onClick = onBack)
                Text(
                    text = title,
                    color = DesktopColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Box(
                    modifier = Modifier
                        .clip(DesktopShapes.Badge)
                        .background(DesktopColors.SurfaceElevated)
                        .border(1.dp, DesktopColors.Border, DesktopShapes.Badge)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = tr("${items.size} 部", "${items.size} items"),
                        color = DesktopColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            HeaderChipButton(
                icon = Icons.Rounded.Refresh,
                label = tr("刷新本分类", "Refresh"),
                active = false,
                onClick = {
                    scope.launch {
                        loadingMore = true
                        catalogService.clearCatalogCache()
                        val reloaded = runCatching {
                            catalogService.getHome(filter, forceRefresh = true)
                                .firstOrNull { it.id == rowId }
                                ?.items
                        }.getOrNull()
                        if (!reloaded.isNullOrEmpty()) {
                            items = reloaded
                            page = 1
                            hasMore = style != RowStyle.TOP10
                        }
                        loadingMore = false
                    }
                },
            )
        }

        if (items.isEmpty() && !loadingMore) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(tr("暂无可展示的影片", "No titles available"), color = DesktopColors.TextSecondary, fontSize = 14.sp)
            }
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 164.dp),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(items, key = { _, item -> item.key }) { idx, item ->
                    DesktopPosterCard(
                        item = item,
                        rank = if (style == RowStyle.TOP10) idx + 1 else null,
                        saved = item.key in myListKeys,
                        onClick = { onOpenDetails(item) },
                        onQuickPlay = { onQuickPlay(item) },
                        onToggleMyList = {
                            val added = myListStore.toggle(item)
                            onShowToast(if (added) tr("已加入我的片单", "Added to My List") else tr("已移出我的片单", "Removed from My List"))
                        },
                        onCopyTitle = {
                            DesktopSystemUtils.copyToClipboard(item.title)
                            onShowToast(tr("已复制片名: ${item.title}", "Copied: ${item.title}"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (loadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(28.dp))
                        }
                    }
                } else if (!hasMore && items.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                            Text(tr("已显示全部内容", "End of list"), color = DesktopColors.TextMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DesktopContinueAllScreen(
    filter: HomeFilter,
    catalogService: DesktopCatalogService,
    watchProgressStore: DesktopWatchProgressStore,
    onBack: () -> Unit,
    onResumeContinue: (DesktopWatchProgressEntry, Boolean) -> Unit,
    onOpenDetails: (CatalogItem) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val entries by watchProgressStore.entries.collectAsState()
    val items = remember(entries, filter) {
        DesktopCatalogService.filterContinueWatching(
            entries = watchProgressStore.continueWatchingItems(),
            filter = filter,
            isAnime = catalogService::isAnimeItem,
        )
    }

    Column(modifier = Modifier.fillMaxSize().background(DesktopColors.Background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BackPillButton(onClick = onBack)
            Text(
                text = tr("继续观看", "Continue Watching"),
                color = DesktopColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            Box(
                modifier = Modifier
                    .clip(DesktopShapes.Badge)
                    .background(DesktopColors.SurfaceElevated)
                    .border(1.dp, DesktopColors.Border, DesktopShapes.Badge)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = tr("${items.size} 部", "${items.size} items"),
                    color = DesktopColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(tr("暂无继续观看记录", "No watch history yet"), color = DesktopColors.TextSecondary, fontSize = 14.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 248.dp),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items, key = { it.itemKey }) { entry ->
                    DesktopContinueCard(
                        entry = entry,
                        onResume = { onResumeContinue(entry, false) },
                        onPlayFromStart = { onResumeContinue(entry, true) },
                        onOpenDetails = { onOpenDetails(entry.item.toDomain()) },
                        onRemove = {
                            watchProgressStore.removeFromContinueWatching(entry.itemKey)
                            onShowToast(tr("已从继续观看移除", "Removed from Continue Watching"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun BackPillButton(onClick: () -> Unit) {
    var hovered by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .clip(DesktopShapes.Pill)
            .background(if (hovered) DesktopColors.SurfaceHover else DesktopColors.SurfaceElevated)
            .border(1.dp, DesktopColors.BorderStrong, DesktopShapes.Pill)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(tr("返回", "Back"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
