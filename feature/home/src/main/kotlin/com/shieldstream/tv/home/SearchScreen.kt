package com.shieldstream.tv.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.ActionMenuDialog
import com.shieldstream.tv.ui.component.ActionMenuItem
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.PosterCard
import com.shieldstream.tv.ui.component.ProvidePivotScroll
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val COMPACT_GENRE_COUNT = 9

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    onItemClick: (CatalogItem) -> Unit,
    onQuickPlay: ((CatalogItem) -> Unit)? = null,
    initialFocusRequester: FocusRequester? = null,
    onOpenRail: (() -> Unit)? = null,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val filterState by viewModel.filterState.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val myListKeys by viewModel.myListKeys.collectAsStateWithLifecycle()
    var lockedPick by remember { mutableStateOf<CatalogItem?>(null) }
    var quickMenuItem by remember { mutableStateOf<CatalogItem?>(null) }
    var genresExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(3_500)
            viewModel.consumeNotice()
        }
    }
    lockedPick?.let { item ->
        ActionMenuDialog(
            title = item.title,
            onDismiss = { lockedPick = null },
            actions = listOf(
                ActionMenuItem(localizedStringResource(StringsR.string.home_cancel), LineIcons.Close) { lockedPick = null },
                ActionMenuItem(localizedStringResource(StringsR.string.home_ask_an_adult_action), AppIcons.Lock) {
                    viewModel.requestTitle(item)
                    lockedPick = null
                },
            ),
        )
    }

    quickMenuItem?.let { item ->
        val inList = "${item.type.name}:${item.id}" in myListKeys
        PosterQuickActionsDialog(
            item = item,
            inMyList = inList,
            onPlayNow = onQuickPlay?.let { play ->
                {
                    quickMenuItem = null
                    play(item)
                }
            },
            onToggleMyList = {
                quickMenuItem = null
                viewModel.toggleMyList(item)
            },
            onDetails = {
                quickMenuItem = null
                onItemClick(item)
            },
            onDismiss = { quickMenuItem = null },
        )
    }

    val searchBoxRequester = initialFocusRequester ?: remember { FocusRequester() }
    val topActionRequester = remember { FocusRequester() }
    val firstHistoryRequester = remember { FocusRequester() }
    val firstFilterRequester = remember { FocusRequester() }
    val firstResultRequester = remember { FocusRequester() }
    val visibleResultRequester = remember { FocusRequester() }
    val firstResultFilterRequester = remember { FocusRequester() }
    val cardRequester = remember { FocusRequester() }
    var lastCardKey by rememberSaveable { mutableStateOf<String?>(null) }
    val gridTracker = remember { GridFocusTracker() }
    val leftFocusTracker = remember { PaneFocusTracker() }
    val gridState = rememberLazyGridState()
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        withFrameNanos { }
        val backOnCard = lastCardKey != null && run {
            repeat(4) {
                if (runCatching { cardRequester.requestFocus() }.isSuccess) return@run true
                delay(60)
            }
            false
        }
        if (!backOnCard) {
            searchBoxRequester.requestFocusWithRetry()
        }
    }

    val keyboard = LocalSoftwareKeyboardController.current
    val fieldRequester = remember { FocusRequester() }
    var systemKeyboard by remember { mutableStateOf(false) }
    var suppressAutoIme by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }

    LaunchedEffect(query) {
        if (field.text != query) {
            field = TextFieldValue(query, TextRange(query.length))
        }
    }

    LaunchedEffect(systemKeyboard) {
        if (systemKeyboard) {
            field = TextFieldValue(query, TextRange(query.length))
            withFrameNanos { }
            runCatching { fieldRequester.requestFocus() }
            keyboard?.show()
        }
    }

    val adaptive = LocalAdaptiveLayout.current
    val singleColumnMobile = adaptive.useBottomNav || (adaptive.isPhone && adaptive.screenWidthDp < 600)
    var mobileFiltersOpen by rememberSaveable { mutableStateOf(false) }

    val menuOpen = lockedPick != null || quickMenuItem != null
    var wasMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(menuOpen) {
        if (menuOpen) {
            wasMenuOpen = true
        } else if (wasMenuOpen) {
            wasMenuOpen = false
            if (!singleColumnMobile) {
                withFrameNanos { }
                val restored = runCatching { cardRequester.requestFocus() }.getOrDefault(false)
                if (!restored) {
                    runCatching { firstResultRequester.requestFocus() }
                }
            }
        }
    }

    fun closeSystemKeyboard(nextFocus: FocusRequester? = null) {
        suppressAutoIme = nextFocus == null
        keyboard?.hide()
        systemKeyboard = false
        if (!singleColumnMobile) {
            runCatching { (nextFocus ?: searchBoxRequester).requestFocus() }
        }
    }

    val interceptBack = lockedPick != null || systemKeyboard || (singleColumnMobile && mobileFiltersOpen)
    val handleLocalBack: () -> Unit = {
        when {
            lockedPick != null -> lockedPick = null
            systemKeyboard -> closeSystemKeyboard()
            singleColumnMobile && mobileFiltersOpen -> mobileFiltersOpen = false
        }
    }
    BackHandler(enabled = interceptBack, onBack = handleLocalBack)

    val leftColumnWidth = if (adaptive.isTablet) 332.dp else 390.dp
    val currentGridItems = when (val s = state) {
        is SearchUiState.Browse -> s.items
        is SearchUiState.Results -> s.items
        else -> emptyList()
    }
    val currentLocked = (state as? SearchUiState.Results)?.locked.orEmpty()
    val hasRightTargets = currentGridItems.isNotEmpty() || currentLocked.isNotEmpty()
    val moveFocusToResults: () -> Boolean = {
        if (!hasRightTargets) {
            false
        } else {
            val restored = lastCardKey != null && runCatching { cardRequester.requestFocus() }.getOrDefault(false)
            restored ||
                runCatching { visibleResultRequester.requestFocus() }.getOrDefault(false) ||
                runCatching { firstResultRequester.requestFocus() }.getOrDefault(false)
        }
    }
    val moveFocusToLeftPane: () -> Boolean = {
        runCatching { leftFocusTracker.lastRequester?.requestFocus() == true }.getOrDefault(false) ||
            runCatching { firstFilterRequester.requestFocus() }.getOrDefault(false) ||
            runCatching { searchBoxRequester.requestFocus() }.getOrDefault(false)
    }

    @Composable
    fun ResultsPaneContent(modifier: Modifier = Modifier) {
        val posterCellWidth = if (adaptive.isPhone) 104.dp else 118.dp
        Column(modifier) {
            val header = when (val s = state) {
                SearchUiState.Loading -> localizedStringResource(StringsR.string.home_searching)
                is SearchUiState.Browse -> buildBrowseHeader(s.filter)
                is SearchUiState.Results -> localizedStringResource(StringsR.string.home_search_results_for, s.query)
                is SearchUiState.Empty -> localizedStringResource(StringsR.string.home_no_results_for, s.query)
                is SearchUiState.Error -> s.message
            }
            val isBrowseLoading = (state as? SearchUiState.Browse)?.isLoading == true
            val isLoadingMore = (state as? SearchUiState.Browse)?.isLoadingMore == true
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = if (singleColumnMobile) 4.dp else 12.dp, bottom = 8.dp),
            ) {
                Text(
                    text = header,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isBrowseLoading || isLoadingMore) {
                    Spacer(Modifier.width(10.dp))
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = AppColors.Accent,
                        strokeWidth = 2.dp,
                    )
                }
            }

            val results = state as? SearchUiState.Results
            if (results != null && results.totalCount > 0) {
                val filterRequesters = remember { Array(SearchResultFilter.entries.size) { FocusRequester() } }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(start = if (singleColumnMobile) 4.dp else 12.dp, bottom = 10.dp),
                ) {
                    SearchResultFilter.entries.forEachIndexed { idx, option ->
                        val chipModifier = if (idx == 0) {
                            Modifier.focusRequester(firstResultFilterRequester)
                        } else {
                            Modifier
                        }
                        FilterPillChip(
                            label = localizedStringResource(option.labelRes),
                            selected = results.resultFilter == option,
                            compact = true,
                            onClick = { viewModel.selectResultFilter(option) },
                            modifier = chipModifier
                                .focusRequester(filterRequesters[idx])
                                .onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (event.key) {
                                        Key.DirectionLeft -> if (idx > 0) {
                                            runCatching { filterRequesters[idx - 1].requestFocus() }.getOrDefault(false)
                                        } else {
                                            moveFocusToLeftPane()
                                        }
                                        Key.DirectionRight -> if (idx < filterRequesters.lastIndex) {
                                            runCatching { filterRequesters[idx + 1].requestFocus() }.getOrDefault(false)
                                        } else {
                                            false
                                        }
                                        Key.DirectionDown -> moveFocusToResults()
                                        else -> false
                                    }
                                },
                        )
                    }
                }
            }

            val items = when (val s = state) {
                is SearchUiState.Browse -> s.items
                is SearchUiState.Results -> s.items
                else -> emptyList()
            }
            val browseState = state as? SearchUiState.Browse
            val locked = results?.locked.orEmpty()
            val pending = results?.pending.orEmpty()

            notice?.let { message ->
                Text(
                    text = message,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier
                        .padding(start = if (singleColumnMobile) 4.dp else 12.dp, bottom = 6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.16f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }

            var pendingGridRestoreKey by remember { mutableStateOf<String?>(null) }
            var lastGridSizeSeen by remember { mutableStateOf(items.size) }
            val gridRestoreRequester = remember { FocusRequester() }

            if (browseState != null && browseState.canLoadMore) {
                LaunchedEffect(gridState, items.size, browseState.canLoadMore) {
                    snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                        .collectLatest { lastVisible ->
                            if (items.isNotEmpty() && lastVisible >= items.lastIndex - 6) {
                                viewModel.loadMoreFiltered()
                            }
                        }
                }
            }
            if (browseState != null) {
                LaunchedEffect(items.size, browseState.filter) {
                    val grew = items.size > lastGridSizeSeen
                    val wasFocused = gridTracker.hasFocus
                    val restoreTarget = gridTracker.key
                    lastGridSizeSeen = items.size
                    if (grew && wasFocused && restoreTarget != null) {
                        withFrameNanos { }
                        if (!gridTracker.hasFocus) {
                            pendingGridRestoreKey = restoreTarget
                        }
                    }
                }
                LaunchedEffect(pendingGridRestoreKey) {
                    if (pendingGridRestoreKey != null) {
                        withFrameNanos { }
                        runCatching { gridRestoreRequester.requestFocus() }
                        pendingGridRestoreKey = null
                    }
                }
            }

            when {
                browseState != null && !browseState.isLoading && browseState.error != null && items.isEmpty() -> {
                    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = browseState.error,
                                color = Color.White.copy(alpha = 0.75f),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            CompactActionChip(
                                label = localizedStringResource(StringsR.string.home_retry),
                                primary = true,
                                onClick = viewModel::retryBrowse,
                            )
                        }
                    }
                }
                browseState != null && !browseState.isLoading && items.isEmpty() -> {
                    val summary = formatBrowseSummary(browseState.filter)
                    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = localizedStringResource(StringsR.string.home_filter_empty, summary),
                                color = Color.White.copy(alpha = 0.75f),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (browseState.filter.canReset) {
                                CompactActionChip(
                                    label = localizedStringResource(StringsR.string.home_filter_reset_all),
                                    primary = true,
                                    onClick = viewModel::resetFilters,
                                )
                            }
                        }
                    }
                }
                results != null && items.isEmpty() && locked.isEmpty() && results.totalCount > 0 -> {
                    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = localizedStringResource(StringsR.string.home_search_results_filtered_empty, results.query),
                                color = Color.White.copy(alpha = 0.75f),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            CompactActionChip(
                                label = localizedStringResource(StringsR.string.home_search_result_all),
                                primary = true,
                                onClick = { viewModel.selectResultFilter(SearchResultFilter.ALL) },
                            )
                        }
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(posterCellWidth),
                        contentPadding = PaddingValues(if (singleColumnMobile) 4.dp else 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (singleColumnMobile) 10.dp else 14.dp),
                        verticalArrangement = Arrangement.spacedBy(if (singleColumnMobile) 12.dp else 18.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .onFocusChanged {
                                gridTracker.hasFocus = it.hasFocus
                                if (!it.hasFocus && gridTracker.key != null) {
                                    lastCardKey = gridTracker.key
                                }
                            },
                    ) {
                        val showSkeletons = state is SearchUiState.Loading || (browseState != null && browseState.isLoading && items.isEmpty())
                        if (showSkeletons) {
                            items(12, key = { "search_skeleton_$it" }) {
                                Box(
                                    Modifier
                                        .width(posterCellWidth)
                                        .aspectRatio(2f / 3f)
                                        .background(SkeletonColor, RoundedCornerShape(6.dp)),
                                )
                            }
                        }
                        val firstVisibleResultIdx = if (items.isNotEmpty()) {
                            gridState.firstVisibleItemIndex.coerceIn(0, items.lastIndex)
                        } else {
                            -1
                        }
                        itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
                            var mod: Modifier = Modifier
                            if (index == 0) mod = mod.focusRequester(firstResultRequester)
                            if (index == firstVisibleResultIdx) mod = mod.focusRequester(visibleResultRequester)
                            if (item.key == lastCardKey) mod = mod.focusRequester(cardRequester)
                            if (item.key == pendingGridRestoreKey) mod = mod.focusRequester(gridRestoreRequester)
                            PosterCard(
                                item = item,
                                onClick = {
                                    lastCardKey = item.key
                                    onItemClick(item)
                                },
                                onLongClick = {
                                    lastCardKey = item.key
                                    quickMenuItem = item
                                },
                                onFocused = { gridTracker.key = item.key },
                                width = posterCellWidth,
                                showYearOnFocus = true,
                                modifier = mod,
                            )
                        }
                        if (locked.isNotEmpty()) {
                            item(key = "locked_header", span = { GridItemSpan(maxLineSpan) }) {
                                Column(Modifier.padding(top = 12.dp)) {
                                    Text(
                                        localizedStringResource(StringsR.string.home_ask_an_adult),
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    )
                                    Text(
                                        localizedStringResource(StringsR.string.home_ask_an_adult_hint),
                                        color = Color.White.copy(alpha = 0.6f),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                            itemsIndexed(locked, key = { _, it -> "locked_" + it.key }) { index, item ->
                                val asked = item.key in pending
                                val lockedKey = "locked_" + item.key
                                var mod: Modifier = Modifier
                                if (items.isEmpty() && index == 0) {
                                    mod = mod.focusRequester(firstResultRequester).focusRequester(visibleResultRequester)
                                }
                                if (lockedKey == lastCardKey) mod = mod.focusRequester(cardRequester)
                                PosterCard(
                                    item = item,
                                    onClick = {
                                        lastCardKey = lockedKey
                                        if (!asked) lockedPick = item
                                    },
                                    onFocused = { gridTracker.key = lockedKey },
                                    width = posterCellWidth,
                                    modifier = mod,
                                    overlay = { LockedOverlay(asked) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (singleColumnMobile) {
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(top = statusTop + 10.dp, start = 14.dp, end = 14.dp)
                .onBackKey(enabled = interceptBack, onBack = handleLocalBack),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF1C1C20))
                        .border(
                            width = 1.dp,
                            color = if (systemKeyboard) AppColors.Accent else Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .tvClickable {
                            mobileFiltersOpen = false
                            systemKeyboard = true
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(AppIcons.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        BasicTextField(
                            value = field,
                            onValueChange = {
                                if (systemKeyboard) {
                                    field = it
                                    viewModel.setQuery(it.text.replace("\n", ""))
                                }
                            },
                            enabled = systemKeyboard,
                            readOnly = !systemKeyboard,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White, fontWeight = FontWeight.Medium),
                            cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { closeSystemKeyboard() }, onDone = { closeSystemKeyboard() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(fieldRequester)
                                .onFocusChanged { if (!it.isFocused && systemKeyboard) systemKeyboard = false },
                        )
                        if (query.isEmpty()) {
                            Text(
                                text = localizedStringResource(StringsR.string.home_search_touch_hint),
                                color = Color.White.copy(alpha = 0.46f),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (query.isNotEmpty()) {
                    CompactActionChip(
                        label = localizedStringResource(StringsR.string.home_clear),
                        onClick = {
                            field = TextFieldValue("")
                            viewModel.clear()
                        },
                    )
                }
                if (query.isEmpty()) {
                    CompactActionChip(
                        label = localizedStringResource(StringsR.string.home_filters_button) +
                            if (filterState.canReset) " •" else "",
                        primary = mobileFiltersOpen || filterState.canReset,
                        onClick = {
                            if (systemKeyboard) closeSystemKeyboard()
                            mobileFiltersOpen = !mobileFiltersOpen
                        },
                    )
                }
            }
            if (query.isEmpty() && searchHistory.isNotEmpty() && !mobileFiltersOpen) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = localizedStringResource(StringsR.string.home_recent_searches),
                        color = Color.White.copy(alpha = 0.56f),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    searchHistory.forEach { term ->
                        FilterPillChip(
                            label = term,
                            selected = false,
                            compact = true,
                            onClick = {
                                if (systemKeyboard) closeSystemKeyboard()
                                mobileFiltersOpen = false
                                viewModel.selectHistoryQuery(term)
                            },
                        )
                    }
                    CompactActionChip(
                        label = localizedStringResource(StringsR.string.home_clear_history),
                        compact = true,
                        onClick = viewModel::clearHistory,
                    )
                }
            }
            AnimatedVisibility(
                visible = mobileFiltersOpen && query.isEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 276.dp)
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF141418))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    SearchFilterPanel(
                        filterState = filterState,
                        searchHistory = emptyList(),
                        genresExpanded = genresExpanded,
                        firstHistoryRequester = firstHistoryRequester,
                        firstFilterRequester = firstFilterRequester,
                        searchBoxRequester = searchBoxRequester,
                        leftFocusTracker = leftFocusTracker,
                        onMoveRightToResults = { false },
                        onOpenRail = null,
                        onSelectHistory = {},
                        onRemoveHistory = {},
                        onToggleGenresExpanded = { genresExpanded = !genresExpanded },
                        onSelectMediaType = viewModel::selectMediaType,
                        onSelectSort = viewModel::selectSort,
                        onToggleGenre = viewModel::toggleGenre,
                        onClearGenres = viewModel::clearGenres,
                        onSelectRegion = viewModel::selectRegion,
                        onSelectEra = viewModel::selectEra,
                        onReset = viewModel::resetFilters,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            ResultsPaneContent(Modifier.weight(1f).fillMaxWidth())
        }
        return
    }

    Row(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onBackKey(enabled = interceptBack, onBack = handleLocalBack),
    ) {
        Column(
            Modifier
                .width(leftColumnWidth)
                .fillMaxHeight()
                .padding(start = 36.dp, top = 34.dp, end = 16.dp, bottom = 20.dp)
                .onFocusChanged { leftFocusTracker.hasFocus = it.hasFocus }
                .onKeyEvent { event ->
                    if (!systemKeyboard &&
                        event.type == KeyEventType.KeyDown &&
                        event.key == Key.DirectionRight
                    ) {
                        val beforeBounds = leftFocusTracker.focusedBounds
                        val moved = focusManager.moveFocus(FocusDirection.Right)
                        if (!moved) {
                            moveFocusToResults()
                        } else if (!leftFocusTracker.hasFocus) {
                            true
                        } else {
                            val afterBounds = leftFocusTracker.focusedBounds
                            val stayedSameRow = beforeBounds != null &&
                                afterBounds != null &&
                                afterBounds.left >= beforeBounds.right - 2f &&
                                abs(afterBounds.center.y - beforeBounds.center.y) <
                                    minOf(beforeBounds.height, afterBounds.height) * 0.65f
                            if (stayedSameRow) true else moveFocusToResults()
                        }
                    } else {
                        false
                    }
                },
        ) {
            val hasTopAction = query.isNotEmpty()
            val showHistoryInPanel = query.isEmpty() && searchHistory.isNotEmpty()
            val downFromSearchRequester = if (showHistoryInPanel) firstHistoryRequester else firstFilterRequester
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                var searchBoxFocused by remember { mutableStateOf(false) }
                Row(
                    Modifier
                        .weight(1f)
                        .height(46.dp)
                        .onFocusChanged { focusState ->
                            searchBoxFocused = focusState.isFocused
                            if (!focusState.hasFocus && !systemKeyboard) {
                                suppressAutoIme = false
                            }
                        }
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (searchBoxFocused && !systemKeyboard) Color.White else Color(0xFF1C1C1F),
                        )
                        .border(
                            width = 1.dp,
                            color = if (systemKeyboard || searchBoxFocused) Color.White else Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp),
                        )
                        .trackLeftFocus(leftFocusTracker, searchBoxRequester)
                        .then(
                            if (systemKeyboard) {
                                Modifier
                            } else {
                                Modifier
                                    .onPreviewKeyEvent { event ->
                                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (event.key) {
                                            Key.DirectionDown -> runCatching { downFromSearchRequester.requestFocus() }.getOrDefault(false)
                                            Key.DirectionRight -> {
                                                if (hasTopAction) {
                                                    runCatching { topActionRequester.requestFocus() }.getOrDefault(false)
                                                } else {
                                                    moveFocusToResults()
                                                }
                                            }
                                            Key.DirectionLeft -> if (onOpenRail != null) {
                                                onOpenRail()
                                                true
                                            } else {
                                                false
                                            }
                                            else -> false
                                        }
                                    }
                                    .tvClickable {
                                        suppressAutoIme = false
                                        systemKeyboard = true
                                    }
                            },
                        )
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val iconTint = if (searchBoxFocused && !systemKeyboard) Color.Black else Color.White.copy(alpha = 0.7f)
                    Icon(AppIcons.Search, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        BasicTextField(
                            value = field,
                            onValueChange = {
                                if (systemKeyboard) {
                                    field = it
                                    viewModel.setQuery(it.text.replace("\n", ""))
                                }
                            },
                            enabled = systemKeyboard,
                            readOnly = !systemKeyboard,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = if (searchBoxFocused && !systemKeyboard) Color.Black else Color.White,
                                fontWeight = FontWeight.Medium,
                            ),
                            cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = { closeSystemKeyboard() },
                                onDone = { closeSystemKeyboard() },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(fieldRequester)
                                .focusProperties { canFocus = systemKeyboard }
                                .onPreviewKeyEvent { event ->
                                    when (event.key) {
                                        Key.Back, Key.Escape -> {
                                            if (event.type == KeyEventType.KeyUp) closeSystemKeyboard()
                                            true
                                        }
                                        Key.DirectionDown -> {
                                            if (event.type == KeyEventType.KeyDown) closeSystemKeyboard(downFromSearchRequester)
                                            true
                                        }
                                        Key.DirectionRight -> {
                                            if (field.selection.end >= field.text.length) {
                                                if (event.type == KeyEventType.KeyDown) {
                                                    if (hasTopAction) {
                                                        closeSystemKeyboard(topActionRequester)
                                                    } else {
                                                        keyboard?.hide()
                                                        systemKeyboard = false
                                                        suppressAutoIme = false
                                                        moveFocusToResults()
                                                    }
                                                }
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        Key.DirectionLeft -> {
                                            if (field.selection.start == 0 && onOpenRail != null) {
                                                if (event.type == KeyEventType.KeyDown) {
                                                    keyboard?.hide()
                                                    systemKeyboard = false
                                                    suppressAutoIme = false
                                                    onOpenRail()
                                                }
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        else -> false
                                    }
                                }
                                .onFocusChanged {
                                    if (!it.isFocused && systemKeyboard) {
                                        systemKeyboard = false
                                        suppressAutoIme = false
                                    }
                                },
                        )
                        if (query.isEmpty()) {
                            Text(
                                text = localizedStringResource(StringsR.string.home_search_touch_hint),
                                color = if (searchBoxFocused && !systemKeyboard) Color.Black.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.48f),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                val topActionKeyModifier = Modifier
                    .trackLeftFocus(leftFocusTracker, topActionRequester)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionRight -> moveFocusToResults()
                            Key.DirectionLeft -> runCatching { searchBoxRequester.requestFocus() }.getOrDefault(false)
                            Key.DirectionDown -> runCatching { downFromSearchRequester.requestFocus() }.getOrDefault(false)
                            else -> false
                        }
                    }
                if (query.isNotEmpty()) {
                    CompactActionChip(
                        label = localizedStringResource(StringsR.string.home_clear),
                        onClick = {
                            field = TextFieldValue("")
                            viewModel.clear()
                        },
                        modifier = topActionKeyModifier,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            SearchFilterPanel(
                filterState = filterState,
                searchHistory = if (query.isEmpty()) searchHistory else emptyList(),
                genresExpanded = genresExpanded,
                firstHistoryRequester = firstHistoryRequester,
                firstFilterRequester = firstFilterRequester,
                searchBoxRequester = searchBoxRequester,
                leftFocusTracker = leftFocusTracker,
                onMoveRightToResults = moveFocusToResults,
                onOpenRail = onOpenRail,
                onSelectHistory = { term ->
                    closeSystemKeyboard()
                    viewModel.selectHistoryQuery(term)
                },
                onRemoveHistory = viewModel::removeHistoryQuery,
                onToggleGenresExpanded = { genresExpanded = !genresExpanded },
                onSelectMediaType = viewModel::selectMediaType,
                onSelectSort = viewModel::selectSort,
                onToggleGenre = viewModel::toggleGenre,
                onClearGenres = viewModel::clearGenres,
                onSelectRegion = viewModel::selectRegion,
                onSelectEra = viewModel::selectEra,
                onReset = viewModel::resetFilters,
            )
        }

        ResultsPaneContent(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(top = 34.dp, end = 24.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                        val activeKey = gridTracker.key
                        val focusedGridItem = if (activeKey != null) {
                            gridState.layoutInfo.visibleItemsInfo.firstOrNull {
                                val idx = it.index
                                currentGridItems.getOrNull(idx)?.key == activeKey
                            }
                        } else {
                            null
                        }
                        if (!gridTracker.hasFocus || focusedGridItem == null || focusedGridItem.column == 0) {
                            moveFocusToLeftPane()
                        } else {
                            focusManager.moveFocus(FocusDirection.Left)
                        }
                    } else {
                        false
                    }
                },
        )
    }
}

private class GridFocusTracker {
    var hasFocus: Boolean = false
    var key: String? = null
}

private class PaneFocusTracker {
    var hasFocus: Boolean = false
    var focusedBounds: Rect? = null
    var lastRequester: FocusRequester? = null
}

@Composable
private fun Modifier.trackLeftFocus(
    tracker: PaneFocusTracker,
    requester: FocusRequester? = null,
): Modifier {
    val target = requester ?: remember { FocusRequester() }
    val boundsRef = remember { arrayOfNulls<Rect>(1) }
    return this
        .focusRequester(target)
        .onGloballyPositioned { coords ->
            val bounds = coords.boundsInRoot()
            boundsRef[0] = bounds
            if (tracker.lastRequester === target) {
                tracker.focusedBounds = bounds
            }
        }
        .onFocusChanged { state ->
            if (state.isFocused) {
                tracker.lastRequester = target
                tracker.focusedBounds = boundsRef[0]
            }
        }
}

@Composable
private fun buildBrowseHeader(filter: SearchFilterState): String =
    localizedStringResource(StringsR.string.home_search_filter_results_header, formatBrowseSummary(filter))

@Composable
private fun formatBrowseSummary(filter: SearchFilterState): String {
    val typeLabel = localizedStringResource(filter.mediaType.labelRes)
    val sortLabel = localizedStringResource(filter.sort.labelRes)
    val selSummary = formatFilterSelectionSummary(filter.selection)
    return buildList {
        add(typeLabel)
        add(sortLabel)
        if (selSummary.isNotEmpty()) add(selSummary)
    }.joinToString(" · ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchFilterPanel(
    filterState: SearchFilterState,
    searchHistory: List<String>,
    genresExpanded: Boolean,
    firstHistoryRequester: FocusRequester,
    firstFilterRequester: FocusRequester,
    searchBoxRequester: FocusRequester,
    leftFocusTracker: PaneFocusTracker,
    onMoveRightToResults: () -> Boolean,
    onOpenRail: (() -> Unit)?,
    onSelectHistory: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onToggleGenresExpanded: () -> Unit,
    onSelectMediaType: (SearchMediaType) -> Unit,
    onSelectSort: (SearchSort) -> Unit,
    onToggleGenre: (String) -> Unit,
    onClearGenres: () -> Unit,
    onSelectRegion: (String?) -> Unit,
    onSelectEra: (String?) -> Unit,
    onReset: () -> Unit,
) {
    val allGenres = remember(filterState.mediaType) { CategoryFilterCatalog.genresFor(filterState.mediaType.filter) }
    val regions = remember(filterState.mediaType) { CategoryFilterCatalog.regionsFor(filterState.mediaType.filter) }
    val eras = remember { CategoryFilterCatalog.eras }
    val mediaSortRequesters = remember(firstFilterRequester) {
        Array(SearchMediaType.entries.size + SearchSort.entries.size) { slot ->
            if (slot == 0) firstFilterRequester else FocusRequester()
        }
    }
    val hasHiddenSelectedGenre = remember(allGenres, filterState.selection.genres) {
        filterState.selection.genres.any { tag ->
            val idx = allGenres.indexOfFirst { it.doubanTag == tag }
            idx >= COMPACT_GENRE_COUNT
        }
    }
    val showAllGenres = genresExpanded || hasHiddenSelectedGenre
    val visibleGenres = remember(allGenres, showAllGenres) {
        if (showAllGenres || allGenres.size <= COMPACT_GENRE_COUNT) allGenres else allGenres.take(COMPACT_GENRE_COUNT)
    }

    ProvidePivotScroll(leading = 36.dp) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 2.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (searchHistory.isNotEmpty()) {
                item(key = "search_history") {
                    var pendingDeleteTerm by remember(searchHistory) { mutableStateOf<String?>(null) }
                    FilterGroupBlock(
                        title = localizedStringResource(StringsR.string.home_recent_searches),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            searchHistory.forEachIndexed { idx, term ->
                                val req = if (idx == 0) firstHistoryRequester else null
                                val isDeletePending = pendingDeleteTerm == term
                                FilterPillChip(
                                    label = if (isDeletePending) "$term  ×" else term,
                                    selected = isDeletePending,
                                    compact = true,
                                    onClick = {
                                        if (isDeletePending) {
                                            pendingDeleteTerm = null
                                            onRemoveHistory(term)
                                        } else {
                                            onSelectHistory(term)
                                        }
                                    },
                                    onLongClick = {
                                        pendingDeleteTerm = if (isDeletePending) null else term
                                    },
                                    modifier = Modifier
                                        .trackLeftFocus(leftFocusTracker, req)
                                        .onFocusChanged { state ->
                                            if (!state.isFocused && pendingDeleteTerm == term) {
                                                pendingDeleteTerm = null
                                            }
                                        }
                                        .onPreviewKeyEvent { event ->
                                            if (event.type == KeyEventType.KeyDown) {
                                                when {
                                                    isDeletePending && event.key == Key.Back -> {
                                                        pendingDeleteTerm = null
                                                        true
                                                    }
                                                    event.key == Key.DirectionUp -> {
                                                        runCatching { searchBoxRequester.requestFocus() }.getOrDefault(false)
                                                    }
                                                    else -> false
                                                }
                                            } else {
                                                false
                                            }
                                        },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "media_and_sort") {
                @Composable
                fun topChipKeyMod(slot: Int): Modifier = Modifier
                    .trackLeftFocus(leftFocusTracker, mediaSortRequesters[slot])
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionUp -> {
                                val target = if (searchHistory.isNotEmpty()) firstHistoryRequester else searchBoxRequester
                                runCatching { target.requestFocus() }.getOrDefault(false)
                            }
                            Key.DirectionRight -> {
                                if (slot < mediaSortRequesters.lastIndex) {
                                    runCatching { mediaSortRequesters[slot + 1].requestFocus() }.getOrDefault(false)
                                } else {
                                    onMoveRightToResults()
                                }
                            }
                            Key.DirectionLeft -> {
                                if (slot > 0) {
                                    runCatching { mediaSortRequesters[slot - 1].requestFocus() }.getOrDefault(false)
                                } else if (onOpenRail != null) {
                                    onOpenRail()
                                    true
                                } else {
                                    false
                                }
                            }
                            else -> false
                        }
                    }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SearchMediaType.entries.forEachIndexed { idx, type ->
                            FilterPillChip(
                                label = localizedStringResource(type.labelRes),
                                selected = filterState.mediaType == type,
                                onClick = { onSelectMediaType(type) },
                                compact = true,
                                modifier = topChipKeyMod(idx),
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SearchSort.entries.forEachIndexed { sIdx, sort ->
                            FilterPillChip(
                                label = localizedStringResource(sort.labelRes),
                                selected = filterState.sort == sort,
                                onClick = { onSelectSort(sort) },
                                compact = true,
                                modifier = topChipKeyMod(SearchMediaType.entries.size + sIdx),
                            )
                        }
                    }
                }
            }

            item(key = "genres") {
                FilterGroupBlock(
                    title = localizedStringResource(StringsR.string.home_filter_group_genre),
                    trailing = if (filterState.canReset) {
                        {
                            CompactActionChip(
                                label = localizedStringResource(StringsR.string.home_filter_reset),
                                onClick = onReset,
                                compact = true,
                                modifier = Modifier
                                    .trackLeftFocus(leftFocusTracker)
                                    .onPreviewKeyEvent { event ->
                                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) {
                                            onMoveRightToResults()
                                        } else {
                                            false
                                        }
                                    },
                            )
                        }
                    } else {
                        null
                    },
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        FilterPillChip(
                            label = localizedStringResource(StringsR.string.home_filter_all_genres),
                            selected = filterState.selection.genres.isEmpty(),
                            onClick = onClearGenres,
                            modifier = Modifier.trackLeftFocus(leftFocusTracker),
                        )
                        visibleGenres.forEach { opt ->
                            val selected = opt.doubanTag in filterState.selection.genres
                            val text = localizedStringResource(opt.labelRes)
                            FilterPillChip(
                                label = if (selected) "✓ $text" else text,
                                selected = selected,
                                onClick = { onToggleGenre(opt.doubanTag) },
                                modifier = Modifier.trackLeftFocus(leftFocusTracker),
                            )
                        }
                        if (allGenres.size > COMPACT_GENRE_COUNT) {
                            FilterPillChip(
                                label = localizedStringResource(
                                    if (showAllGenres) StringsR.string.home_filter_less_genres else StringsR.string.home_filter_more_genres,
                                ),
                                selected = false,
                                subtle = true,
                                onClick = onToggleGenresExpanded,
                                modifier = Modifier.trackLeftFocus(leftFocusTracker),
                            )
                        }
                    }
                }
            }

            item(key = "regions") {
                FilterGroupBlock(title = localizedStringResource(StringsR.string.home_filter_group_region)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        FilterPillChip(
                            label = localizedStringResource(StringsR.string.home_filter_all_regions),
                            selected = filterState.selection.region == null,
                            onClick = { onSelectRegion(null) },
                            modifier = Modifier.trackLeftFocus(leftFocusTracker),
                        )
                        regions.forEach { opt ->
                            FilterPillChip(
                                label = localizedStringResource(opt.labelRes),
                                selected = filterState.selection.region == opt.doubanTag,
                                onClick = { onSelectRegion(opt.doubanTag) },
                                modifier = Modifier.trackLeftFocus(leftFocusTracker),
                            )
                        }
                    }
                }
            }

            item(key = "eras") {
                FilterGroupBlock(title = localizedStringResource(StringsR.string.home_filter_group_era)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        FilterPillChip(
                            label = localizedStringResource(StringsR.string.home_filter_all_eras),
                            selected = filterState.selection.era == null,
                            onClick = { onSelectEra(null) },
                            modifier = Modifier.trackLeftFocus(leftFocusTracker),
                        )
                        eras.forEach { opt ->
                            FilterPillChip(
                                label = localizedStringResource(opt.labelRes),
                                selected = filterState.selection.era == opt.doubanTag,
                                onClick = { onSelectEra(opt.doubanTag) },
                                modifier = Modifier.trackLeftFocus(leftFocusTracker),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterGroupBlock(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = Color.White.copy(alpha = 0.62f),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            trailing?.invoke()
        }
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
private fun FilterPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtle: Boolean = false,
    compact: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> Color.White
        selected -> Color(0x4DE50914)
        subtle -> Color.White.copy(alpha = 0.04f)
        else -> Color.White.copy(alpha = 0.08f)
    }
    val border = when {
        focused && selected -> AppColors.Accent
        focused -> Color.White
        selected -> AppColors.Accent
        else -> Color.White.copy(alpha = 0.16f)
    }
    val textColor = when {
        focused && selected -> AppColors.Accent
        focused -> Color.Black
        selected -> Color.White
        else -> Color.White.copy(alpha = 0.8f)
    }
    Box(
        modifier = modifier
            .graphicsLayer {
                val scale = if (focused) 1.05f else 1f
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .background(bg, CircleShape)
            .border(1.dp, border, CircleShape)
            .tvClickable(onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 4.dp else 6.dp),
    ) {
        Text(
            text = label,
            color = textColor,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = if (compact) 11.sp else 12.sp,
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun CompactActionChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    compact: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> Color.White
        primary -> AppColors.Accent
        else -> Color.White.copy(alpha = 0.12f)
    }
    val fg = if (focused) Color.Black else Color.White
    Box(
        modifier = modifier
            .graphicsLayer {
                val scale = if (focused) 1.05f else 1f
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .background(bg, CircleShape)
            .border(
                width = 1.dp,
                color = if (focused) Color.White else if (primary) AppColors.Accent else Color.White.copy(alpha = 0.25f),
                shape = CircleShape,
            )
            .tvClickable(onClick = onClick)
            .padding(horizontal = if (compact) 9.dp else 12.dp, vertical = if (compact) 4.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = if (compact) 11.sp else MaterialTheme.typography.labelMedium.fontSize,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

/** Candado sobre la carátula: el título no es infantil; si ya se pidió, lo indica. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.LockedOverlay(asked: Boolean) {
    Box(
        Modifier
            .matchParentSize()
            .background(Color.Black.copy(alpha = 0.55f)),
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.align(Alignment.Center).padding(8.dp),
    ) {
        Icon(if (asked) AppIcons.Check else AppIcons.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(6.dp))
        Text(
            text = localizedStringResource(if (asked) StringsR.string.home_requested else StringsR.string.home_locked),
            color = Color.White,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
        )
    }
}
