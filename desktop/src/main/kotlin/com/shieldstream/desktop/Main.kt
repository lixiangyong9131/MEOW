package com.shieldstream.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.zIndex
import com.shieldstream.desktop.data.DesktopCatalogService
import com.shieldstream.desktop.data.DesktopCoverStore
import com.shieldstream.desktop.data.DesktopMyListStore
import com.shieldstream.desktop.data.DesktopSettingsStore
import com.shieldstream.desktop.data.DesktopSkipStore
import com.shieldstream.desktop.data.DesktopWatchProgressEntry
import com.shieldstream.desktop.data.DesktopWatchProgressStore
import com.shieldstream.desktop.theme.DesktopColors
import com.shieldstream.desktop.theme.DesktopShapes
import com.shieldstream.desktop.theme.DesktopTheme
import com.shieldstream.desktop.theme.tr
import com.shieldstream.desktop.ui.components.DesktopContextMenuController
import com.shieldstream.desktop.ui.components.DesktopContextMenuOverlay
import com.shieldstream.desktop.ui.components.LocalContextMenuController
import com.shieldstream.desktop.ui.components.loadDesktopResourceBitmap
import com.shieldstream.desktop.ui.screens.DesktopCategoryAllScreen
import com.shieldstream.desktop.ui.screens.DesktopContinueAllScreen
import com.shieldstream.desktop.ui.screens.DesktopDetailsScreen
import com.shieldstream.desktop.ui.screens.DesktopHomeScreen
import com.shieldstream.desktop.ui.screens.DesktopMyListScreen
import com.shieldstream.desktop.ui.screens.DesktopNavDestination
import com.shieldstream.desktop.ui.screens.DesktopPlayerScreen
import com.shieldstream.desktop.ui.screens.DesktopSearchScreen
import com.shieldstream.desktop.ui.screens.DesktopSettingsScreen
import com.shieldstream.desktop.ui.screens.DesktopSidebar
import com.shieldstream.desktop.ui.screens.PlayerLaunchRequest
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.RowStyle
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface BrowseSubPage {
    data class CategoryAll(
        val filter: HomeFilter,
        val rowId: String,
        val title: String,
        val initialItems: List<CatalogItem>,
        val style: RowStyle,
    ) : BrowseSubPage
    data class ContinueAll(val filter: HomeFilter) : BrowseSubPage
    data class Details(val item: CatalogItem) : BrowseSubPage
}

