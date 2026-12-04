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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.desktop.data.DesktopCatalogService
import com.shieldstream.desktop.data.DesktopMyListStore
import com.shieldstream.desktop.data.DesktopSettingsStore
import com.shieldstream.desktop.data.DesktopSystemUtils
import com.shieldstream.desktop.theme.DesktopColors
import com.shieldstream.desktop.theme.DesktopShapes
import com.shieldstream.desktop.theme.handCursor
import com.shieldstream.desktop.theme.tr
import com.shieldstream.desktop.ui.components.DesktopPosterCard
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.MediaType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class SearchTypeFilter(val labelZh: String, val labelEn: String) {
    ALL("全部", "All"),
    MOVIE("电影", "Movies"),
    TV("剧集", "Series"),
    ANIME("动漫", "Anime"),
    ;
    val label: String get() = tr(labelZh, labelEn)
}

private enum class SearchSortOrder(val labelZh: String, val labelEn: String) {
    RELEVANCE("综合匹配", "Relevance"),
    RATING("评分最高", "Top Rated"),
    YEAR("最新年份", "Newest"),
    ;
    val label: String get() = tr(labelZh, labelEn)
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DesktopSearchScreen(
    catalogService: DesktopCatalogService,
    settingsStore: DesktopSettingsStore,
    myListStore: DesktopMyListStore,
    onOpenDetails: (CatalogItem) -> Unit,
    onQuickPlay: (CatalogItem) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings by settingsStore.state.collectAsState()
    val myList by myListStore.items.collectAsState()
    val myListKeys = remember(myList) { myList.map { it.key }.toSet() }

    var query by remember { mutableStateOf("") }
    var rawResults by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var searchedQuery by remember { mutableStateOf("") }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    var typeFilter by remember { mutableStateOf(SearchTypeFilter.ALL) }
    var sortOrder by remember { mutableStateOf(SearchSortOrder.RELEVANCE) }
    var selectedGenre by remember { mutableStateOf<String?>(null) }

    val focusRequester = remember { FocusRequester() }

    val availableGenres = remember(rawResults) {
        rawResults.flatMap { it.genres }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(10)
            .map { it.key }
    }

    val filteredResults = remember(rawResults, typeFilter, sortOrder, selectedGenre) {
        val typed = rawResults.filter { item ->
            val isAnime = item.genres.any { it.contains("动画") || it.contains("动漫") || it.equals("Animation", ignoreCase = true) }
            val typeOk = when (typeFilter) {
                SearchTypeFilter.ALL -> true
                SearchTypeFilter.MOVIE -> item.type == MediaType.MOVIE && !isAnime
                SearchTypeFilter.TV -> item.type == MediaType.TV && !isAnime
                SearchTypeFilter.ANIME -> isAnime
            }
            val genreOk = selectedGenre == null || item.genres.any { it == selectedGenre }
            typeOk && genreOk
        }
        when (sortOrder) {
            SearchSortOrder.RELEVANCE -> typed
            SearchSortOrder.RATING -> typed.sortedByDescending { it.rating ?: 0f }
            SearchSortOrder.YEAR -> typed.sortedByDescending { it.year ?: 0 }
        }
    }

    fun triggerSearch(q: String, saveHistory: Boolean) {
        val clean = q.trim()
        searchJob?.cancel()
        if (clean.isBlank()) {
            rawResults = emptyList()
            searchedQuery = ""
            loading = false
            return
        }
        searchJob = scope.launch {
            loading = true
            searchedQuery = clean
            selectedGenre = null
            if (saveHistory) settingsStore.addSearchHistory(clean)
            rawResults = runCatching { catalogService.search(clean) }.getOrDefault(emptyList())
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DesktopColors.Background)
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        Text(
            text = tr("搜索片库", "Search"),
            color = DesktopColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { next ->
                    query = next
                    searchJob?.cancel()
                    if (next.isBlank()) {
                        rawResults = emptyList()
                        searchedQuery = ""
                        loading = false
                    } else {
                        searchJob = scope.launch {
                            delay(420L)
                            triggerSearch(next, saveHistory = false)
                        }
                    }
                },
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                singleLine = true,
                placeholder = {
                    Text(
                        tr("输入片名、演员或拼音首字母搜索（支持回车立即搜索）", "Search movies, series, anime..."),
                        color = DesktopColors.TextMuted,
                        fontSize = 14.sp,
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, null, tint = DesktopColors.TextSecondary)
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .handCursor()
                                .clickable {
                                    query = ""
                                    rawResults = emptyList()
                                    searchedQuery = ""
                                    selectedGenre = null
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, null, tint = DesktopColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { triggerSearch(query, saveHistory = true) }),
                shape = DesktopShapes.Control,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DesktopColors.Accent,
                    unfocusedBorderColor = DesktopColors.Border,
                    focusedContainerColor = DesktopColors.Field,
                    unfocusedContainerColor = DesktopColors.Field,
                    focusedTextColor = DesktopColors.TextPrimary,
                    unfocusedTextColor = DesktopColors.TextPrimary,
                    cursorColor = DesktopColors.Accent,
                ),
            )

            Box(
                modifier = Modifier
                    .height(52.dp)
                    .clip(DesktopShapes.Control)
                    .background(DesktopColors.Accent)
                    .handCursor()
                    .clickable { triggerSearch(query, saveHistory = true) }
                    .padding(horizontal = 22.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(tr("搜索", "Search"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Filter & Sort Bar (shown whenever we have results or active filters)
        if (rawResults.isNotEmpty() || typeFilter != SearchTypeFilter.ALL || sortOrder != SearchSortOrder.RELEVANCE || selectedGenre != null) {
            Spacer(Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(DesktopShapes.Card)
                    .background(DesktopColors.Surface)
                    .border(1.dp, DesktopColors.Border, DesktopShapes.Card)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SearchTypeFilter.entries.forEach { t ->
                            FilterChip(
                                label = t.label,
                                selected = typeFilter == t,
                                onClick = { typeFilter = t },
                            )
                        }
                        Spacer(Modifier.size(8.dp))
                        SearchSortOrder.entries.forEach { s ->
                            FilterChip(
                                label = s.label,
                                selected = sortOrder == s,
                                onClick = { sortOrder = s },
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = tr("显示 ${filteredResults.size} / ${rawResults.size} 条", "${filteredResults.size} / ${rawResults.size}"),
                            color = DesktopColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                        if (typeFilter != SearchTypeFilter.ALL || sortOrder != SearchSortOrder.RELEVANCE || selectedGenre != null) {
                            HeaderChipButton(
                                icon = Icons.Rounded.Close,
                                label = tr("重置筛选", "Reset"),
                                active = false,
                                onClick = {
                                    typeFilter = SearchTypeFilter.ALL
                                    sortOrder = SearchSortOrder.RELEVANCE
                                    selectedGenre = null
                                },
                            )
                        }
                    }
                }

                if (availableGenres.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            label = tr("全部题材", "All Genres"),
                            selected = selectedGenre == null,
                            onClick = { selectedGenre = null },
                        )
                        availableGenres.forEach { g ->
                            FilterChip(
                                label = g,
                                selected = selectedGenre == g,
                                onClick = { selectedGenre = if (selectedGenre == g) null else g },
                            )
                        }
                    }
                }
            }
        }

        if (settings.searchHistory.isNotEmpty() && query.isBlank()) {
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.History, null, tint = DesktopColors.TextSecondary, modifier = Modifier.size(16.dp))
                    Text(tr("最近搜索", "Recent Searches"), color = DesktopColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                Row(
                    modifier = Modifier
                        .clip(DesktopShapes.Chip)
                        .handCursor()
                        .clickable { settingsStore.clearSearchHistory() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.DeleteOutline, null, tint = DesktopColors.TextMuted, modifier = Modifier.size(15.dp))
                    Text(tr("清空", "Clear"), color = DesktopColors.TextMuted, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                settings.searchHistory.forEach { term ->
                    var hovered by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .clip(DesktopShapes.Pill)
                            .background(if (hovered) DesktopColors.SurfaceHover else DesktopColors.SurfaceElevated)
                            .border(1.dp, DesktopColors.Border, DesktopShapes.Pill)
                            .handCursor()
                            .onPointerEvent(PointerEventType.Enter) { hovered = true }
                            .onPointerEvent(PointerEventType.Exit) { hovered = false }
                            .clickable {
                                query = term
                                triggerSearch(term, saveHistory = true)
                            }
                            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(term, color = DesktopColors.TextPrimary, fontSize = 13.sp)
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = DesktopColors.TextMuted,
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .clickable { settingsStore.removeSearchHistory(term) },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = DesktopColors.Accent)
            }
            searchedQuery.isNotBlank() && rawResults.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    tr("未找到与 \"$searchedQuery\" 相关的内容", "No results found for \"$searchedQuery\""),
                    color = DesktopColors.TextSecondary,
                    fontSize = 14.sp,
                )
            }
            rawResults.isNotEmpty() && filteredResults.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    tr("当前筛选条件下没有匹配的结果，请尝试重置筛选", "No results match current filters"),
                    color = DesktopColors.TextSecondary,
                    fontSize = 14.sp,
                )
            }
            filteredResults.isNotEmpty() -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 164.dp),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filteredResults, key = { it.key }) { item ->
                        DesktopPosterCard(
                            item = item,
                            saved = item.key in myListKeys,
                            onClick = {
                                settingsStore.addSearchHistory(query)
                                onOpenDetails(item)
                            },
                            onQuickPlay = {
                                settingsStore.addSearchHistory(query)
                                onQuickPlay(item)
                            },
                            onToggleMyList = {
                                val added = myListStore.toggle(item)
                                onShowToast(if (added) tr("已加入我的片单", "Added to My List") else tr("已移出我的片单", "Removed from My List"))
                            },
                            onCopyTitle = {
                                DesktopSystemUtils.copyToClipboard(item.title)
                                onShowToast(tr("已复制片名: ${item.title}", "Copied: ${item.title}"))
                            },
                        )
                    }
                }
            }
        }
    }
}
