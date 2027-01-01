package com.shieldstream.tv.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.shieldstream.tv.ui.R as UiR
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.domain.SourceProvider
import com.shieldstream.tv.model.AppLanguage
import com.shieldstream.tv.model.AudioCodec
import com.shieldstream.tv.model.DeviceOptimization
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.SourceExclusions
import com.shieldstream.tv.settings.update.UpdateCard
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.strings.sectionResource
import com.shieldstream.tv.ui.component.ProvideMinimalScroll
import com.shieldstream.tv.ui.component.TouchBackButton
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.component.restartApp
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import kotlinx.coroutines.launch

private enum class SettingsSectionTab(@param:StringRes val labelRes: Int) {
    SOURCES(StringsR.string.settings_tab_sources),
    PLAYBACK(StringsR.string.settings_playback),
    SYSTEM(StringsR.string.settings_about),
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenSetup: () -> Unit = {},
    onOpenPhoneConfig: () -> Unit = {},
    onOpenAddons: () -> Unit = {},
    onOpenCmsSources: () -> Unit = {},
    onOpenRequests: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ready = state as? SettingsUiState.Ready
    val context = LocalContext.current
    val cmsSources by viewModel.cmsSources.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val sourceExclusions by viewModel.sourceExclusions.collectAsStateWithLifecycle()
    val brokenSourceCount by viewModel.brokenSourceCount.collectAsStateWithLifecycle()
    val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()
    val pendingRequestCount by viewModel.pendingRequestCount.collectAsStateWithLifecycle()
    val matchContentFrameRate by viewModel.matchContentFrameRate.collectAsStateWithLifecycle()

    Box(
        Modifier
            .fillMaxSize()
            .background(SettingsBackground),
    ) {
        when (val s = state) {
            SettingsUiState.Loading -> Unit
            is SettingsUiState.Ready -> {
                NetflixSettingsLayout(
                    state = s,
                    onBack = onBack,
                    onEditKey = { service ->
                        if (service == ApiService.AIOSTREAMS) onOpenAddons() else viewModel.openEditor(service)
                    },
                    onBuffer = viewModel::changeBuffer,
                    onSeekMode = viewModel::setSeekThumbnails,
                    onDebrid = viewModel::setDebrid,
                    onDeviceOptimization = viewModel::setDeviceOptimization,
                    onExperimentalSync = viewModel::setExperimentalSubtitleSync,
                    matchContentFrameRate = matchContentFrameRate,
                    onMatchContentFrameRate = viewModel::setMatchContentFrameRate,
                    onOpenSetup = onOpenSetup,
                    onOpenPhoneConfig = onOpenPhoneConfig,
                    onOpenCmsSources = onOpenCmsSources,
                    onOpenDownloads = onOpenDownloads,
                    cmsEnabledCount = cmsSources.count { it.enabled },
                    cmsTotalCount = cmsSources.size,
                    onOpenRequests = onOpenRequests,
                    showRequests = isAdmin,
                    pendingRequestCount = pendingRequestCount,
                    onLanguage = { language -> viewModel.setLanguage(language) { restartApp(context) } },
                    providers = providers,
                    onToggleProvider = viewModel::toggleProvider,
                    sourceExclusions = sourceExclusions,
                    brokenSourceCount = brokenSourceCount,
                    onRestoreBrokenSources = viewModel::restoreBrokenSources,
                    onToggleQuality = viewModel::toggleExcludedQuality,
                    onToggleHdrType = viewModel::toggleExcludedHdrType,
                    onToggleAudioCodec = viewModel::toggleExcludedAudioCodec,
                )
                s.editor?.let { editor ->
                    KeyEditorDialog(
                        editor = editor,
                        onSave = viewModel::saveKey,
                        onRemove = viewModel::removeKey,
                        onClose = viewModel::closeEditor,
                        onAllDebridConnected = viewModel::completeAllDebridConnect,
                    )
                }
            }
        }
    }
}

