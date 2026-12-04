package com.shieldstream.desktop.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.desktop.data.DesktopCatalogService
import com.shieldstream.desktop.data.DesktopSettingsStore
import com.shieldstream.desktop.data.DesktopSkipStore
import com.shieldstream.desktop.data.DesktopSystemUtils
import com.shieldstream.desktop.data.DesktopWatchProgressStore
import com.shieldstream.desktop.data.SkipRange
import com.shieldstream.desktop.player.DesktopVideoPlayerState
import com.shieldstream.desktop.player.rememberDesktopVideoPlayerState
import com.shieldstream.desktop.theme.DesktopColors
import com.shieldstream.desktop.theme.DesktopShapes
import com.shieldstream.desktop.theme.handCursor
import com.shieldstream.desktop.theme.tr
import com.shieldstream.desktop.ui.components.ContextMenuAction
import com.shieldstream.desktop.ui.components.desktopRightClickMenu
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.model.VideoFit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class PlayerPopup {
    NONE, EPISODES, SOURCES, SPEED, SKIP,
}

private data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class PlayerLaunchRequest(
    val item: CatalogItem,
    val episodes: List<Episode>,
    val episode: Episode?,
    val sources: List<StreamSource>,
    val selectedSource: StreamSource,
    val resumeMs: Long = 0L,
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopPlayerScreen(
    request: PlayerLaunchRequest,
    catalogService: DesktopCatalogService,
    settingsStore: DesktopSettingsStore,
    watchProgressStore: DesktopWatchProgressStore,
    skipStore: DesktopSkipStore,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onExitFullscreen: () -> Unit,
    onBack: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings by settingsStore.state.collectAsState()
    val skipRanges by skipStore.ranges.collectAsState()
    val externalPlayers = remember { DesktopSystemUtils.detectExternalPlayers() }

    var currentEpisode by remember(request) { mutableStateOf(request.episode) }
    var availableSources by remember(request) { mutableStateOf(request.sources) }
    var currentSource by remember(request) { mutableStateOf(request.selectedSource) }
    var failedSourceIds by remember(request, currentEpisode?.number) { mutableStateOf<Set<String>>(emptySet()) }
    var pendingResumeMs by remember(request) { mutableLongStateOf(request.resumeMs) }

    var videoFit by remember {
        mutableStateOf(runCatching { VideoFit.valueOf(settings.videoFit) }.getOrDefault(VideoFit.FIT))
    }
    var speed by remember { mutableFloatStateOf(settings.playbackSpeed.coerceIn(0.5f, 2.0f)) }
    var muted by remember { mutableStateOf(false) }
    var savedVolume by remember { mutableFloatStateOf(settings.volume.coerceIn(0f, 1f)) }

    var osdVisible by remember { mutableStateOf(true) }
    var pointerOverControls by remember { mutableStateOf(false) }
    var activePopup by remember { mutableStateOf(PlayerPopup.NONE) }
    var activityTick by remember { mutableIntStateOf(0) }
    var lastBumpMs by remember { mutableLongStateOf(0L) }
    var centerBadgeText by remember { mutableStateOf<String?>(null) }
    var subtitleCues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var subtitleLabel by remember { mutableStateOf<String?>(null) }
    var skippedIntroForEp by remember(currentEpisode?.number) { mutableStateOf(false) }
    var advancedNextForEp by remember(currentEpisode?.number) { mutableStateOf(false) }
    var isDraggingSeek by remember { mutableStateOf(false) }
    var dragPreviewMs by remember { mutableLongStateOf(0L) }

    val playerState = rememberDesktopVideoPlayerState()
    val keyFocusRequester = remember { FocusRequester() }
    val skipRange = remember(skipRanges, request.item.key) { skipStore.get(request.item.key) }

    val nextEpisode = remember(request.episodes, currentEpisode) {
        val cur = currentEpisode ?: return@remember null
        request.episodes.firstOrNull { it.number == cur.number + 1 }
    }

    fun bumpActivity() {
        val now = System.currentTimeMillis()
        if (!osdVisible || now - lastBumpMs >= 350L) {
            osdVisible = true
            lastBumpMs = now
            activityTick++
        }
    }

    fun flashCenterBadge(msg: String) {
        centerBadgeText = msg
    }

    LaunchedEffect(centerBadgeText) {
        if (centerBadgeText != null) {
            delay(1_100L)
            centerBadgeText = null
        }
    }

    LaunchedEffect(Unit) {
        runCatching { keyFocusRequester.requestFocus() }
        playerState.volume = if (muted) 0f else savedVolume
        playerState.playbackSpeed = speed
    }

    LaunchedEffect(currentSource.directUrl) {
        val url = currentSource.directUrl.orEmpty()
        if (url.isNotBlank()) {
            playerState.clearError()
            playerState.volume = if (muted) 0f else savedVolume
            playerState.playbackSpeed = speed
            playerState.openUri(url)
        }
    }

    val durationMs = playerState.durationMs

    // Apply pending resume position once duration is known
    LaunchedEffect(durationMs, pendingResumeMs) {
        if (durationMs > 0L && pendingResumeMs > 3_000L && pendingResumeMs < durationMs - 5_000L) {
            playerState.seekToMs(pendingResumeMs)
            pendingResumeMs = 0L
        }
    }

    // Auto-hide OSD after 3 seconds of inactivity
    LaunchedEffect(activityTick, osdVisible, pointerOverControls, activePopup, playerState.isPlaying) {
        if (osdVisible && !pointerOverControls && activePopup == PlayerPopup.NONE && playerState.isPlaying) {
            delay(3_000L)
            osdVisible = false
        }
    }

    fun saveCurrentProgress() {
        val d = playerState.durationMs
        val p = playerState.positionMs
        if (d > 0L && p > 2_000L) {
            watchProgressStore.saveProgress(
                item = request.item,
                season = currentEpisode?.season,
                episode = currentEpisode?.number,
                episodeTitle = currentEpisode?.title,
                positionMs = p,
                durationMs = d,
            )
        }
    }

    fun switchToEpisode(ep: Episode) {
        saveCurrentProgress()
        currentEpisode = ep
        pendingResumeMs = watchProgressStore.progressForEpisode(request.item.key, ep.season, ep.number)
            ?.takeIf { !it.isWatched }?.positionMs ?: 0L
        scope.launch {
            var latestList: List<StreamSource> = emptyList()
            catalogService.getStreamsFlow(request.item, ep).collect { list ->
                latestList = list
                if (availableSources.isEmpty() || latestList.isNotEmpty()) {
                    availableSources = list
                }
            }
            val preferredProvider = currentSource.provider
            val picked = latestList.firstOrNull { it.provider == preferredProvider } ?: latestList.firstOrNull()
            if (picked != null) {
                currentSource = picked
            } else {
                onShowToast(tr("第 ${ep.number} 集暂无可用片源", "No sources for Ep ${ep.number}"))
            }
        }
    }

    // Periodic progress saving + auto-skip intro/outro + auto-next episode
    LaunchedEffect(currentEpisode?.number, currentSource.id) {
        while (true) {
            delay(2_500L)
            val d = playerState.durationMs
            val p = playerState.positionMs
            if (d <= 0L) continue
            if (playerState.isPlaying && p > 4_000L) {
                watchProgressStore.saveProgress(
                    item = request.item,
                    season = currentEpisode?.season,
                    episode = currentEpisode?.number,
                    episodeTitle = currentEpisode?.title,
                    positionMs = p,
                    durationMs = d,
                )
            }
            if (settings.autoSkipIntro && skipRange.introSeconds > 0 && !skippedIntroForEp) {
                val introMs = skipRange.introSeconds * 1000L
                if (p in 1_000L until introMs && introMs < d - 10_000L) {
                    skippedIntroForEp = true
                    playerState.seekToMs(introMs)
                    onShowToast(tr("已自动跳过片头", "Skipped intro"))
                }
            }
            val outroLeadMs = if (settings.autoSkipIntro && skipRange.outroSeconds > 0) skipRange.outroSeconds * 1000L else 1_500L
            if (settings.autoNextEpisode && nextEpisode != null && !advancedNextForEp && d > 30_000L && (playerState.isCompleted || p >= d - outroLeadMs)) {
                advancedNextForEp = true
                switchToEpisode(nextEpisode)
            }
        }
    }

    // Auto-failover if current stream errors out
    LaunchedEffect(playerState.errorMessage) {
        val err = playerState.errorMessage ?: return@LaunchedEffect
        val failed = failedSourceIds + currentSource.id
        failedSourceIds = failed
        val fallback = availableSources.firstOrNull { it.id !in failed && !it.directUrl.isNullOrBlank() }
        if (fallback != null) {
            onShowToast(tr("当前线路失败，自动切换: ${fallback.provider}", "Source failed, switching to ${fallback.provider}"))
            currentSource = fallback
        } else {
            onShowToast(tr("播放失败: $err", "Playback error: $err"))
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            saveCurrentProgress()
            playerState.stop()
        }
    }

    fun seekBySeconds(deltaSec: Int) {
        val d = playerState.durationMs
        if (d <= 0L) return
        val targetMs = (playerState.positionMs + deltaSec * 1000L).coerceIn(0L, d)
        playerState.seekToMs(targetMs)
        flashCenterBadge(if (deltaSec > 0) "+${deltaSec}s" else "${deltaSec}s")
        bumpActivity()
    }

    fun togglePlayPause() {
        if (playerState.isPlaying) {
            playerState.pause()
            flashCenterBadge(tr("已暂停", "Paused"))
        } else {
            playerState.play()
            flashCenterBadge(tr("播放", "Playing"))
        }
        bumpActivity()
    }

    fun adjustVolume(delta: Float) {
        muted = false
        savedVolume = (savedVolume + delta).coerceIn(0f, 1f)
        playerState.volume = savedVolume
        settingsStore.update { it.copy(volume = savedVolume) }
        flashCenterBadge("${tr("音量", "Volume")} ${(savedVolume * 100).roundToInt()}%")
        bumpActivity()
    }

    fun toggleMute() {
        muted = !muted
        playerState.volume = if (muted) 0f else savedVolume
        flashCenterBadge(if (muted) tr("静音", "Muted") else "${tr("音量", "Volume")} ${(savedVolume * 100).roundToInt()}%")
        bumpActivity()
    }

    fun cycleVideoFit() {
        videoFit = videoFit.next()
        settingsStore.update { it.copy(videoFit = videoFit.name) }
        val label = when (videoFit) {
            VideoFit.FIT -> tr("适应窗口", "Fit")
            VideoFit.ZOOM -> tr("裁剪铺满", "Crop")
            VideoFit.STRETCH -> tr("拉伸填充", "Stretch")
        }
        flashCenterBadge(label)
        bumpActivity()
    }

    fun setCurrentPositionAsIntro() {
        val sec = (playerState.positionMs / 1000L).toInt().coerceAtLeast(1)
        skipStore.set(request.item.key, skipRange.copy(introSeconds = sec))
        if (!settings.autoSkipIntro) {
            settingsStore.update { it.copy(autoSkipIntro = true) }
        }
        onShowToast(tr("已设当前位置 (${formatTime(sec * 1000L)}) 为片头", "Intro set to ${formatTime(sec * 1000L)}"))
    }

    fun setCurrentPositionAsOutro() {
        val d = playerState.durationMs
        val p = playerState.positionMs
        if (d <= 0L) {
            onShowToast(tr("请等待视频总时长加载完成", "Duration not ready yet"))
            return
        }
        val remainSec = ((d - p) / 1000L).toInt().coerceAtLeast(1)
        skipStore.set(request.item.key, skipRange.copy(outroSeconds = remainSec))
        if (!settings.autoSkipIntro) {
            settingsStore.update { it.copy(autoSkipIntro = true) }
        }
        onShowToast(tr("已设当前位置 (-${formatTime(remainSec * 1000L)}) 为片尾", "Outro set (-${formatTime(remainSec * 1000L)})"))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(keyFocusRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.Spacebar -> { togglePlayPause(); true }
                    Key.DirectionLeft -> { seekBySeconds(-10); true }
                    Key.DirectionRight -> { seekBySeconds(10); true }
                    Key.DirectionUp -> { adjustVolume(0.05f); true }
                    Key.DirectionDown -> { adjustVolume(-0.05f); true }
                    Key.M -> { toggleMute(); true }
                    Key.F -> { onToggleFullscreen(); bumpActivity(); true }
                    Key.N -> {
                        nextEpisode?.let { switchToEpisode(it) }
                        true
                    }
                    Key.Escape -> {
                        when {
                            activePopup != PlayerPopup.NONE -> activePopup = PlayerPopup.NONE
                            isFullscreen -> onExitFullscreen()
                            else -> {
                                saveCurrentProgress()
                                onBack()
                            }
                        }
                        true
                    }
                    else -> false
                }
            }
            .onPointerEvent(PointerEventType.Move) { bumpActivity() }
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val deltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                if (deltaY != 0f) {
                    adjustVolume(if (deltaY < 0f) 0.05f else -0.05f)
                }
            }
            .desktopRightClickMenu {
                buildList {
                    add(
                        ContextMenuAction(
                            if (playerState.isPlaying) tr("暂停", "Pause") else tr("播放", "Play"),
                            if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        ) { togglePlayPause() },
                    )
                    add(ContextMenuAction(tr("快进 10 秒", "Forward 10s"), Icons.Rounded.Forward10) { seekBySeconds(10) })
                    add(ContextMenuAction(tr("快退 10 秒", "Rewind 10s"), Icons.Rounded.Replay10) { seekBySeconds(-10) })
                    if (nextEpisode != null) {
                        add(ContextMenuAction(tr("下一集: 第 ${nextEpisode.number} 集", "Next Ep ${nextEpisode.number}"), Icons.Rounded.SkipNext) {
                            switchToEpisode(nextEpisode)
                        })
                    }
                    add(ContextMenuAction(tr("切换画面比例", "Cycle Aspect Ratio"), Icons.Rounded.AspectRatio, dividerBefore = true) {
                        cycleVideoFit()
                    })
                    add(ContextMenuAction(tr("设当前位置为片头", "Set Current Position as Intro"), Icons.Rounded.FastForward) {
                        setCurrentPositionAsIntro()
                    })
                    add(ContextMenuAction(tr("设当前位置为片尾", "Set Current Position as Outro"), Icons.Rounded.FastForward) {
                        setCurrentPositionAsOutro()
                    })
                    add(ContextMenuAction(tr("加载本地字幕 (.srt/.vtt)", "Load Local Subtitle"), Icons.Rounded.Subtitles) {
                        val file = DesktopSystemUtils.pickSubtitleFile()
                        if (file != null) {
                            subtitleCues = parseSubtitleFile(file)
                            subtitleLabel = file.name
                            onShowToast(tr("已加载字幕: ${file.name}", "Loaded subtitle: ${file.name}"))
                        }
                    })
                    externalPlayers.firstOrNull()?.let { player ->
                        add(ContextMenuAction(tr("用 ${player.label} 打开", "Open in ${player.label}"), Icons.AutoMirrored.Rounded.OpenInNew, dividerBefore = true) {
                            playerState.pause()
                            DesktopSystemUtils.launchExternalPlayer(player, currentSource.directUrl.orEmpty())
                        })
                    }
                    add(ContextMenuAction(tr("复制当前流地址", "Copy Stream URL"), Icons.Rounded.ContentCopy) {
                        DesktopSystemUtils.copyToClipboard(currentSource.directUrl.orEmpty())
                        onShowToast(tr("已复制流地址", "Copied stream URL"))
                    })
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        if (activePopup != PlayerPopup.NONE) {
                            activePopup = PlayerPopup.NONE
                        } else {
                            togglePlayPause()
                        }
                    },
                    onDoubleTap = {
                        onToggleFullscreen()
                        bumpActivity()
                    },
                )
            },
    ) {
        DesktopVideoCanvas(
            playerState = playerState,
            videoFit = videoFit,
            modifier = Modifier.fillMaxSize(),
        )

        if (playerState.isLoading) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(44.dp))
                Text(
                    text = tr("正在缓冲视频流...", "Buffering video stream..."),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                )
            }
        }

        // External local subtitle overlay (isolated so position updates never recompose root)
        if (subtitleCues.isNotEmpty()) {
            PlayerSubtitleOverlay(
                playerState = playerState,
                subtitleCues = subtitleCues,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (osdVisible) 118.dp else 44.dp, start = 48.dp, end = 48.dp),
            )
        }

        AnimatedVisibility(
            visible = centerBadgeText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Box(
                modifier = Modifier
                    .clip(DesktopShapes.Panel)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(1.dp, DesktopColors.BorderStrong, DesktopShapes.Panel)
                    .padding(horizontal = 22.dp, vertical = 12.dp),
            ) {
                Text(centerBadgeText.orEmpty(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (!settings.autoSkipIntro && skipRange.introSeconds > 0) {
            PlayerSkipIntroButton(
                playerState = playerState,
                introSeconds = skipRange.introSeconds,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 28.dp, bottom = if (osdVisible) 118.dp else 32.dp),
            )
        }

        AnimatedVisibility(
            visible = osdVisible || activePopup != PlayerPopup.NONE,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)))
                        .onPointerEvent(PointerEventType.Enter) { pointerOverControls = true }
                        .onPointerEvent(PointerEventType.Exit) { pointerOverControls = false }
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        OsdIconButton(Icons.AutoMirrored.Rounded.ArrowBack, tr("返回", "Back")) {
                            if (isFullscreen) onExitFullscreen()
                            saveCurrentProgress()
                            onBack()
                        }
                        Column {
                            val titleLine = if (currentEpisode != null) {
                                "${request.item.title} · ${tr("第 ${currentEpisode?.number} 集", "Ep ${currentEpisode?.number}")}"
                            } else {
                                request.item.title
                            }
                            Text(titleLine, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${currentSource.provider} · ${currentSource.title}${subtitleLabel?.let { " · $it" }.orEmpty()}",
                                color = DesktopColors.TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        externalPlayers.firstOrNull()?.let { player ->
                            OsdTextButton(Icons.AutoMirrored.Rounded.OpenInNew, player.label) {
                                playerState.pause()
                                DesktopSystemUtils.launchExternalPlayer(player, currentSource.directUrl.orEmpty())
                            }
                        }
                        OsdIconButton(
                            icon = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            tooltip = tr("全屏 (F)", "Fullscreen (F)"),
                        ) {
                            onToggleFullscreen()
                        }
                    }
                }

                // Bottom Bar
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))))
                        .onPointerEvent(PointerEventType.Enter) { pointerOverControls = true }
                        .onPointerEvent(PointerEventType.Exit) { pointerOverControls = false }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DesktopSeekBar(
                        positionProvider = { if (isDraggingSeek) dragPreviewMs else playerState.positionMs },
                        durationMs = durationMs,
                        onDragStart = {
                            isDraggingSeek = true
                            dragPreviewMs = playerState.positionMs
                            bumpActivity()
                        },
                        onDrag = { targetMs ->
                            dragPreviewMs = targetMs
                            bumpActivity()
                        },
                        onCommitSeek = { targetMs ->
                            isDraggingSeek = false
                            playerState.seekToMs(targetMs)
                            bumpActivity()
                        },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OsdIconButton(
                                icon = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                tooltip = tr("播放/暂停 (Space)", "Play/Pause (Space)"),
                                primary = true,
                            ) { togglePlayPause() }

                            OsdIconButton(Icons.Rounded.Replay10, "-10s") { seekBySeconds(-10) }
                            OsdIconButton(Icons.Rounded.Forward10, "+10s") { seekBySeconds(10) }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                OsdIconButton(
                                    icon = if (muted || savedVolume <= 0.01f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                    tooltip = tr("静音 (M)", "Mute (M)"),
                                ) { toggleMute() }
                                Slider(
                                    value = if (muted) 0f else savedVolume,
                                    onValueChange = { v ->
                                        muted = false
                                        savedVolume = v
                                        playerState.volume = v
                                        settingsStore.update { it.copy(volume = v) }
                                        bumpActivity()
                                    },
                                    modifier = Modifier.width(96.dp),
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = DesktopColors.Accent,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                                    ),
                                )
                            }

                            PlayerTimeLabel(
                                positionProvider = { if (isDraggingSeek) dragPreviewMs else playerState.positionMs },
                                durationMs = durationMs,
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (nextEpisode != null) {
                                OsdTextButton(Icons.Rounded.SkipNext, tr("下一集", "Next")) {
                                    switchToEpisode(nextEpisode)
                                }
                            }
                            if (request.episodes.isNotEmpty()) {
                                OsdTextButton(
                                    icon = Icons.AutoMirrored.Rounded.List,
                                    label = tr("剧集", "Episodes"),
                                    active = activePopup == PlayerPopup.EPISODES,
                                ) {
                                    activePopup = if (activePopup == PlayerPopup.EPISODES) PlayerPopup.NONE else PlayerPopup.EPISODES
                                }
                            }
                            OsdTextButton(
                                icon = Icons.Rounded.Layers,
                                label = tr("片源", "Sources"),
                                active = activePopup == PlayerPopup.SOURCES,
                            ) {
                                activePopup = if (activePopup == PlayerPopup.SOURCES) PlayerPopup.NONE else PlayerPopup.SOURCES
                            }
                            OsdTextButton(
                                icon = Icons.Rounded.FastForward,
                                label = tr("跳过设置", "Skip"),
                                active = activePopup == PlayerPopup.SKIP,
                            ) {
                                activePopup = if (activePopup == PlayerPopup.SKIP) PlayerPopup.NONE else PlayerPopup.SKIP
                            }
                            OsdTextButton(
                                icon = Icons.Rounded.Speed,
                                label = "${speed}x",
                                active = activePopup == PlayerPopup.SPEED,
                            ) {
                                activePopup = if (activePopup == PlayerPopup.SPEED) PlayerPopup.NONE else PlayerPopup.SPEED
                            }
                            OsdTextButton(
                                icon = Icons.Rounded.AspectRatio,
                                label = when (videoFit) {
                                    VideoFit.FIT -> tr("适应", "Fit")
                                    VideoFit.ZOOM -> tr("裁剪", "Crop")
                                    VideoFit.STRETCH -> tr("拉伸", "Stretch")
                                },
                            ) { cycleVideoFit() }
                            OsdTextButton(
                                icon = Icons.Rounded.Subtitles,
                                label = tr("字幕", "Subs"),
                                active = subtitleCues.isNotEmpty(),
                            ) {
                                if (subtitleCues.isNotEmpty()) {
                                    subtitleCues = emptyList()
                                    subtitleLabel = null
                                    onShowToast(tr("已关闭外挂字幕", "Subtitle cleared"))
                                } else {
                                    val file = DesktopSystemUtils.pickSubtitleFile()
                                    if (file != null) {
                                        subtitleCues = parseSubtitleFile(file)
                                        subtitleLabel = file.name
                                        onShowToast(tr("已加载字幕: ${file.name}", "Loaded: ${file.name}"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (activePopup != PlayerPopup.NONE) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 24.dp, bottom = 100.dp)
                    .widthIn(min = 260.dp, max = 380.dp)
                    .heightIn(max = 420.dp)
                    .clip(DesktopShapes.Panel)
                    .background(DesktopColors.SurfaceElevated.copy(alpha = 0.96f))
                    .border(1.dp, DesktopColors.BorderStrong, DesktopShapes.Panel)
                    .onPointerEvent(PointerEventType.Enter) { pointerOverControls = true }
                    .onPointerEvent(PointerEventType.Exit) { pointerOverControls = false }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(14.dp),
            ) {
                when (activePopup) {
                    PlayerPopup.EPISODES -> PopupListColumn(
                        title = tr("选择剧集", "Select Episode"),
                        onClose = { activePopup = PlayerPopup.NONE },
                    ) {
                        items(request.episodes, key = { it.number }) { ep ->
                            val selected = currentEpisode?.number == ep.number
                            PopupRowItem(
                                label = tr("第 ${ep.number} 集", "Ep ${ep.number}") +
                                    if (ep.title.isNotBlank() && !ep.title.contains("第")) " · ${ep.title}" else "",
                                selected = selected,
                                onClick = {
                                    activePopup = PlayerPopup.NONE
                                    if (!selected) switchToEpisode(ep)
                                },
                            )
                        }
                    }
                    PlayerPopup.SOURCES -> PopupListColumn(
                        title = tr("切换播放片源", "Switch Source"),
                        onClose = { activePopup = PlayerPopup.NONE },
                    ) {
                        items(availableSources, key = { it.id }) { src ->
                            val selected = src.id == currentSource.id
                            PopupRowItem(
                                label = src.title,
                                subtitle = "${src.provider} · ${src.displayLabel}",
                                selected = selected,
                                onClick = {
                                    activePopup = PlayerPopup.NONE
                                    if (!selected) {
                                        pendingResumeMs = playerState.positionMs
                                        currentSource = src
                                    }
                                },
                            )
                        }
                    }
                    PlayerPopup.SPEED -> PopupListColumn(
                        title = tr("播放倍速", "Playback Speed"),
                        onClose = { activePopup = PlayerPopup.NONE },
                    ) {
                        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                        items(speeds) { s ->
                            PopupRowItem(
                                label = "${s}x",
                                selected = kotlin.math.abs(speed - s) < 0.01f,
                                onClick = {
                                    speed = s
                                    playerState.playbackSpeed = s
                                    settingsStore.update { it.copy(playbackSpeed = s) }
                                    activePopup = PlayerPopup.NONE
                                },
                            )
                        }
                    }
                    PlayerPopup.SKIP -> PopupListColumn(
                        title = tr("跳过片头片尾", "Skip Intro & Outro"),
                        onClose = { activePopup = PlayerPopup.NONE },
                    ) {
                        item(key = "skip_auto_toggle") {
                            PopupRowItem(
                                label = tr("自动跳过片头片尾", "Auto-skip Intro & Outro"),
                                subtitle = if (settings.autoSkipIntro) tr("已开启", "Enabled") else tr("已关闭", "Disabled"),
                                selected = settings.autoSkipIntro,
                                onClick = {
                                    val next = !settings.autoSkipIntro
                                    settingsStore.update { it.copy(autoSkipIntro = next) }
                                    onShowToast(if (next) tr("已开启自动跳过片头片尾", "Auto-skip enabled") else tr("已关闭自动跳过片头片尾", "Auto-skip disabled"))
                                },
                            )
                        }
                        item(key = "skip_set_intro") {
                            val nowLabel = formatTime(playerState.positionMs)
                            val savedLabel = if (skipRange.introSeconds > 0) formatTime(skipRange.introSeconds * 1000L) else tr("未设置", "Not set")
                            PopupRowItem(
                                label = tr("设当前位置为片头", "Set Current Position as Intro"),
                                subtitle = tr("当前 $nowLabel · 已设: $savedLabel", "Now $nowLabel · Saved: $savedLabel"),
                                selected = skipRange.introSeconds > 0,
                                onClick = {
                                    setCurrentPositionAsIntro()
                                    activePopup = PlayerPopup.NONE
                                },
                            )
                        }
                        item(key = "skip_set_outro") {
                            val d = playerState.durationMs
                            val p = playerState.positionMs
                            val remainLabel = if (d > 0L) "-${formatTime((d - p).coerceAtLeast(0L))}" else "--:--"
                            val savedLabel = if (skipRange.outroSeconds > 0) "-${formatTime(skipRange.outroSeconds * 1000L)}" else tr("未设置", "Not set")
                            PopupRowItem(
                                label = tr("设当前位置为片尾", "Set Current Position as Outro"),
                                subtitle = tr("当前距结尾 $remainLabel · 已设: $savedLabel", "Remaining $remainLabel · Saved: $savedLabel"),
                                selected = skipRange.outroSeconds > 0,
                                onClick = {
                                    setCurrentPositionAsOutro()
                                    activePopup = PlayerPopup.NONE
                                },
                            )
                        }
                        if (skipRange.introSeconds > 0 || skipRange.outroSeconds > 0) {
                            item(key = "skip_clear") {
                                PopupRowItem(
                                    label = tr("清除片头片尾位置", "Clear Intro & Outro"),
                                    subtitle = tr("重置当前影片跳过时间点", "Reset skip points for this title"),
                                    selected = false,
                                    onClick = {
                                        skipStore.set(request.item.key, SkipRange(0, 0))
                                        onShowToast(tr("已清除跳过片头片尾设置", "Cleared skip points"))
                                        activePopup = PlayerPopup.NONE
                                    },
                                )
                            }
                        }
                    }
                    PlayerPopup.NONE -> {}
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DesktopSeekBar(
    positionProvider: () -> Long,
    durationMs: Long,
    onDragStart: () -> Unit,
    onDrag: (Long) -> Unit,
    onCommitSeek: (Long) -> Unit,
) {
    var hoverFraction by remember { mutableStateOf<Float?>(null) }
    var barWidthPx by remember { mutableFloatStateOf(1f) }
    val density = LocalDensity.current
    val currentPosMs = positionProvider()
    val currentFraction = if (durationMs > 0L) (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    // Fixed-height root box prevents hover preview / track thickness changes from altering layout height
    // and bouncing the cursor across enter/exit bounds.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .onSizeChanged { size ->
                barWidthPx = size.width.toFloat().coerceAtLeast(1f)
            }
            .handCursor()
            .onPointerEvent(PointerEventType.Move) { ev ->
                val x = ev.changes.firstOrNull()?.position?.x ?: return@onPointerEvent
                hoverFraction = (x / barWidthPx).coerceIn(0f, 1f)
            }
            .onPointerEvent(PointerEventType.Exit) { hoverFraction = null }
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    if (durationMs > 0L) {
                        val frac = (offset.x / barWidthPx).coerceIn(0f, 1f)
                        onCommitSeek((frac * durationMs).toLong())
                    }
                }
            }
            .pointerInput(durationMs) {
                var lastDragMs = positionProvider()
                detectHorizontalDragGestures(
                    onDragStart = {
                        lastDragMs = positionProvider()
                        onDragStart()
                    },
                    onDragEnd = { onCommitSeek(lastDragMs) },
                    onDragCancel = { onCommitSeek(lastDragMs) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val frac = (change.position.x / barWidthPx).coerceIn(0f, 1f)
                        hoverFraction = frac
                        if (durationMs > 0L) {
                            lastDragMs = (frac * durationMs).toLong()
                            onDrag(lastDragMs)
                        }
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        hoverFraction?.let { frac ->
            if (durationMs > 0L) {
                val previewMs = (frac * durationMs).toLong()
                val liftPx = with(density) { 8.dp.roundToPx() }
                // Zero layout size so showing/hiding the preview pill never pushes or shifts the seek bar.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .layout { measurable, _ ->
                            val placeable = measurable.measure(
                                androidx.compose.ui.unit.Constraints(maxWidth = barWidthPx.roundToInt().coerceAtLeast(1)),
                            )
                            val maxX = (barWidthPx.roundToInt() - placeable.width).coerceAtLeast(0)
                            val x = ((frac * barWidthPx) - placeable.width / 2f).roundToInt().coerceIn(0, maxX)
                            val y = -(placeable.height + liftPx)
                            layout(0, 0) {
                                placeable.placeRelative(x, y)
                            }
                        }
                        .clip(DesktopShapes.Badge)
                        .background(DesktopColors.SurfaceElevated)
                        .border(1.dp, DesktopColors.BorderStrong, DesktopShapes.Badge)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(formatTime(previewMs), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        val trackHeight = if (hoverFraction != null) 6.dp else 4.dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .clip(DesktopShapes.Pill)
                .background(Color.White.copy(alpha = 0.25f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(currentFraction)
                    .background(DesktopColors.Accent),
            )
        }

        val halfThumbSlotPx = with(density) { 7.dp.toPx() }
        val maxThumbX = (barWidthPx - halfThumbSlotPx * 2f).roundToInt().coerceAtLeast(0)
        val thumbOffsetPx = (currentFraction * barWidthPx - halfThumbSlotPx)
            .roundToInt()
            .coerceIn(0, maxThumbX)
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffsetPx, 0) }
                .size(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(if (hoverFraction != null) 14.dp else 10.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(2.dp, DesktopColors.Accent, CircleShape),
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun OsdIconButton(
    icon: ImageVector,
    tooltip: String,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg = when {
        primary && hovered -> DesktopColors.AccentHover
        primary -> DesktopColors.Accent
        hovered -> Color.White.copy(alpha = 0.2f)
        else -> Color.White.copy(alpha = 0.08f)
    }
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(bg)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = tooltip, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun OsdTextButton(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg = when {
        active -> DesktopColors.Accent
        hovered -> Color.White.copy(alpha = 0.22f)
        else -> Color.White.copy(alpha = 0.1f)
    }
    Row(
        modifier = Modifier
            .clip(DesktopShapes.Pill)
            .background(bg)
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PopupListColumn(
    title: String,
    onClose: () -> Unit,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, color = DesktopColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                tint = DesktopColors.TextSecondary,
                modifier = Modifier.size(18.dp).handCursor().clickable(onClick = onClose),
            )
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 2.dp),
            content = content,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PopupRowItem(
    label: String,
    subtitle: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DesktopShapes.Chip)
            .background(
                when {
                    selected -> DesktopColors.Accent.copy(alpha = 0.22f)
                    hovered -> DesktopColors.SurfaceHover
                    else -> Color.Transparent
                },
            )
            .handCursor()
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = DesktopColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (selected) {
            Icon(Icons.Rounded.Check, null, tint = DesktopColors.Accent, modifier = Modifier.size(16.dp))
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}

private fun parseSubtitleFile(file: File): List<SubtitleCue> = runCatching {
    val text = file.readText(Charsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n')
    val blocks = text.split(Regex("\n\\s*\n"))
    val timeRegex = Regex("""(\d{1,2}:)?\d{2}:\d{2}[.,]\d{3}\s*-->\s*(\d{1,2}:)?\d{2}:\d{2}[.,]\d{3}""")
    blocks.mapNotNull { block ->
        val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
        val timeIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
        if (timeIdx < 0 || timeIdx >= lines.lastIndex) return@mapNotNull null
        val match = timeRegex.find(lines[timeIdx]) ?: return@mapNotNull null
        val parts = match.value.split("-->")
        val start = parseTimestampMs(parts[0].trim()) ?: return@mapNotNull null
        val end = parseTimestampMs(parts[1].trim()) ?: return@mapNotNull null
        val cueText = lines.drop(timeIdx + 1).joinToString("\n")
            .replace(Regex("<[^>]+>"), "")
            .trim()
        if (cueText.isBlank()) null else SubtitleCue(start, end, cueText)
    }
}.getOrDefault(emptyList())

private fun parseTimestampMs(raw: String): Long? {
    val clean = raw.replace(',', '.')
    val segs = clean.split(':')
    return runCatching {
        when (segs.size) {
            3 -> {
                val h = segs[0].toLong()
                val m = segs[1].toLong()
                val secParts = segs[2].split('.')
                val s = secParts[0].toLong()
                val ms = secParts.getOrElse(1) { "0" }.padEnd(3, '0').take(3).toLong()
                ((h * 3600L) + (m * 60L) + s) * 1000L + ms
            }
            2 -> {
                val m = segs[0].toLong()
                val secParts = segs[1].split('.')
                val s = secParts[0].toLong()
                val ms = secParts.getOrElse(1) { "0" }.padEnd(3, '0').take(3).toLong()
                ((m * 60L) + s) * 1000L + ms
            }
            else -> null
        }
    }.getOrNull()
}

@Composable
private fun DesktopVideoCanvas(
    playerState: DesktopVideoPlayerState,
    videoFit: VideoFit,
    modifier: Modifier = Modifier,
) {
    // Reading currentFrame only inside Canvas onDraw keeps frame updates off Compose's
    // composition/layout phases, eliminating whole-player recompositions at 24-60 fps.
    Canvas(
        modifier = modifier.then(
            if (videoFit == VideoFit.ZOOM) Modifier.clipToBounds() else Modifier,
        ),
    ) {
        val frame = playerState.currentFrame ?: return@Canvas
        val cw = size.width
        val ch = size.height
        val iw = frame.width.toFloat()
        val ih = frame.height.toFloat()
        if (cw <= 0f || ch <= 0f || iw <= 0f || ih <= 0f) return@Canvas

        val (dstW, dstH) = when (videoFit) {
            VideoFit.FIT -> {
                val scale = min(cw / iw, ch / ih)
                (iw * scale) to (ih * scale)
            }
            VideoFit.ZOOM -> {
                val scale = max(cw / iw, ch / ih)
                (iw * scale) to (ih * scale)
            }
            VideoFit.STRETCH -> cw to ch
        }
        val offsetX = ((cw - dstW) / 2f).roundToInt()
        val offsetY = ((ch - dstH) / 2f).roundToInt()
        drawImage(
            image = frame,
            dstOffset = IntOffset(offsetX, offsetY),
            dstSize = IntSize(dstW.roundToInt().coerceAtLeast(1), dstH.roundToInt().coerceAtLeast(1)),
        )
    }
}

@Composable
private fun PlayerTimeLabel(
    positionProvider: () -> Long,
    durationMs: Long,
) {
    Text(
        text = "${formatTime(positionProvider())} / ${formatTime(durationMs)}",
        color = Color.White.copy(alpha = 0.9f),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
    )
}

@Composable
private fun PlayerSubtitleOverlay(
    playerState: DesktopVideoPlayerState,
    subtitleCues: List<SubtitleCue>,
    modifier: Modifier = Modifier,
) {
    val pos = playerState.positionMs
    val text = subtitleCues.firstOrNull { pos in it.startMs..it.endMs }?.text
    if (!text.isNullOrBlank()) {
        Box(
            modifier = modifier
                .clip(DesktopShapes.Chip)
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Text(
                text = text,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PlayerSkipIntroButton(
    playerState: DesktopVideoPlayerState,
    introSeconds: Int,
    modifier: Modifier = Modifier,
) {
    val pos = playerState.positionMs
    if (pos in 2_000L until (introSeconds * 1000L)) {
        Row(
            modifier = modifier
                .clip(DesktopShapes.Control)
                .background(DesktopColors.SurfaceElevated.copy(alpha = 0.94f))
                .border(1.dp, DesktopColors.BorderStrong, DesktopShapes.Control)
                .handCursor()
                .clickable { playerState.seekToMs(introSeconds * 1000L) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Rounded.FastForward, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text(tr("跳过片头", "Skip Intro"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