private sealed interface DesktopRoute {
    data object Browse : DesktopRoute
    data class Player(val request: PlayerLaunchRequest) : DesktopRoute
}

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    System.setProperty("apple.awt.application.appearance", "NSAppearanceNameDarkAqua")
    application {
    val settingsStore = remember { DesktopSettingsStore() }
    val coverStore = remember { DesktopCoverStore() }
    val watchProgressStore = remember { DesktopWatchProgressStore() }
    val myListStore = remember { DesktopMyListStore() }
    val skipStore = remember { DesktopSkipStore() }
    val catalogService = remember { DesktopCatalogService(settingsStore, coverStore) }

    val windowState = rememberWindowState(
        size = DpSize(1360.dp, 840.dp),
        position = WindowPosition(Alignment.Center),
    )

    val contextMenuController = remember { DesktopContextMenuController() }
    val backStack = remember { mutableStateListOf<DesktopRoute>(DesktopRoute.Browse) }
    val browseSubStack = remember { mutableStateListOf<BrowseSubPage>() }
    val homeListStates = remember { HomeFilter.entries.associateWith { LazyListState() } }
    var selectedNav by remember { mutableStateOf(DesktopNavDestination.HOME) }
    var sidebarExpanded by remember { mutableStateOf(true) }
    var toastMsg by remember { mutableStateOf<String?>(null) }
    var resolvingPlaybackTitle by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun showToast(msg: String) {
        toastMsg = msg
    }

    LaunchedEffect(toastMsg) {
        if (toastMsg != null) {
            delay(2_400L)
            toastMsg = null
        }
    }

    fun popRoute() {
        if (contextMenuController.visible) {
            contextMenuController.dismiss()
            return
        }
        if (backStack.size > 1) {
            backStack.removeAt(backStack.lastIndex)
            if (windowState.placement == WindowPlacement.Fullscreen && backStack.lastOrNull() !is DesktopRoute.Player) {
                windowState.placement = WindowPlacement.Floating
            }
        } else if (browseSubStack.isNotEmpty()) {
            browseSubStack.removeAt(browseSubStack.lastIndex)
        }
    }

    fun openDetails(item: CatalogItem) {
        browseSubStack.add(BrowseSubPage.Details(item))
    }

    fun quickPlayItem(
        item: CatalogItem,
        explicitEpisodeNum: Int? = null,
        fromStart: Boolean = false,
    ) {
        scope.launch {
            resolvingPlaybackTitle = item.title
            val details = runCatching { catalogService.getDetails(item) }.getOrNull()
            val richItem = details?.item ?: item
            val saved = watchProgressStore.latestForItem(item.key)

            var episodes: List<Episode> = emptyList()
            var targetEp: Episode? = null
            if (richItem.type == MediaType.TV) {
                val seasonNum = details?.seasons?.firstOrNull()?.number ?: saved?.season ?: 1
                episodes = runCatching { catalogService.getEpisodes(richItem, seasonNum) }.getOrDefault(emptyList())
                val wantEpNum = explicitEpisodeNum ?: saved?.episode ?: 1
                targetEp = episodes.firstOrNull { it.number == wantEpNum } ?: episodes.firstOrNull()
            }

            var latestSources: List<StreamSource> = emptyList()
            catalogService.getStreamsFlow(richItem, targetEp).collect { list ->
                latestSources = list
            }
            resolvingPlaybackTitle = null

            val firstSource = latestSources.firstOrNull()
            if (firstSource == null) {
                showToast(tr("暂未找到直连片源，已为你打开详情页", "No direct stream yet, opening details"))
                openDetails(richItem)
                return@launch
            }
            val resumeMs = if (fromStart) 0L else {
                if (targetEp != null) {
                    watchProgressStore.progressForEpisode(richItem.key, targetEp.season, targetEp.number)
                        ?.takeIf { !it.isWatched }?.positionMs ?: 0L
                } else {
                    saved?.takeIf { !it.isWatched }?.positionMs ?: 0L
                }
            }
            backStack.add(
                DesktopRoute.Player(
                    PlayerLaunchRequest(
                        item = richItem,
                        episodes = episodes,
                        episode = targetEp,
                        sources = latestSources,
                        selectedSource = firstSource,
                        resumeMs = resumeMs,
                    ),
                ),
            )
        }
    }

    val appIcon = remember { loadDesktopResourceBitmap("meow_logo.png")?.let(::BitmapPainter) }

    Window(
        onCloseRequest = ::exitApplication,
        state = windowState,
        title = "MEOW",
        icon = appIcon,
        onPreviewKeyEvent = { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape && backStack.lastOrNull() !is DesktopRoute.Player) {
                if (contextMenuController.visible) {
                    contextMenuController.dismiss()
                    true
                } else if (backStack.size > 1 || browseSubStack.isNotEmpty()) {
                    popRoute()
                    true
                } else false
            } else false
        },
    ) {
        LaunchedEffect(window) {
            val bg = java.awt.Color(11, 13, 18)
            window.background = bg
            window.rootPane?.background = bg
        }
        DesktopTheme {
            CompositionLocalProvider(LocalContextMenuController provides contextMenuController) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DesktopColors.Background)
                        .onPointerEvent(PointerEventType.Press) { event ->
                            if (event.button == PointerButton.Back) {
                                popRoute()
                            }
                        },
                ) {
                    when (val currentRoute = backStack.lastOrNull() ?: DesktopRoute.Browse) {
                        is DesktopRoute.Browse -> {
                            Row(modifier = Modifier.fillMaxSize()) {
                                DesktopSidebar(
                                    selected = selectedNav,
                                    expanded = sidebarExpanded,
                                    onToggleExpanded = { sidebarExpanded = !sidebarExpanded },
                                    onSelect = { dest ->
                                        selectedNav = dest
                                        browseSubStack.clear()
                                    },
                                )
                                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                                    when (val subPage = browseSubStack.lastOrNull()) {
                                        is BrowseSubPage.CategoryAll -> {
                                            DesktopCategoryAllScreen(
                                                filter = subPage.filter,
                                                rowId = subPage.rowId,
                                                title = subPage.title,
                                                initialItems = subPage.initialItems,
                                                style = subPage.style,
                                                catalogService = catalogService,
                                                myListStore = myListStore,
                                                onBack = ::popRoute,
                                                onOpenDetails = ::openDetails,
                                                onQuickPlay = { item -> quickPlayItem(item) },
                                                onShowToast = ::showToast,
                                            )
                                        }
                                        is BrowseSubPage.ContinueAll -> {
                                            DesktopContinueAllScreen(
                                                filter = subPage.filter,
                                                catalogService = catalogService,
                                                watchProgressStore = watchProgressStore,
                                                onBack = ::popRoute,
                                                onResumeContinue = { entry, fromStart ->
                                                    quickPlayItem(
                                                        item = entry.item.toDomain(),
                                                        explicitEpisodeNum = entry.episode,
                                                        fromStart = fromStart,
                                                    )
                                                },
                                                onOpenDetails = ::openDetails,
                                                onShowToast = ::showToast,
                                            )
                                        }
                                        is BrowseSubPage.Details -> {
                                            key(subPage.item.key) {
                                                DesktopDetailsScreen(
                                                    initialItem = subPage.item,
                                                    catalogService = catalogService,
                                                    watchProgressStore = watchProgressStore,
                                                    myListStore = myListStore,
                                                    skipStore = skipStore,
                                                    onBack = ::popRoute,
                                                    onSelectItem = { newItem ->
                                                        if (browseSubStack.isNotEmpty()) {
                                                            browseSubStack[browseSubStack.lastIndex] = BrowseSubPage.Details(newItem)
                                                        } else {
                                                            browseSubStack.add(BrowseSubPage.Details(newItem))
                                                        }
                                                    },
                                                    onPlay = { item, episodes, ep, sources, picked, resumeMs ->
                                                        backStack.add(
                                                            DesktopRoute.Player(
                                                                PlayerLaunchRequest(
                                                                    item = item,
                                                                    episodes = episodes,
                                                                    episode = ep,
                                                                    sources = sources,
                                                                    selectedSource = picked,
                                                                    resumeMs = resumeMs,
                                                                ),
                                                            ),
                                                        )
                                                    },
                                                    onShowToast = ::showToast,
                                                )
                                            }
                                        }
                                        null -> when (selectedNav) {
                                            DesktopNavDestination.HOME,
                                            DesktopNavDestination.TV,
                                            DesktopNavDestination.MOVIES,
                                            DesktopNavDestination.ANIME,
                                            -> {
                                                val filter = when (selectedNav) {
                                                    DesktopNavDestination.TV -> HomeFilter.TV
                                                    DesktopNavDestination.MOVIES -> HomeFilter.MOVIES
                                                    DesktopNavDestination.ANIME -> HomeFilter.ANIME
                                                    else -> HomeFilter.ALL
                                                }
                                                DesktopHomeScreen(
                                                    filter = filter,
                                                    listState = homeListStates[filter] ?: LazyListState(),
                                                    catalogService = catalogService,
                                                    watchProgressStore = watchProgressStore,
                                                    myListStore = myListStore,
                                                    onOpenDetails = ::openDetails,
                                                    onQuickPlay = { item -> quickPlayItem(item) },
                                                    onResumeContinue = { entry, fromStart ->
                                                        quickPlayItem(
                                                            item = entry.item.toDomain(),
                                                            explicitEpisodeNum = entry.episode,
                                                            fromStart = fromStart,
                                                        )
                                                    },
                                                    onOpenCategoryAll = { f, row ->
                                                        browseSubStack.add(
                                                            BrowseSubPage.CategoryAll(
                                                                filter = f,
                                                                rowId = row.id,
                                                                title = row.title,
                                                                initialItems = row.items,
                                                                style = row.style,
                                                            ),
                                                        )
                                                    },
                                                    onOpenContinueAll = { f ->
                                                        browseSubStack.add(BrowseSubPage.ContinueAll(f))
                                                    },
                                                    onShowToast = ::showToast,
                                                )
                                            }
                                            DesktopNavDestination.SEARCH -> {
                                                DesktopSearchScreen(
                                                    catalogService = catalogService,
                                                    settingsStore = settingsStore,
                                                    myListStore = myListStore,
                                                    onOpenDetails = ::openDetails,
                                                    onQuickPlay = { item -> quickPlayItem(item) },
                                                    onShowToast = ::showToast,
                                                )
                                            }
                                            DesktopNavDestination.MY_LIST -> {
                                                DesktopMyListScreen(
                                                    myListStore = myListStore,
                                                    onOpenDetails = ::openDetails,
                                                    onQuickPlay = { item -> quickPlayItem(item) },
                                                    onShowToast = ::showToast,
                                                )
                                            }
                                            DesktopNavDestination.SETTINGS -> {
                                                DesktopSettingsScreen(
                                                    catalogService = catalogService,
                                                    settingsStore = settingsStore,
                                                    onShowToast = ::showToast,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        is DesktopRoute.Player -> {
                            DesktopPlayerScreen(
                                request = currentRoute.request,
                                catalogService = catalogService,
                                settingsStore = settingsStore,
                                watchProgressStore = watchProgressStore,
                                skipStore = skipStore,
                                isFullscreen = windowState.placement == WindowPlacement.Fullscreen,
                                onToggleFullscreen = {
                                    windowState.placement = if (windowState.placement == WindowPlacement.Fullscreen) {
                                        WindowPlacement.Floating
                                    } else {
                                        WindowPlacement.Fullscreen
                                    }
                                },
                                onExitFullscreen = {
                                    windowState.placement = WindowPlacement.Floating
                                },
                                onBack = ::popRoute,
                                onShowToast = ::showToast,
                            )
                        }
                    }

                    // Quick-play loading overlay
                    if (resolvingPlaybackTitle != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.55f))
                                .zIndex(500f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(DesktopShapes.Panel)
                                    .background(DesktopColors.SurfaceElevated)
                                    .border(1.dp, DesktopColors.BorderStrong, DesktopShapes.Panel)
                                    .padding(horizontal = 24.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                Text(
                                    text = tr("正在解析《${resolvingPlaybackTitle}》片源...", "Resolving sources for ${resolvingPlaybackTitle}..."),
                                    color = DesktopColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }

                    // Toast pill
                    AnimatedVisibility(
                        visible = toastMsg != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp).zIndex(900f),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(DesktopShapes.Pill)
                                .background(DesktopColors.SurfaceElevated)
                                .border(1.dp, DesktopColors.BorderStrong, DesktopShapes.Pill)
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                        ) {
                            Text(toastMsg.orEmpty(), color = DesktopColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    // Global Desktop Right-Click Context Menu
                    DesktopContextMenuOverlay(contextMenuController)
                }
            }
        }
    }
    }
}