@Composable
private fun NetflixSettingsLayout(
    state: SettingsUiState.Ready,
    onBack: () -> Unit,
    onEditKey: (ApiService) -> Unit,
    onBuffer: (Int) -> Unit,
    onSeekMode: (Boolean) -> Unit,
    onDebrid: (DebridService) -> Unit,
    onDeviceOptimization: (DeviceOptimization) -> Unit,
    onExperimentalSync: (Boolean) -> Unit,
    matchContentFrameRate: Boolean,
    onMatchContentFrameRate: (Boolean) -> Unit,
    onOpenSetup: () -> Unit,
    onOpenPhoneConfig: () -> Unit,
    onOpenCmsSources: () -> Unit,
    onOpenDownloads: () -> Unit,
    cmsEnabledCount: Int,
    cmsTotalCount: Int,
    onOpenRequests: () -> Unit,
    showRequests: Boolean,
    pendingRequestCount: Int,
    @Suppress("UNUSED_PARAMETER") onLanguage: (AppLanguage) -> Unit,
    providers: Set<SourceProvider>,
    onToggleProvider: (SourceProvider) -> Unit,
    sourceExclusions: SourceExclusions,
    brokenSourceCount: Int,
    onRestoreBrokenSources: () -> Unit,
    onToggleQuality: (Quality) -> Unit,
    onToggleHdrType: (HdrType) -> Unit,
    onToggleAudioCodec: (AudioCodec) -> Unit,
) {
    var activeTab by rememberSaveable { mutableStateOf(SettingsSectionTab.SOURCES) }
    var rightPaneFocused by remember { mutableStateOf(false) }
    val railRequesters = remember { SettingsSectionTab.entries.associateWith { FocusRequester() } }
    val contentFirstRequester = remember { FocusRequester() }
    val serviceRequesters = remember { ApiService.entries.associateWith { FocusRequester() } }
    var lastEdited by rememberSaveable { mutableStateOf<ApiService?>(null) }
    var qualityExclusionsExpanded by rememberSaveable { mutableStateOf(false) }
    var videoExclusionsExpanded by rememberSaveable { mutableStateOf(false) }
    var audioExclusionsExpanded by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val adaptive = LocalAdaptiveLayout.current
    val statusTop = if (adaptive.isTv) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = if (adaptive.isTv) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LaunchedEffect(Unit) {
        if (state.editor == null && adaptive.isTv) {
            railRequesters[activeTab]?.requestFocusWithRetry()
        }
    }

    LaunchedEffect(state.editor == null) {
        if (state.editor == null && lastEdited != null) {
            withFrameNanos { }
            runCatching { serviceRequesters.getValue(lastEdited!!).requestFocus() }
            lastEdited = null
        }
    }

    LaunchedEffect(activeTab) {
        listState.scrollToItem(0)
    }

    val handleBack: () -> Unit = {
        if (!adaptive.useBottomNav && rightPaneFocused && adaptive.isTv) {
            scope.launch { railRequesters[activeTab]?.requestFocusWithRetry() }
        } else {
            onBack()
        }
    }
    BackHandler(enabled = state.editor == null, onBack = handleBack)

    @Composable
    fun SectionContentPane(currentTab: SettingsSectionTab, horizontalInset: androidx.compose.ui.unit.Dp) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                start = horizontalInset,
                end = horizontalInset,
                top = if (adaptive.useBottomNav) 16.dp else 30.dp,
                bottom = 30.dp + navBottom,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (!adaptive.useBottomNav) {
                item(key = "pane_header") {
                    Column(Modifier.padding(bottom = 6.dp)) {
                        Text(
                            text = localizedStringResource(currentTab.labelRes),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.10f)))
                    }
                }
            }

            when (currentTab) {
                SettingsSectionTab.SOURCES -> {
                    item(key = "cms_sources_entry") {
                        CmsSourcesEntryCard(
                            enabledCount = cmsEnabledCount,
                            totalCount = cmsTotalCount,
                            onClick = onOpenCmsSources,
                            modifier = Modifier.focusRequester(contentFirstRequester),
                        )
                    }
                    if (brokenSourceCount > 0) {
                        item(key = "broken_sources") {
                            BrokenSourcesCard(
                                count = brokenSourceCount,
                                onRestore = onRestoreBrokenSources,
                            )
                        }
                    }
                }

                SettingsSectionTab.PLAYBACK -> {
                    item(key = "lightweight_ui") {
                        Box(Modifier.focusRequester(contentFirstRequester)) { LightweightModeCard() }
                    }
                    item(key = "device_opt") {
                        DeviceOptimizationCard(
                            optimization = state.optimization,
                            capabilities = state.capabilities,
                            memoryProfile = state.memoryProfile,
                            onChange = onDeviceOptimization,
                        )
                    }
                    item(key = "buffer") {
                        BufferCard(
                            seconds = state.bufferSeconds,
                            enabled = state.optimization == DeviceOptimization.CUSTOM,
                            onChange = onBuffer,
                        )
                    }
                    item(key = "seek_mode") {
                        SeekModeCard(
                            thumbnails = state.seekThumbnails,
                            enabled = state.optimization == DeviceOptimization.CUSTOM,
                            onChange = onSeekMode,
                        )
                    }
                    if (!adaptive.isTv) {
                        item(key = "wifi_only_downloads") {
                            WifiOnlyDownloadsCard()
                        }
                        item(key = "offline_downloads_entry") {
                            OfflineDownloadsCard(onClick = onOpenDownloads)
                        }
                        item(key = "download_storage") {
                            DownloadStorageCard()
                        }
                    }
                }

                SettingsSectionTab.SYSTEM -> {
                    item(key = "update") {
                        UpdateCard(modifier = Modifier.focusRequester(contentFirstRequester))
                    }
                    item(key = "lan_sync") {
                        LanSyncCard()
                    }
                    item(key = "clear_cache") {
                        ClearCacheCard()
                    }
                }
            }
        }
    }

    val swipeTabsModifier = Modifier.swipeSettingsTabs(
        enabled = adaptive.showTouchControls,
        currentTab = activeTab,
        onChangeTab = { activeTab = it },
    )

    if (adaptive.useBottomNav) {
        Column(
            Modifier
                .fillMaxSize()
                .focusProperties { canFocus = state.editor == null }
                .padding(top = statusTop + 12.dp)
                .onBackKey(enabled = state.editor == null, onBack = handleBack),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                TouchBackButton(onClick = onBack)
                Spacer(Modifier.width(12.dp))
                Image(
                    painter = painterResource(UiR.drawable.blackcat_logo),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(26.dp).clip(RoundedCornerShape(6.dp)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = localizedStringResource(StringsR.string.settings_settings),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
            }
            val selectedIndex = SettingsSectionTab.entries.indexOf(activeTab).coerceAtLeast(0)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .height(40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(3.dp),
            ) {
                val tabWidth = maxWidth / SettingsSectionTab.entries.size
                val sliderOffset by animateDpAsState(
                    targetValue = tabWidth * selectedIndex,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "mobileSettingsTabSlider",
                )
                Box(
                    Modifier
                        .offset(x = sliderOffset)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.16f))
                        .border(1.dp, Color.White.copy(alpha = 0.26f), RoundedCornerShape(50)),
                )
                Row(Modifier.fillMaxSize()) {
                    SettingsSectionTab.entries.forEach { tab ->
                        val selected = tab == activeTab
                        val textColor by animateColorAsState(
                            targetValue = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
                            animationSpec = tween(160),
                            label = "mobileSettingsTabText",
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .tvClickable { activeTab = tab }
                                .padding(horizontal = 8.dp),
                        ) {
                            Text(
                                text = localizedStringResource(tab.labelRes),
                                color = textColor,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().then(swipeTabsModifier)) {
                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = {
                        val forward = targetState.ordinal >= initialState.ordinal
                        val enter = slideInHorizontally(tween(200)) { if (forward) it / 3 else -it / 3 } + fadeIn(tween(180))
                        val exit = slideOutHorizontally(tween(160)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(120))
                        enter togetherWith exit
                    },
                    label = "mobileSettingsTabContent",
                ) { currentTab ->
                    SectionContentPane(currentTab, horizontalInset = 16.dp)
                }
            }
        }
        return
    }

    Row(
        Modifier
            .fillMaxSize()
            .focusProperties { canFocus = state.editor == null }
            .onBackKey(enabled = state.editor == null, onBack = handleBack),
    ) {
        // Left Netflix TV / Tablet Settings Sidebar
        val tabIndex = SettingsSectionTab.entries.indexOf(activeTab).coerceAtLeast(0)
        val tabIndicatorY by animateDpAsState(
            targetValue = (tabIndex * 54 + 14).dp,
            animationSpec = tween(220),
            label = "settingsTabIndicatorY",
        )
        Column(
            modifier = Modifier
                .width(if (adaptive.isTablet) 236.dp else 280.dp)
                .fillMaxHeight()
                .background(Color(0xFF09090B))
                .padding(
                    start = if (adaptive.isTablet) 20.dp else 28.dp,
                    end = 18.dp,
                    top = 28.dp + statusTop,
                    bottom = 32.dp,
                ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp)) {
                if (adaptive.showTouchControls) {
                    TouchBackButton(onClick = onBack)
                    Spacer(Modifier.width(10.dp))
                }
                Image(
                    painter = painterResource(UiR.drawable.blackcat_logo),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp)),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "MEOW",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.5.sp,
                    ),
                    color = Color.White,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "· ${localizedStringResource(StringsR.string.settings_settings)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = SettingsMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(28.dp))
            Box {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsSectionTab.entries.forEach { tab ->
                        SettingsNavTabRow(
                            label = localizedStringResource(tab.labelRes),
                            selected = tab == activeTab,
                            onFocused = { activeTab = tab },
                            onEnterPane = {
                                activeTab = tab
                                if (adaptive.isTv) {
                                    scope.launch { contentFirstRequester.requestFocusWithRetry() }
                                }
                            },
                            modifier = Modifier.focusRequester(railRequesters.getValue(tab)),
                        )
                    }
                }
                Box(
                    Modifier
                        .offset(x = 12.dp, y = tabIndicatorY)
                        .width(3.dp)
                        .height(20.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White),
                )
            }
            Spacer(Modifier.weight(1f))
            if (adaptive.isTv) {
                Text(
                    text = localizedStringResource(StringsR.string.player_back_to_return_to_the_movie),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.42f),
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
        }

        // Hairline vertical divider
        Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.08f)))

        // Right Content Pane
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(top = statusTop)
                .then(swipeTabsModifier)
                .onPreviewKeyEvent { event ->
                    if (adaptive.isTv && event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                        scope.launch { railRequesters[activeTab]?.requestFocusWithRetry() }
                        true
                    } else {
                        false
                    }
                }
                .onFocusChanged { rightPaneFocused = it.hasFocus },
        ) {
            ProvideMinimalScroll(margin = 48.dp) {
                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = {
                        (fadeIn(tween(180)) + slideInVertically(tween(180)) { 18 }) togetherWith fadeOut(tween(110))
                    },
                    label = "settingsTabContent",
                ) { currentTab ->
                    SectionContentPane(
                        currentTab = currentTab,
                        horizontalInset = if (adaptive.isTablet) 28.dp else 44.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsNavTabRow(
    label: String,
    selected: Boolean,
    onFocused: () -> Unit,
    onEnterPane: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = when {
            focused -> Color.White.copy(alpha = 0.16f)
            selected -> Color.White.copy(alpha = 0.06f)
            else -> Color.Transparent
        },
        animationSpec = tween(140),
        label = "navTabBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            focused -> Color.White
            selected -> Color.White.copy(alpha = 0.88f)
            else -> Color.White.copy(alpha = 0.56f)
        },
        animationSpec = tween(140),
        label = "navTabFg",
    )
    val rowShape = RoundedCornerShape(6.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) {
                    onEnterPane()
                    true
                } else {
                    false
                }
            }
            .background(bg, rowShape)
            .border(
                width = if (focused) 1.dp else 0.dp,
                color = if (focused) Color.White.copy(alpha = 0.24f) else Color.Transparent,
                shape = rowShape,
            )
            .tvClickable(onClick = onEnterPane)
            .padding(horizontal = 12.dp),
    ) {
        Spacer(Modifier.width(15.dp))
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CmsSourcesEntryCard(
    enabledCount: Int,
    totalCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FocusCard(modifier = modifier, onClick = onClick) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = localizedStringResource(StringsR.string.settings_cms_sources_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = Color.White,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = localizedStringResource(StringsR.string.settings_cms_sources_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = SettingsMuted,
                )
            }
            Spacer(Modifier.width(16.dp))
            Text(
                text = localizedStringResource(StringsR.string.settings_cms_sources_count, enabledCount, totalCount),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabledCount > 0) SettingsGreen else SettingsAmber,
            )
        }
    }
}

@Composable
private fun Modifier.swipeSettingsTabs(
    enabled: Boolean,
    currentTab: SettingsSectionTab,
    onChangeTab: (SettingsSectionTab) -> Unit,
): Modifier {
    if (!enabled) return this
    val latestTab by rememberUpdatedState(currentTab)
    val latestOnChange by rememberUpdatedState(onChangeTab)
    val thresholdPx = with(LocalDensity.current) { 56.dp.toPx() }
    return pointerInput(thresholdPx) {
        var totalDrag = 0f
        detectHorizontalDragGestures(
            onDragStart = { totalDrag = 0f },
            onDragCancel = { totalDrag = 0f },
            onDragEnd = {
                val tabs = SettingsSectionTab.entries
                val idx = tabs.indexOf(latestTab)
                if (totalDrag <= -thresholdPx && idx < tabs.lastIndex) {
                    latestOnChange(tabs[idx + 1])
                } else if (totalDrag >= thresholdPx && idx > 0) {
                    latestOnChange(tabs[idx - 1])
                }
                totalDrag = 0f
            },
            onHorizontalDrag = { _, dragAmount ->
                totalDrag += dragAmount
            },
        )
    }
}
