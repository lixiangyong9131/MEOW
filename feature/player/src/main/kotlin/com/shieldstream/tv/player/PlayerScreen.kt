package com.shieldstream.tv.player

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.strings.rememberTexts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.border
import androidx.compose.ui.text.style.TextOverflow
import com.shieldstream.tv.model.PlaybackVideoInfo
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.util.Rational
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.PlaybackMediaBadges
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.component.tvClickable
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.LocalAdaptiveLayout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    onSleepTimerFinished: () -> Unit = onBack,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val player by viewModel.player.collectAsStateWithLifecycle()
    val videoInfo by viewModel.videoInfo.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val title by viewModel.title.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val externalSubs by viewModel.externalSubs.collectAsStateWithLifecycle()
    val activeExternal by viewModel.activeExternal.collectAsStateWithLifecycle()
    val subtitleTiming by viewModel.subtitleTiming.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()
    val subtitleAppearance by viewModel.subtitleAppearance.collectAsStateWithLifecycle()
    val playbackSpeed by viewModel.playbackSpeed.collectAsStateWithLifecycle()
    val videoFit by viewModel.videoFit.collectAsStateWithLifecycle()
    val tracksPanelCard by viewModel.tracksPanelCard.collectAsStateWithLifecycle()
    val sleepTimer by viewModel.sleepTimer.collectAsStateWithLifecycle()
    val sleepTimerRemainingMinutes by viewModel.sleepTimerRemainingMinutes.collectAsStateWithLifecycle()
    val thumbnailsEnabled by viewModel.seekThumbnails.collectAsStateWithLifecycle()
    val nextUp by viewModel.nextUp.collectAsStateWithLifecycle()
    val seriesContext by viewModel.seriesContext.collectAsStateWithLifecycle()
    val currentMedia by viewModel.media.collectAsStateWithLifecycle()
    val pickerSeason by viewModel.pickerSeason.collectAsStateWithLifecycle()
    val pickerEpisodes by viewModel.pickerEpisodes.collectAsStateWithLifecycle()
    val pickerLoading by viewModel.pickerLoading.collectAsStateWithLifecycle()
    val episodeProgress by viewModel.episodeProgress.collectAsStateWithLifecycle()
    val hasEpisodes = seriesContext?.item?.type == com.shieldstream.tv.model.MediaType.TV
    val context = LocalContext.current
    val isTv = remember(context) {
        (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    }
    val adaptive = LocalAdaptiveLayout.current
    val showTouchControls = !isTv
    val isPhone = remember(context, isTv) {
        !isTv && context.resources.configuration.smallestScreenWidthDp in 1..599
    }
    val isPortraitPhone = isPhone && adaptive.isPortrait
    val statusTop = if (isPortraitPhone) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else 0.dp
    val navBottom = if (isPortraitPhone) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
    var isInPipMode by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                context.findActivity()?.isInPictureInPictureMode == true,
        )
    }
    val canEnterPip = remember(context, isTv) {
        !isTv &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    DisposableEffect(context, isTv, isPhone) {
        val activity = context.findActivity()
        val compActivity = activity as? ComponentActivity
        val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
            isInPipMode = info.isInPictureInPictureMode
        }
        compActivity?.addOnPictureInPictureModeChangedListener(pipListener)
        val previousOrientation = activity?.requestedOrientation
        if (!isTv && !isPhone && activity != null) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            compActivity?.removeOnPictureInPictureModeChangedListener(pipListener)
            if (!isTv && activity != null) {
                val smallestDp = activity.resources.configuration.smallestScreenWidthDp
                activity.requestedOrientation = previousOrientation ?: if (smallestDp in 1..599) {
                    ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
                activity.window.attributes = activity.window.attributes.apply {
                    screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
                WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    LaunchedEffect(context, isTv, isPhone, adaptive.isPortrait) {
        if (isTv) return@LaunchedEffect
        val activity = context.findActivity() ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (!isPhone || !adaptive.isPortrait) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val activeSourceIndex by viewModel.activeSourceIndex.collectAsStateWithLifecycle()
    val hasNextEpisode by viewModel.hasNextEpisode.collectAsStateWithLifecycle()
    val bottomBarRequester = remember { FocusRequester() }
    var actionRowFocused by remember { mutableStateOf(false) }
    val skipPrompt by viewModel.skipPrompt.collectAsStateWithLifecycle()
    val skipCfg by viewModel.skipConfig.collectAsStateWithLifecycle()
    val texts = rememberTexts()
    LaunchedEffect(Unit) { viewModel.goNext.collect { onBack() } }
    LaunchedEffect(Unit) { viewModel.backToSources.collect { onBack() } }
    LaunchedEffect(Unit) {
        viewModel.sleepTimerFinished.collect {
            delay(1_500)
            onSleepTimerFinished()
        }
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(3_500)
            viewModel.clearNotice()
        }
    }

    LaunchedEffect(Unit) { viewModel.start() }
    LaunchedEffect(isPortraitPhone, hasEpisodes) {
        if (isPortraitPhone && hasEpisodes) {
            viewModel.openEpisodePicker()
        }
    }
    BackHandler(onBack = onBack)

    var tracksOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = tracksOpen) { tracksOpen = false }
    var episodesOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = episodesOpen) { episodesOpen = false }
    var sourcesOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = sourcesOpen) { sourcesOpen = false }
    var skipOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = skipOpen) { skipOpen = false }
    var speedOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = speedOpen) { speedOpen = false }
    var syncOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = syncOpen) { syncOpen = false }
    LaunchedEffect(activeExternal) { if (activeExternal == null) syncOpen = false }

    LaunchedEffect(externalSubs) {
        if (externalSubs is ExternalSubsState.Attached) {
            tracksOpen = false
            viewModel.resetExternalSubtitles()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onStart()
                Lifecycle.Event.ON_STOP -> viewModel.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var interactions by remember { mutableIntStateOf(0) }
    var screenLocked by remember { mutableStateOf(false) }
    var lockedHintVisible by remember { mutableStateOf(false) }
    var holdBoostActive by remember { mutableStateOf(false) }
    var gestureHud by remember { mutableStateOf<Pair<ImageVector, String>?>(null) }
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(900)
            seekFeedback = null
        }
    }
    LaunchedEffect(gestureHud) {
        if (gestureHud != null) {
            delay(900)
            gestureHud = null
        }
    }
    LaunchedEffect(lockedHintVisible, screenLocked) {
        if (lockedHintVisible && screenLocked) {
            delay(3_000)
            lockedHintVisible = false
        }
    }
    BackHandler(enabled = screenLocked) {
        lockedHintVisible = true
    }

    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var resumeAfterScrub by remember { mutableStateOf(false) }
    val scrubbing = scrubMs != null
    val playback = rememberPlaybackState(player, activePolling = (controlsVisible || scrubbing) && !isInPipMode)
    val mediaUri = remember(player, scrubbing) {
        player?.currentMediaItem?.localConfiguration?.uri
            ?.takeUnless { player?.videoFormat?.codecs?.let { c -> c.startsWith("dvhe.05") || c.startsWith("dvh1.05") } == true }
    }
    val pqHdr = remember(player, scrubbing) {
        player?.videoFormat?.let {
            it.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 || it.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
        } ?: false
    }
    val thumbs = rememberSeekThumbnails(mediaUri, pqHdr, active = scrubbing)

    // Bandas negras grabadas dentro de un vídeo 16:9 (remux): el reproductor no las ve, así que se miden en unos
    // fotogramas la primera vez que se pide Ampliar/Estirar con ese archivo y se amplía la superficie de vídeo.
    var videoSize by remember(player) { mutableStateOf(player?.videoSize ?: androidx.media3.common.VideoSize.UNKNOWN) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                videoSize = size
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    val frameIs16x9 = videoSize.width > 0 && videoSize.height > 0 &&
        kotlin.math.abs(videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height - 16f / 9f) < 0.03f
    val itemUri = player?.currentMediaItem?.localConfiguration?.uri
    var letterboxScale by remember(itemUri) { mutableStateOf<Float?>(null) }
    val wantsNoBars = videoFit != com.shieldstream.tv.model.VideoFit.FIT
    LaunchedEffect(itemUri, wantsNoBars, frameIs16x9) {
        val p = player
        if (!wantsNoBars || !frameIs16x9 || letterboxScale != null || itemUri == null || p == null) return@LaunchedEffect
        val format = p.videoFormat
        if (format?.codecs?.let { it.startsWith("dvhe.05") || it.startsWith("dvh1.05") } == true) {
            letterboxScale = 1f
            return@LaunchedEffect
        }
        val duration = androidx.compose.runtime.snapshotFlow { playback.durationMs }.first { it > 0 }
        delay(1_500)
        val pq = format?.let {
            it.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 || it.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
        } ?: false
        letterboxScale = LetterboxDetector.measureScale(context, itemUri, pq, duration)
    }
    val barScale = if (frameIs16x9) letterboxScale ?: 1f else 1f
    LaunchedEffect(player) { scrubMs = null }

    fun showControls() {
        controlsVisible = true
        interactions++
    }

    LaunchedEffect(controlsVisible, interactions, playback.isPlaying) {
        if (controlsVisible && playback.isPlaying) {
            delay(4_000)
            controlsVisible = false
        }
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(tracksOpen, episodesOpen, sourcesOpen, skipOpen, speedOpen) {
        if (!tracksOpen && !episodesOpen && !sourcesOpen && !skipOpen && !speedOpen) runCatching { focusRequester.requestFocus() }
    }

    val skipTarget = (skipPrompt as? SkipPromptUiState.Showing)?.targetMs
    var skipExpired by remember { mutableStateOf(false) }
    LaunchedEffect(skipTarget) {
        skipExpired = false
        if (skipTarget != null) {
            delay(SKIP_VISIBLE_MS)
            skipExpired = true
        }
    }
    val skipVisible = skipPrompt is SkipPromptUiState.Showing && (!skipExpired || controlsVisible) &&
        nextUp !is NextUpUiState.Showing

    fun handleKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        if (event.key == Key.MediaStop) {
            if (event.nativeKeyEvent.repeatCount == 0) onBack()
            return true
        }
        val p = player ?: return false

        fun seekDirectly(stepMs: Long) {
            val duration = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            p.seekTo((p.currentPosition + stepMs).coerceIn(0L, duration))
            seekFeedback = if (stepMs < 0) "« ${-stepMs / 1000} s" else "${stepMs / 1000} s »"
            showControls()
        }

        if (episodesOpen || sourcesOpen || skipOpen || speedOpen) {
            return when (event.key) {
                Key.MediaPlayPause, Key.Spacebar -> {
                    if (p.isPlaying) p.pause() else p.play()
                    true
                }
                Key.MediaPlay -> { p.play(); true }
                Key.MediaPause -> { p.pause(); true }
                else -> false
            }
        }
        if (tracksOpen || syncOpen) {
            return when (event.key) {
                Key.DirectionLeft -> if (syncOpen) {
                    viewModel.adjustSubtitleOffset(-100)
                    true
                } else false
                Key.DirectionRight -> if (syncOpen) {
                    viewModel.adjustSubtitleOffset(100)
                    true
                } else false
                Key.DirectionDown -> if (syncOpen) {
                    viewModel.adjustSubtitleOffset(-1_000)
                    true
                } else false
                Key.DirectionUp -> if (syncOpen) {
                    viewModel.adjustSubtitleOffset(1_000)
                    true
                } else false
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (syncOpen) {
                    viewModel.autoSyncNow()
                    true
                } else false
                Key.MediaPlayPause, Key.Spacebar -> {
                    if (p.isPlaying) p.pause() else p.play()
                    true
                }
                Key.MediaPlay -> { p.play(); true }
                Key.MediaPause -> { p.pause(); true }
                Key.MediaRewind -> { seekDirectly(-seekStepMs(event.nativeKeyEvent.repeatCount)); true }
                Key.MediaFastForward -> { seekDirectly(seekStepMs(event.nativeKeyEvent.repeatCount)); true }
                else -> false
            }
        }
        if (actionRowFocused && controlsVisible) {
            return when (event.key) {
                Key.DirectionUp -> {
                    showControls()
                    runCatching { focusRequester.requestFocus() }
                    true
                }
                Key.MediaPlayPause, Key.Spacebar -> {
                    if (p.isPlaying) p.pause() else p.play()
                    showControls()
                    true
                }
                else -> false
            }
        }
        val okKey = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
        if (okKey && !controlsVisible && nextUp is NextUpUiState.Showing && scrubMs == null && !syncOpen) {
            viewModel.playNextNow()
            return true
        }
        if (okKey && !controlsVisible && skipVisible && scrubMs == null && !syncOpen) {
            viewModel.skipSegment()
            return true
        }
        fun scrub(deltaMs: Long) {
            val duration = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            val from = scrubMs ?: run {
                resumeAfterScrub = p.isPlaying
                p.pause()
                p.currentPosition
            }
            val snapped = Math.round((from + deltaMs).toDouble() / THUMB_SLOT_MS) * THUMB_SLOT_MS
            scrubMs = snapped.coerceIn(0L, duration)
            showControls()
        }
        val target = scrubMs
        if (target != null) {
            when (event.key) {
                // OK / Play: saltar al punto elegido y seguir viendo.
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause, Key.Spacebar, Key.MediaPlay -> {
                    p.seekTo(target)
                    p.play()
                    scrubMs = null
                    showControls()
                    return true
                }
                Key.DirectionUp, Key.DirectionDown, Key.MediaPause -> return true
                else -> Unit
            }
        }
        return when (event.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause, Key.Spacebar -> {
                if (p.isPlaying) p.pause() else p.play()
                showControls()
                true
            }
            Key.MediaPlay -> { p.play(); showControls(); true }
            Key.MediaPause -> { p.pause(); showControls(); true }
            Key.DirectionLeft, Key.MediaRewind -> {
                val step = seekStepMs(event.nativeKeyEvent.repeatCount)
                if (thumbnailsEnabled) {
                    scrub(-step)
                } else {
                    seekDirectly(-step)
                }
                true
            }
            Key.DirectionRight, Key.MediaFastForward -> {
                val step = seekStepMs(event.nativeKeyEvent.repeatCount)
                if (thumbnailsEnabled) {
                    scrub(step)
                } else {
                    seekDirectly(step)
                }
                true
            }
            Key.DirectionDown -> {
                if (controlsVisible) {
                    showControls()
                    runCatching { bottomBarRequester.requestFocus() }
                } else {
                    showControls()
                }
                true
            }
            Key.Menu, Key.Captions -> {
                controlsVisible = false
                tracksOpen = true
                true
            }
            Key.DirectionUp, Key.Info -> {
                if (hasEpisodes && controlsVisible && event.key == Key.DirectionUp) {
                    controlsVisible = false
                    viewModel.openEpisodePicker()
                    episodesOpen = true
                } else {
                    showControls()
                }
                true
            }
            else -> false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onBackKey(enabled = scrubMs != null) {
                scrubMs = null
                if (resumeAfterScrub) player?.play()
                showControls()
            }
            .onBackKey(enabled = tracksOpen) { tracksOpen = false }
            .onBackKey(enabled = episodesOpen) { episodesOpen = false }
            .onBackKey(enabled = sourcesOpen) { sourcesOpen = false }
            .onBackKey(enabled = skipOpen) { skipOpen = false }
            .onBackKey(enabled = speedOpen) { speedOpen = false }
            .onBackKey(enabled = syncOpen) { syncOpen = false }
            .onBackKey(enabled = nextUp is NextUpUiState.Showing && !tracksOpen && !syncOpen && scrubMs == null) {
                viewModel.dismissNextUp()
            }
            .focusRequester(focusRequester)
            .onKeyEvent(::handleKey)
            .focusable(),
    ) {
        val stageInPortraitColumn = isPortraitPhone && !isInPipMode
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Box(
                modifier = if (stageInPortraitColumn) {
                    Modifier
                        .fillMaxWidth()
                        .padding(top = statusTop)
                        .aspectRatio(16f / 9f)
                        .background(Color.Black)
                } else {
                    Modifier.fillMaxSize()
                },
            ) {
        player?.let { exoPlayer ->
            val displayModeRequest = remember(exoPlayer, viewModel.earlyFrameRate) {
                viewModel.earlyFrameRate?.let { rate ->
                    context.findActivity()?.let { activity -> EarlyDisplayModeRequest(activity, rate) }
                }
            }
            LaunchedEffect(displayModeRequest, exoPlayer) {
                displayModeRequest?.applyAndWait()
                viewModel.onEarlyDisplayModeReady(exoPlayer)
            }
            DisposableEffect(displayModeRequest) {
                onDispose { displayModeRequest?.restore() }
            }
            val playerView = remember(exoPlayer) {
                PlayerView(context).apply {
                    useController = false
                    keepScreenOn = true
                    isFocusable = false
                }
            }
            DisposableEffect(playerView, exoPlayer) {
                val matcher = ContentFrameRateMatcher(
                    playerView = playerView,
                    player = exoPlayer,
                    enabled = viewModel.matchContentFrameRate,
                    initialFrameRate = viewModel.earlyFrameRate,
                )
                matcher.attach()
                onDispose { matcher.detach() }
            }
            var lastAppliedFit by remember(playerView) { mutableStateOf<com.shieldstream.tv.model.VideoFit?>(null) }
            var lastAppliedScale by remember(playerView) { mutableStateOf<Float?>(null) }
            var lastAppliedSubAppearance by remember(playerView) { mutableStateOf<com.shieldstream.tv.model.SubtitleAppearance?>(null) }
            var lastAppliedSubVisible by remember(playerView) { mutableStateOf<Boolean?>(null) }
            AndroidView(
                factory = { playerView },
                update = { view ->
                    if (view.player !== exoPlayer) view.player = exoPlayer
                    val fitChanged = lastAppliedFit != videoFit
                    if (fitChanged) {
                        lastAppliedFit = videoFit
                        view.resizeMode = when (videoFit) {
                            com.shieldstream.tv.model.VideoFit.FIT -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                            com.shieldstream.tv.model.VideoFit.ZOOM -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            com.shieldstream.tv.model.VideoFit.STRETCH -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                        }
                    }
                    if (lastAppliedScale != barScale || fitChanged) {
                        lastAppliedScale = barScale
                        view.videoSurfaceView?.let { surface ->
                            val (sx, sy) = when (videoFit) {
                                com.shieldstream.tv.model.VideoFit.FIT -> 1f to 1f
                                com.shieldstream.tv.model.VideoFit.ZOOM -> barScale to barScale
                                com.shieldstream.tv.model.VideoFit.STRETCH -> 1f to barScale
                            }
                            surface.scaleX = sx
                            surface.scaleY = sy
                        }
                    }
                    val evaluating = (externalSubs as? ExternalSubsState.Results)?.evaluating == true
                    val subVisible = activeExternal == null && !evaluating
                    if (lastAppliedSubAppearance != subtitleAppearance) {
                        lastAppliedSubAppearance = subtitleAppearance
                        view.subtitleView?.applySubtitleAppearance(subtitleAppearance)
                    }
                    if (lastAppliedSubVisible != subVisible) {
                        lastAppliedSubVisible = subVisible
                        view.subtitleView?.visibility = if (subVisible) View.VISIBLE else View.GONE
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            activeExternal?.let { ExternalSubtitleOverlay(exoPlayer, it, subtitleTiming, subtitleAppearance) }
        }

        if (state == PlayerUiState.Playing && !isInPipMode) {
            if (!tracksOpen && !episodesOpen && !sourcesOpen && !skipOpen && !speedOpen && !syncOpen) {
                val currentPlayer by rememberUpdatedState(player)
                val currentBaseSpeed by rememberUpdatedState(playbackSpeed)
                val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
                var gestureBrightness by remember { mutableStateOf(-1f) }
                var gestureVolumeFraction by remember { mutableStateOf(-1f) }
                var gestureSeekDeltaMs by remember { mutableStateOf<Long?>(null) }
                var gestureSeekTargetMs by remember { mutableStateOf<Long?>(null) }
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(screenLocked, showTouchControls) {
                            detectTapGestures(
                                onDoubleTap = if (showTouchControls && !screenLocked) {
                                    { tapOffset ->
                                        val p = currentPlayer
                                        if (p != null && size.width > 0) {
                                            val ratio = tapOffset.x / size.width.toFloat()
                                            when {
                                                ratio < 0.32f -> {
                                                    p.seekTo((p.currentPosition - 10_000L).coerceAtLeast(0L))
                                                    seekFeedback = "«« 10 s"
                                                }
                                                ratio > 0.68f -> {
                                                    val dur = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                                                    p.seekTo((p.currentPosition + 10_000L).coerceAtMost(dur))
                                                    seekFeedback = "10 s »»"
                                                }
                                                else -> {
                                                    if (p.isPlaying) p.pause() else p.play()
                                                    showControls()
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    null
                                },
                                onPress = {
                                    if (showTouchControls && !screenLocked) {
                                        val releasedQuickly = withTimeoutOrNull(360L) { tryAwaitRelease() } != null
                                        if (!releasedQuickly && currentPlayer?.isPlaying == true) {
                                            holdBoostActive = true
                                            currentPlayer?.setPlaybackSpeed(2.0f)
                                            try {
                                                tryAwaitRelease()
                                            } finally {
                                                holdBoostActive = false
                                                currentPlayer?.setPlaybackSpeed(currentBaseSpeed)
                                            }
                                        }
                                    }
                                },
                                onTap = {
                                    if (screenLocked) {
                                        lockedHintVisible = !lockedHintVisible
                                    } else if (scrubMs != null) {
                                        scrubMs = null
                                        if (resumeAfterScrub) currentPlayer?.play()
                                        showControls()
                                    } else if (controlsVisible) {
                                        controlsVisible = false
                                    } else {
                                        showControls()
                                    }
                                },
                            )
                        }
                        .then(
                            if (showTouchControls && !screenLocked) {
                                Modifier.pointerInput(Unit) {
                                    var leftSide = true
                                    detectVerticalDragGestures(
                                        onDragStart = { startOffset ->
                                            leftSide = startOffset.x < size.width * 0.5f
                                            if (leftSide) {
                                                val act = context.findActivity()
                                                val winBr = act?.window?.attributes?.screenBrightness ?: -1f
                                                gestureBrightness = if (winBr in 0.01f..1f) {
                                                    winBr
                                                } else {
                                                    runCatching {
                                                        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
                                                    }.getOrDefault(0.5f).coerceIn(0.02f, 1f)
                                                }
                                            } else {
                                                val am = audioManager
                                                if (am != null) {
                                                    val maxV = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                                    val curV = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                                                    gestureVolumeFraction = (curV.toFloat() / maxV).coerceIn(0f, 1f)
                                                }
                                            }
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            if (size.height <= 0) return@detectVerticalDragGestures
                                            change.consume()
                                            val delta = -dragAmount / (size.height * 0.80f)
                                            if (leftSide) {
                                                val next = (gestureBrightness + delta).coerceIn(0.02f, 1f)
                                                gestureBrightness = next
                                                context.findActivity()?.window?.let { win ->
                                                    win.attributes = win.attributes.apply { screenBrightness = next }
                                                }
                                                gestureHud = LineIcons.Sun to texts.get(StringsR.string.player_brightness_value, (next * 100f).roundToInt())
                                            } else {
                                                val am = audioManager ?: return@detectVerticalDragGestures
                                                val maxV = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                                val next = (gestureVolumeFraction + delta).coerceIn(0f, 1f)
                                                gestureVolumeFraction = next
                                                val targetVol = (next * maxV).roundToInt().coerceIn(0, maxV)
                                                am.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                                gestureHud = LineIcons.Volume to texts.get(StringsR.string.player_volume_value, (next * 100f).roundToInt())
                                            }
                                        },
                                    )
                                }
                                    .pointerInput(Unit) {
                                        var startPosMs = 0L
                                        var totalDurationMs = 0L
                                        var dragPx = 0f
                                        detectHorizontalDragGestures(
                                            onDragStart = {
                                                val p = currentPlayer ?: return@detectHorizontalDragGestures
                                                totalDurationMs = p.duration.takeIf { it > 0L } ?: 0L
                                                startPosMs = p.currentPosition.coerceAtLeast(0L)
                                                dragPx = 0f
                                                if (totalDurationMs > 0L) {
                                                    gestureSeekDeltaMs = 0L
                                                    gestureSeekTargetMs = startPosMs
                                                }
                                            },
                                            onHorizontalDrag = { change, dragAmount ->
                                                if (totalDurationMs <= 0L || size.width <= 0) return@detectHorizontalDragGestures
                                                change.consume()
                                                dragPx += dragAmount
                                                val delta = ((dragPx / size.width.toFloat()) * 90_000f).toLong()
                                                val target = (startPosMs + delta).coerceIn(0L, totalDurationMs)
                                                gestureSeekDeltaMs = target - startPosMs
                                                gestureSeekTargetMs = target
                                            },
                                            onDragEnd = {
                                                val target = gestureSeekTargetMs
                                                if (target != null && totalDurationMs > 0L) {
                                                    currentPlayer?.seekTo(target)
                                                }
                                                gestureSeekDeltaMs = null
                                                gestureSeekTargetMs = null
                                            },
                                            onDragCancel = {
                                                gestureSeekDeltaMs = null
                                                gestureSeekTargetMs = null
                                            },
                                        )
                                    }
                            } else {
                                Modifier
                            },
                        ),
                )
                val touchTargetMs = gestureSeekTargetMs
                val touchDeltaMs = gestureSeekDeltaMs
                if (touchTargetMs != null && touchDeltaMs != null) {
                    val deltaSec = touchDeltaMs / 1000L
                    val sign = if (deltaSec >= 0) "+" else ""
                    Text(
                        text = "${formatTime(touchTargetMs)}  (${sign}${deltaSec}s)",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .offset(y = if (stageInPortraitColumn) 46.dp else 64.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .border(1.dp, AppColors.Accent.copy(alpha = 0.7f), RoundedCornerShape(50))
                            .padding(horizontal = 22.dp, vertical = 10.dp),
                    )
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = controlsVisible && !screenLocked && !syncOpen && !episodesOpen && !sourcesOpen && !skipOpen && !speedOpen,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(120)),
            ) {
                val activeSourceLabel = sources.getOrNull(activeSourceIndex)?.let { src ->
                    src.provider?.removePrefix("CMS·")?.ifBlank { null }
                        ?: src.title.substringBefore(" · ").ifBlank { null }
                }
                ControlsOverlay(
                    title = title,
                    videoInfo = videoInfo,
                    playback = playback,
                    scrubMs = scrubMs,
                    thumbs = thumbs,
                    thumbnailsEnabled = thumbnailsEnabled,
                    hasEpisodes = hasEpisodes,
                    hasSources = sources.isNotEmpty(),
                    sourceCount = sources.size,
                    activeSourceIndex = activeSourceIndex,
                    activeSourceLabel = activeSourceLabel,
                    playbackSpeed = playbackSpeed,
                    hasNextEpisode = hasNextEpisode,
                    showTouchControls = showTouchControls,
                    compactMode = adaptive.isPhone,
                    portraitPhone = stageInPortraitColumn,
                    statusTop = if (stageInPortraitColumn) 0.dp else statusTop,
                    navBottom = if (stageInPortraitColumn) 0.dp else navBottom,
                    isFullscreen = !adaptive.isPortrait,
                    canEnterPip = canEnterPip,
                    bottomBarRequester = bottomBarRequester,
                    onActionRowFocusChanged = { actionRowFocused = it },
                    onReturnFocusToPlayer = {
                        showControls()
                        runCatching { focusRequester.requestFocus() }
                    },
                    onBack = onBack,
                    onToggleFullscreen = if (isPhone) {
                        {
                            context.findActivity()?.let { act ->
                                act.requestedOrientation = if (adaptive.isPortrait) {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                } else {
                                    ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                                }
                            }
                            showControls()
                        }
                    } else {
                        null
                    },
                    onLockScreen = {
                        screenLocked = true
                        controlsVisible = false
                        lockedHintVisible = true
                    },
                    onEnterPip = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            controlsVisible = false
                            runCatching {
                                context.findActivity()?.enterPictureInPictureMode(
                                    PictureInPictureParams.Builder()
                                        .setAspectRatio(Rational(16, 9))
                                        .build(),
                                )
                            }
                        }
                    },
                    onTogglePlayPause = {
                        player?.let { p -> if (p.isPlaying) p.pause() else p.play() }
                        showControls()
                    },
                    onSeekTo = { targetMs ->
                        player?.let { p ->
                            val duration = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                            p.seekTo(targetMs.coerceIn(0L, duration))
                        }
                        showControls()
                    },
                    onOpenEpisodes = {
                        controlsVisible = false
                        viewModel.openEpisodePicker()
                        episodesOpen = true
                    },
                    onOpenSources = {
                        controlsVisible = false
                        sourcesOpen = true
                    },
                    onNextSource = {
                        viewModel.switchToNextSource()
                        showControls()
                    },
                    onOpenSkip = {
                        controlsVisible = false
                        skipOpen = true
                    },
                    onOpenTracks = {
                        controlsVisible = false
                        tracksOpen = true
                    },
                    onOpenSpeed = {
                        controlsVisible = false
                        speedOpen = true
                    },
                    onPlayNext = {
                        controlsVisible = false
                        viewModel.playNextNow()
                    },
                    onInteraction = { showControls() },
                )
            }
            if (screenLocked && lockedHintVisible) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 28.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                        .clickable(interactionSource = null, indication = null) {
                            screenLocked = false
                            lockedHintVisible = false
                            showControls()
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Icon(AppIcons.Lock, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = localizedStringResource(StringsR.string.player_screen_locked),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }
            if (holdBoostActive) {
                Text(
                    text = localizedStringResource(StringsR.string.player_hold_2x),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 28.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(1.dp, AppColors.Accent.copy(alpha = 0.7f), RoundedCornerShape(50))
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
            gestureHud?.let { (hudIcon, hudText) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 36.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    Icon(hudIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = hudText,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }
            seekFeedback?.let {
                Text(
                    text = it,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(50))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                )
            }
        }

        if (syncOpen && state == PlayerUiState.Playing) {
            SubtitleSyncBar(timing = subtitleTiming, status = syncStatus, modifier = Modifier.align(Alignment.TopCenter))
        }

        if (state == PlayerUiState.Playing && !syncOpen) {
            notice?.let {
                Text(
                    text = it,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (stageInPortraitColumn) 16.dp else 40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }

        val pillBottom by animateDpAsState(
            if (stageInPortraitColumn) {
                if (controlsVisible) 52.dp else 12.dp
            } else {
                (if (controlsVisible) 150.dp else 48.dp) + navBottom
            },
            label = "pillBottom",
        )
        val pillEnd = if (adaptive.isPhone) 14.dp else 48.dp
        val pillModifier = Modifier.align(Alignment.BottomEnd).padding(end = pillEnd, bottom = pillBottom)
        if (state == PlayerUiState.Playing && !isInPipMode && !screenLocked && !tracksOpen && !episodesOpen && !sourcesOpen && !skipOpen && !speedOpen) {
            (nextUp as? NextUpUiState.Showing)?.let { next ->
                val target = if (next.secondsLeft <= NEXT_FILL_SECONDS) 1f - next.secondsLeft / NEXT_FILL_SECONDS.toFloat() else 0f
                val fill by animateFloatAsState(target, animationSpec = tween(500, easing = LinearEasing), label = "nextFill")
                PlayerPill(
                    text = localizedStringResource(StringsR.string.player_next_episode),
                    icon = AppIcons.SkipNext,
                    fill = fill,
                    showOkBadge = isTv && !controlsVisible,
                    modifier = pillModifier,
                    onClick = { viewModel.playNextNow() },
                )
            }
            if (skipVisible) {
                (skipPrompt as? SkipPromptUiState.Showing)?.let { skip ->
                    PlayerPill(
                        text = skip.label,
                        icon = AppIcons.FastForward,
                        fill = null,
                        showOkBadge = isTv && !controlsVisible,
                        modifier = pillModifier,
                        onClick = { viewModel.skipSegment() },
                    )
                }
            }
        }

        if (!isInPipMode) {
            when (val s = state) {
                is PlayerUiState.Resolving -> StatusOverlay(
                    title = title,
                    message = s.message,
                    loading = true,
                    compact = stageInPortraitColumn,
                    onBack = if (showTouchControls) onBack else null,
                )
                is PlayerUiState.Error -> StatusOverlay(
                    title = title,
                    message = s.message,
                    loading = false,
                    compact = stageInPortraitColumn,
                    onBack = if (showTouchControls) onBack else null,
                )
                PlayerUiState.Playing -> Unit
            }
        }
            }
            if (stageInPortraitColumn) {
                PortraitPlayerCompanionPanel(
                    title = title,
                    videoInfo = videoInfo,
                    seriesContext = seriesContext,
                    currentMedia = currentMedia,
                    pickerSeason = pickerSeason,
                    pickerEpisodes = pickerEpisodes,
                    pickerLoading = pickerLoading,
                    episodeProgress = episodeProgress,
                    sources = sources,
                    activeSourceIndex = activeSourceIndex,
                    playbackSpeed = playbackSpeed,
                    hasEpisodes = hasEpisodes,
                    hasNextEpisode = hasNextEpisode,
                    navBottom = navBottom,
                    onEnterFullscreen = {
                        context.findActivity()?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        showControls()
                    },
                    onSelectSeason = viewModel::selectPickerSeason,
                    onSelectEpisode = { ep -> viewModel.switchToEpisode(ep.season, ep.number) },
                    onSelectSource = viewModel::selectSource,
                    onNextSource = viewModel::switchToNextSource,
                    onSelectSpeed = viewModel::setPlaybackSpeed,
                    onOpenTracks = { tracksOpen = true },
                    onOpenSkip = { skipOpen = true },
                    onPlayNext = { viewModel.playNextNow() },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }

        if (tracksOpen && state == PlayerUiState.Playing) {
            player?.let {
                TracksPanel(
                    player = it,
                    external = externalSubs,
                    onSearchExternal = { lang -> viewModel.searchExternalSubtitles(lang) },
                    onPickExternal = { sub -> viewModel.downloadExternalSubtitle(sub) },
                    onCloseExternal = { viewModel.resetExternalSubtitles() },
                    externalLabel = activeExternal?.label,
                    syncDetail = syncStatus.describe(texts).ifBlank { subtitleTiming.describe(texts) },
                    appearance = subtitleAppearance,
                    onAppearanceChange = viewModel::setSubtitleAppearance,
                    onExternalOff = { viewModel.disableExternalSubtitle() },
                    onManualSubtitleSelection = viewModel::onManualSubtitleSelection,
                    onOpenSync = {
                        tracksOpen = false
                        syncOpen = true
                    },
                    playbackSpeed = playbackSpeed,
                    videoFit = videoFit,
                    onCycleVideoFit = viewModel::cycleVideoFit,
                    cardStyle = tracksPanelCard,
                    onCycleSpeed = viewModel::cyclePlaybackSpeed,
                    onSetIntroPoint = { sec ->
                        viewModel.setIntroPoint(sec)
                        tracksOpen = false
                    },
                    onSetOutroPoint = { sec ->
                        viewModel.setOutroPoint(sec)
                        tracksOpen = false
                    },
                    skipEnabled = skipCfg.enabled,
                    introSec = skipCfg.introSec,
                    outroSec = skipCfg.outroSec,
                    onToggleSkip = { viewModel.toggleSkip() },
                    sleepTimer = sleepTimer,
                    sleepTimerRemainingMinutes = sleepTimerRemainingMinutes,
                    onCycleSleepTimer = viewModel::cycleSleepTimer,
                    onAudioSelected = viewModel::rememberAudioLanguage,
                    onSubtitleSelected = viewModel::rememberSubtitleLanguage,
                    onSubtitlesOff = viewModel::rememberSubtitlesOff,
                    hasEpisodes = hasEpisodes,
                    onOpenEpisodes = {
                        tracksOpen = false
                        viewModel.openEpisodePicker()
                        episodesOpen = true
                    },
                    showCloseButton = showTouchControls,
                    onDismiss = { tracksOpen = false },
                )
            }
        }

        if (sourcesOpen && state == PlayerUiState.Playing && sources.isNotEmpty()) {
            val sourceOptions = remember(sources, activeSourceIndex) {
                sources.mapIndexed { idx, src ->
                    val label = src.provider?.removePrefix("CMS·")?.ifBlank { null }
                        ?: src.title.substringBefore(" · ").ifBlank { src.title }
                    val detail = src.title.substringAfter(" · ", "").ifBlank { src.quality.label }
                    TrackOption(
                        key = "src_${src.id}_$idx",
                        title = label,
                        detail = detail,
                        selected = idx == activeSourceIndex,
                        onSelect = {
                            sourcesOpen = false
                            viewModel.selectSource(idx)
                        },
                    )
                }
            }
            SingleColumnSheet(
                title = localizedStringResource(StringsR.string.details_sources),
                options = sourceOptions,
                initialFocusIndex = activeSourceIndex,
                showCloseButton = showTouchControls,
                onDismiss = { sourcesOpen = false },
            )
        }

        if (skipOpen && state == PlayerUiState.Playing) {
            player?.let { p ->
                val skipOptions = remember(skipCfg.enabled, skipCfg.introSec, skipCfg.outroSec) {
                    listOf(
                        TrackOption(
                            key = "s_toggle",
                            title = texts.get(StringsR.string.details_skip_enable),
                            detail = if (skipCfg.enabled) "ON" else "OFF",
                            selected = skipCfg.enabled,
                            onSelect = { viewModel.toggleSkip() },
                        ),
                        TrackOption(
                            key = "s_intro",
                            title = texts.get(StringsR.string.player_skip_intro_short),
                            detail = if (skipCfg.introSec > 0) "%d:%02d".format(java.util.Locale.US, skipCfg.introSec / 60, skipCfg.introSec % 60) else "",
                            selected = skipCfg.introSec > 0,
                            onSelect = {
                                viewModel.setIntroPoint((p.currentPosition / 1000).toInt())
                                skipOpen = false
                            },
                        ),
                        TrackOption(
                            key = "s_outro",
                            title = texts.get(StringsR.string.player_skip_outro_short),
                            detail = if (skipCfg.outroSec > 0) "-%d:%02d".format(java.util.Locale.US, skipCfg.outroSec / 60, skipCfg.outroSec % 60) else "",
                            selected = skipCfg.outroSec > 0,
                            onSelect = {
                                val remain = ((p.duration - p.currentPosition) / 1000).toInt().coerceAtLeast(0)
                                viewModel.setOutroPoint(remain)
                                skipOpen = false
                            },
                        ),
                    )
                }
                SingleColumnSheet(
                    title = localizedStringResource(StringsR.string.player_skip_intro_short) + "/" +
                        localizedStringResource(StringsR.string.player_skip_outro_short),
                    options = skipOptions,
                    initialFocusIndex = 0,
                    showCloseButton = showTouchControls,
                    onDismiss = { skipOpen = false },
                )
            }
        }

        if (speedOpen && state == PlayerUiState.Playing) {
            val speedValues = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
            val speedOptions = remember(playbackSpeed) {
                speedValues.map { sp ->
                    val label = if (sp == 1f) {
                        if (com.shieldstream.tv.model.Lang.current == com.shieldstream.tv.model.AppLanguage.ES) "1x (Normal)" else "1x (正常)"
                    } else {
                        "${sp.toString().removeSuffix(".0")}x"
                    }
                    TrackOption(
                        key = "spd_$sp",
                        title = label,
                        detail = "",
                        selected = kotlin.math.abs(playbackSpeed - sp) < 0.01f,
                        onSelect = {
                            speedOpen = false
                            viewModel.setPlaybackSpeed(sp)
                        },
                    )
                }
            }
            val currentIdx = speedValues.indexOfFirst { kotlin.math.abs(playbackSpeed - it) < 0.01f }.coerceAtLeast(0)
            SingleColumnSheet(
                title = localizedStringResource(StringsR.string.player_speed),
                options = speedOptions,
                initialFocusIndex = currentIdx,
                showCloseButton = showTouchControls,
                onDismiss = { speedOpen = false },
            )
        }

        if (episodesOpen && state == PlayerUiState.Playing) {
            seriesContext?.let { ctx ->
                EpisodePickerOverlay(
                    context = ctx,
                    currentMedia = currentMedia,
                    selectedSeason = pickerSeason,
                    episodes = pickerEpisodes,
                    loading = pickerLoading,
                    progressMap = episodeProgress,
                    showCloseButton = showTouchControls,
                    onSelectSeason = viewModel::selectPickerSeason,
                    onSelectEpisode = { ep ->
                        episodesOpen = false
                        viewModel.switchToEpisode(ep.season, ep.number)
                    },
                    onDismiss = { episodesOpen = false },
                )
            }
        }
    }
}

private const val NEXT_FILL_SECONDS = 10
private const val SKIP_VISIBLE_MS = 10_000L

@Composable
private fun PlayerPill(
    text: String,
    icon: ImageVector,
    fill: Float?,
    showOkBadge: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val isSkipButton = fill == null
    val shape = RoundedCornerShape(if (isSkipButton) 6.dp else 50.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(shape)
            .background(if (isSkipButton) Color.White.copy(alpha = 0.95f) else Color.Black.copy(alpha = 0.62f))
            .drawBehind {
                if (fill != null && fill > 0f) drawRect(Color.White.copy(alpha = 0.28f), size = size.copy(width = size.width * fill))
            }
            .then(if (isSkipButton) Modifier else Modifier.border(1.5.dp, Color.White.copy(alpha = 0.9f), shape))
            .then(
                if (onClick != null) {
                    Modifier
                        .focusProperties { canFocus = false }
                        .clickable(interactionSource = null, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(
                start = if (isSkipButton) 18.dp else 14.dp,
                end = if (isSkipButton) 18.dp else 18.dp,
                top = if (isSkipButton) 9.dp else 8.dp,
                bottom = if (isSkipButton) 9.dp else 8.dp,
            ),
    ) {
        if (!isSkipButton) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        if (showOkBadge) {
            Text(
                text = "OK",
                color = if (isSkipButton) Color.White else Color.Black,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                modifier = Modifier
                    .background(
                        if (isSkipButton) Color.Black.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.92f),
                        RoundedCornerShape(4.dp),
                    )
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            color = if (isSkipButton) Color.Black else Color.White,
            style = if (isSkipButton) {
                MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            } else {
                MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            },
        )
    }
}

private fun seekStepMs(repeatCount: Int): Long = when {
    repeatCount > 20 -> 60_000L
    repeatCount > 5 -> 30_000L
    else -> 10_000L
}

@Stable
private class PlaybackState {
    var isPlaying by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var bufferedMs by mutableLongStateOf(0L)
}

@Composable
private fun rememberPlaybackState(player: ExoPlayer?, activePolling: Boolean = true): PlaybackState {
    val state = remember { PlaybackState() }
    fun syncFromPlayer(p: ExoPlayer?) {
        p ?: return
        state.isPlaying = p.isPlaying
        state.positionMs = p.currentPosition
        state.durationMs = p.duration.coerceAtLeast(0L)
        state.bufferedMs = p.bufferedPosition
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                state.isPlaying = isPlaying
                syncFromPlayer(player)
            }
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                syncFromPlayer(player)
            }
        }
        player?.addListener(listener)
        syncFromPlayer(player)
        onDispose { player?.removeListener(listener) }
    }
    // Only poll timeline ticks when the timeline UI is actually visible: zero background UI wakeups during playback!
    LaunchedEffect(player, activePolling) {
        if (!activePolling || player == null) return@LaunchedEffect
        while (true) {
            syncFromPlayer(player)
            delay(250)
        }
    }
    return state
}

@Composable
private fun ControlsOverlay(
    title: String,
    videoInfo: PlaybackVideoInfo?,
    playback: PlaybackState,
    scrubMs: Long?,
    thumbs: SeekThumbnails?,
    @Suppress("UNUSED_PARAMETER") thumbnailsEnabled: Boolean,
    hasEpisodes: Boolean = false,
    hasSources: Boolean = false,
    sourceCount: Int = 0,
    activeSourceIndex: Int = 0,
    activeSourceLabel: String? = null,
    playbackSpeed: Float = 1f,
    hasNextEpisode: Boolean = false,
    showTouchControls: Boolean = true,
    compactMode: Boolean = false,
    portraitPhone: Boolean = false,
    statusTop: androidx.compose.ui.unit.Dp = 0.dp,
    navBottom: androidx.compose.ui.unit.Dp = 0.dp,
    isFullscreen: Boolean = true,
    canEnterPip: Boolean = false,
    bottomBarRequester: FocusRequester = remember { FocusRequester() },
    onActionRowFocusChanged: (Boolean) -> Unit = {},
    onReturnFocusToPlayer: () -> Unit = {},
    onBack: () -> Unit = {},
    onToggleFullscreen: (() -> Unit)? = null,
    onLockScreen: () -> Unit = {},
    onEnterPip: () -> Unit = {},
    onTogglePlayPause: () -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onOpenEpisodes: () -> Unit = {},
    onOpenSources: () -> Unit = {},
    onNextSource: () -> Unit = {},
    onOpenSkip: () -> Unit = {},
    onOpenTracks: () -> Unit = {},
    onOpenSpeed: () -> Unit = {},
    onPlayNext: () -> Unit = {},
    onInteraction: () -> Unit = {},
) {
    var dragMs by remember { mutableStateOf<Long?>(null) }
    val horizontalInset = when {
        portraitPhone -> 16.dp
        compactMode -> 24.dp
        showTouchControls -> 36.dp
        else -> 48.dp
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (portraitPhone) 68.dp else (if (compactMode) 110.dp else 150.dp) + statusTop)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent))),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(
                    start = horizontalInset,
                    top = (if (portraitPhone) 10.dp else if (compactMode) 16.dp else if (showTouchControls) 24.dp else 28.dp) + statusTop,
                    end = horizontalInset,
                ),
        ) {
            if (showTouchControls) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (portraitPhone) 34.dp else 40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .focusProperties { canFocus = false }
                        .clickable(interactionSource = null, indication = null, onClick = onBack),
                ) {
                    Icon(
                        imageVector = LineIcons.Close,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(if (portraitPhone) 17.dp else 20.dp),
                    )
                }
                Spacer(Modifier.width(if (portraitPhone) 10.dp else 14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    style = (if (compactMode) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                        .copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!portraitPhone) {
                    videoInfo?.let {
                        Spacer(Modifier.height(if (compactMode) 4.dp else 8.dp))
                        PlaybackMediaBadges(it)
                    }
                    if (sourceCount > 0 && !activeSourceLabel.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = localizedStringResource(
                                StringsR.string.player_source_badge,
                                activeSourceIndex + 1,
                                sourceCount,
                                activeSourceLabel,
                            ),
                            color = Color.White.copy(alpha = 0.72f),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (showTouchControls) {
                Spacer(Modifier.width(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (canEnterPip) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                                .focusProperties { canFocus = false }
                                .clickable(interactionSource = null, indication = null, onClick = onEnterPip),
                        ) {
                            Icon(
                                imageVector = AppIcons.Pip,
                                contentDescription = localizedStringResource(StringsR.string.player_pip),
                                tint = Color.White,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .focusProperties { canFocus = false }
                            .clickable(interactionSource = null, indication = null, onClick = onLockScreen),
                    ) {
                        Icon(
                            imageVector = AppIcons.Unlock,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }

        if (showTouchControls && scrubMs == null && dragMs == null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compactMode) 28.dp else 36.dp),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (compactMode) 46.dp else 52.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .focusProperties { canFocus = false }
                        .clickable(interactionSource = null, indication = null) {
                            onSeekTo((playback.positionMs - 10_000L).coerceAtLeast(0L))
                        },
                ) {
                    Text(
                        text = "-10s",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (compactMode) 62.dp else 72.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(1.5.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                        .focusProperties { canFocus = false }
                        .clickable(interactionSource = null, indication = null, onClick = onTogglePlayPause),
                ) {
                    Icon(
                        imageVector = if (playback.isPlaying) AppIcons.Pause else AppIcons.Play,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(if (compactMode) 28.dp else 34.dp),
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (compactMode) 46.dp else 52.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .focusProperties { canFocus = false }
                        .clickable(interactionSource = null, indication = null) {
                            onSeekTo(playback.positionMs + 10_000L)
                        },
                ) {
                    Text(
                        text = "+10s",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                .padding(
                    start = horizontalInset,
                    end = horizontalInset,
                    top = if (portraitPhone) 14.dp else if (compactMode) 36.dp else 60.dp,
                    bottom = (if (portraitPhone) 6.dp else if (compactMode) 16.dp else 28.dp) + navBottom,
                ),
        ) {
            if (!showTouchControls && !playback.isPlaying && scrubMs == null && dragMs == null) {
                val isPreparing = playback.durationMs <= 0L
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(bottom = 14.dp),
                ) {
                    if (isPreparing) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = if (com.shieldstream.tv.model.Lang.current == com.shieldstream.tv.model.AppLanguage.ES) {
                                "Preparando reproducción…"
                            } else {
                                "准备播放…"
                            },
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f)),
                        ) {
                            Icon(
                                imageVector = AppIcons.Play,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = if (com.shieldstream.tv.model.Lang.current == com.shieldstream.tv.model.AppLanguage.ES) {
                                "Pulsa OK para reproducir / pausar"
                            } else {
                                "按 OK 键播放 / 暂停"
                            },
                            color = Color.White.copy(alpha = 0.78f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            PlayerTimelineSection(
                playback = playback,
                scrubMs = scrubMs,
                dragMs = dragMs,
                thumbs = thumbs,
                isFullscreen = isFullscreen,
                onToggleFullscreen = onToggleFullscreen,
                onDragPosition = { dragMs = it },
                onSeekTo = onSeekTo,
                onInteraction = onInteraction,
            )
            if (scrubMs == null && !portraitPhone) {
                Spacer(Modifier.height(if (compactMode) 8.dp else 14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (showTouchControls) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                        .onFocusChanged { onActionRowFocusChanged(it.hasFocus) },
                ) {
                    var firstAssigned = false
                    fun firstMod(): Modifier = if (!firstAssigned) {
                        firstAssigned = true
                        Modifier.focusRequester(bottomBarRequester)
                    } else {
                        Modifier
                    }
                    if (hasNextEpisode) {
                        NetflixActionPill(
                            text = localizedStringResource(StringsR.string.player_next_episode),
                            icon = NetflixNextIcon,
                            onClick = onPlayNext,
                            onFocused = onInteraction,
                            onReturnUp = onReturnFocusToPlayer,
                            modifier = firstMod(),
                        )
                    }
                    if (hasEpisodes) {
                        NetflixActionPill(
                            text = localizedStringResource(StringsR.string.player_episodes),
                            icon = NetflixEpisodesIcon,
                            onClick = onOpenEpisodes,
                            onFocused = onInteraction,
                            onReturnUp = onReturnFocusToPlayer,
                            modifier = firstMod(),
                        )
                    }
                    if (hasSources) {
                        val sourceText = if (!activeSourceLabel.isNullOrBlank()) {
                            "${localizedStringResource(StringsR.string.details_sources)} ($activeSourceLabel)"
                        } else {
                            localizedStringResource(StringsR.string.details_sources)
                        }
                        NetflixActionPill(
                            text = sourceText,
                            icon = NetflixSourcesIcon,
                            onClick = onOpenSources,
                            onFocused = onInteraction,
                            onReturnUp = onReturnFocusToPlayer,
                            modifier = firstMod(),
                        )
                    }
                    if (sourceCount > 1) {
                        NetflixActionPill(
                            text = localizedStringResource(StringsR.string.player_next_source),
                            icon = NetflixNextIcon,
                            onClick = onNextSource,
                            onFocused = onInteraction,
                            onReturnUp = onReturnFocusToPlayer,
                            modifier = firstMod(),
                        )
                    }
                    NetflixActionPill(
                        text = localizedStringResource(StringsR.string.player_skip_intro_short) + "/" +
                            localizedStringResource(StringsR.string.player_skip_outro_short),
                        icon = NetflixSkipIcon,
                        onClick = onOpenSkip,
                        onFocused = onInteraction,
                        onReturnUp = onReturnFocusToPlayer,
                        modifier = firstMod(),
                    )
                    NetflixActionPill(
                        text = localizedStringResource(StringsR.string.player_audio) + "/" +
                            localizedStringResource(StringsR.string.player_subtitles),
                        icon = NetflixSubsIcon,
                        onClick = onOpenTracks,
                        onFocused = onInteraction,
                        onReturnUp = onReturnFocusToPlayer,
                        modifier = firstMod(),
                    )
                    val speedText = if (playbackSpeed == 1f) {
                        "${localizedStringResource(StringsR.string.player_speed)} (1x)"
                    } else {
                        "${localizedStringResource(StringsR.string.player_speed)} (${playbackSpeed.toString().removeSuffix(".0")}x)"
                    }
                    NetflixActionPill(
                        text = speedText,
                        icon = NetflixSpeedIcon,
                        onClick = onOpenSpeed,
                        onFocused = onInteraction,
                        onReturnUp = onReturnFocusToPlayer,
                        modifier = firstMod(),
                    )
                }
            }
        }
    }
}

@Composable
private fun NetflixActionPill(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    onReturnUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(shape)
            .background(if (focused) Color.White else Color.Transparent)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                    onReturnUp()
                    true
                } else {
                    false
                }
            }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (focused) Color.Black else Color.White.copy(alpha = 0.88f),
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            color = if (focused) Color.Black else Color.White.copy(alpha = 0.92f),
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

private fun netflixStrokeIcon(
    name: String,
    build: ImageVector.Builder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply(build).build()

private val NetflixNextIcon: ImageVector by lazy {
    netflixStrokeIcon("NetflixNext") {
        path(fill = SolidColor(Color.White)) {
            moveTo(5f, 4f)
            lineTo(15f, 12f)
            lineTo(5f, 20f)
            close()
        }
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
        ) {
            moveTo(19f, 5f)
            lineTo(19f, 19f)
        }
    }
}

private val NetflixEpisodesIcon: ImageVector by lazy {
    netflixStrokeIcon("NetflixEpisodes") {
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.75f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(5f, 7f)
            lineTo(15f, 7f)
            quadTo(17f, 7f, 17f, 9f)
            lineTo(17f, 17f)
            quadTo(17f, 19f, 15f, 19f)
            lineTo(5f, 19f)
            quadTo(3f, 19f, 3f, 17f)
            lineTo(3f, 9f)
            quadTo(3f, 7f, 5f, 7f)
            close()
            moveTo(7f, 4f)
            lineTo(19f, 4f)
            quadTo(21f, 4f, 21f, 6f)
            lineTo(21f, 16f)
        }
    }
}

private val NetflixSourcesIcon: ImageVector by lazy {
    netflixStrokeIcon("NetflixSources") {
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.75f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(5f, 6f)
            curveTo(5f, 4.45f, 8.13f, 3.2f, 12f, 3.2f)
            curveTo(15.87f, 3.2f, 19f, 4.45f, 19f, 6f)
            curveTo(19f, 7.55f, 15.87f, 8.8f, 12f, 8.8f)
            curveTo(8.13f, 8.8f, 5f, 7.55f, 5f, 6f)
            close()
            moveTo(5f, 6f)
            lineTo(5f, 18f)
            curveTo(5f, 19.55f, 8.13f, 20.8f, 12f, 20.8f)
            curveTo(15.87f, 20.8f, 19f, 19.55f, 19f, 18f)
            lineTo(19f, 6f)
            moveTo(5f, 12f)
            curveTo(5f, 13.55f, 8.13f, 14.8f, 12f, 14.8f)
            curveTo(15.87f, 14.8f, 19f, 13.55f, 19f, 12f)
        }
    }
}

private val NetflixSkipIcon: ImageVector by lazy {
    netflixStrokeIcon("NetflixSkip") {
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.75f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(4f, 7f)
            lineTo(14f, 7f)
            arcTo(4f, 4f, 0f, isMoreThanHalf = false, isPositiveArc = true, 14f, 15f)
            lineTo(9f, 15f)
            moveTo(12f, 12f)
            lineTo(9f, 15f)
            lineTo(12f, 18f)
            moveTo(20f, 6f)
            lineTo(20f, 18f)
        }
    }
}

private val NetflixSubsIcon: ImageVector by lazy {
    netflixStrokeIcon("NetflixSubs") {
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.75f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(5f, 3f)
            lineTo(19f, 3f)
            quadTo(21f, 3f, 21f, 5f)
            lineTo(21f, 15f)
            quadTo(21f, 17f, 19f, 17f)
            lineTo(8f, 17f)
            lineTo(3f, 21f)
            lineTo(3f, 5f)
            quadTo(3f, 3f, 5f, 3f)
            close()
            moveTo(8f, 9f)
            lineTo(16f, 9f)
            moveTo(8f, 13f)
            lineTo(13f, 13f)
        }
    }
}

private val NetflixSpeedIcon: ImageVector by lazy {
    netflixStrokeIcon("NetflixSpeed") {
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.75f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(12f, 14f)
            lineTo(16f, 10f)
            moveTo(3.34f, 17f)
            arcTo(10f, 10f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20.66f, 17f)
        }
    }
}

/**
 * Isolates frequent [PlaybackState.positionMs] / [PlaybackState.bufferedMs] state reads into a
 * dedicated leaf scope so [ControlsOverlay] (title, badges, center buttons, bottom pills) does not
 * recompose on every 250ms timeline tick.
 */
@Composable
private fun PlayerTimelineSection(
    playback: PlaybackState,
    scrubMs: Long?,
    dragMs: Long?,
    thumbs: SeekThumbnails?,
    isFullscreen: Boolean = true,
    onToggleFullscreen: (() -> Unit)? = null,
    onDragPosition: (Long?) -> Unit,
    onSeekTo: (Long) -> Unit,
    onInteraction: () -> Unit,
) {
    val shownMs = dragMs ?: scrubMs ?: playback.positionMs
    if (scrubMs != null) {
        SeekThumbnailStrip(thumbs = thumbs, targetMs = scrubMs, durationMs = playback.durationMs)
        Spacer(Modifier.height(18.dp))
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (scrubMs != null || dragMs != null) {
            Text(
                text = formatTime(shownMs),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.width(16.dp))
        }
        Box(Modifier.weight(1f)) {
            SeekBar(
                playback = playback,
                positionMs = shownMs,
                activeScrub = scrubMs != null || dragMs != null,
                onDragPosition = onDragPosition,
                onSeekTo = onSeekTo,
                onInteraction = onInteraction,
            )
        }
        if (playback.durationMs > 0) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = "-" + formatTime((playback.durationMs - shownMs).coerceAtLeast(0L)),
                color = Color.White.copy(alpha = 0.90f),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (onToggleFullscreen != null) {
            Spacer(Modifier.width(10.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .focusProperties { canFocus = false }
                    .clickable(interactionSource = null, indication = null, onClick = onToggleFullscreen),
            ) {
                Icon(
                    imageVector = if (isFullscreen) AppIcons.FullscreenExit else AppIcons.Fullscreen,
                    contentDescription = localizedStringResource(
                        if (isFullscreen) StringsR.string.player_exit_fullscreen else StringsR.string.player_fullscreen,
                    ),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Fraction of [durationMs] covered by [ms], or null while the duration is unknown (0 or less).
 * Without this guard an unknown duration made any position render as a full bar.
 */
internal fun seekFraction(ms: Long, durationMs: Long): Float? =
    if (durationMs > 0) (ms.toFloat() / durationMs).coerceIn(0f, 1f) else null

@Composable
private fun SeekBar(
    playback: PlaybackState,
    positionMs: Long,
    activeScrub: Boolean = false,
    onDragPosition: (Long?) -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onInteraction: () -> Unit = {},
) {
    val played = seekFraction(positionMs, playback.durationMs)
    val buffered = seekFraction(playback.bufferedMs, playback.durationMs)
    val currentDuration by rememberUpdatedState(playback.durationMs)
    val currentOnDragPosition by rememberUpdatedState(onDragPosition)
    val currentOnSeekTo by rememberUpdatedState(onSeekTo)
    val currentOnInteraction by rememberUpdatedState(onInteraction)
    var lastDraggedMs by remember { mutableStateOf<Long?>(null) }
    val barHeight by animateDpAsState(if (activeScrub || lastDraggedMs != null) 7.dp else 4.dp, tween(120), label = "seekBarHeight")
    val thumbSize by animateDpAsState(if (activeScrub || lastDraggedMs != null) 20.dp else 14.dp, tween(120), label = "seekThumbSize")
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val duration = currentDuration
                    if (duration > 0 && size.width > 0) {
                        val fraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        currentOnSeekTo((duration * fraction).toLong())
                        currentOnInteraction()
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val duration = currentDuration
                        if (duration > 0 && size.width > 0) {
                            val fraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            val ms = (duration * fraction).toLong()
                            lastDraggedMs = ms
                            currentOnDragPosition(ms)
                            currentOnInteraction()
                        }
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val duration = currentDuration
                        if (duration > 0 && size.width > 0) {
                            val fraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            val ms = (duration * fraction).toLong()
                            lastDraggedMs = ms
                            currentOnDragPosition(ms)
                            currentOnInteraction()
                        }
                    },
                    onDragEnd = {
                        lastDraggedMs?.let { currentOnSeekTo(it) }
                        lastDraggedMs = null
                        currentOnDragPosition(null)
                    },
                    onDragCancel = {
                        lastDraggedMs = null
                        currentOnDragPosition(null)
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val barCorner = RoundedCornerShape(4.dp)
        Box(Modifier.fillMaxWidth().height(barHeight).clip(barCorner).background(Color.White.copy(alpha = 0.25f)))
        if (played != null && buffered != null) {
            Box(Modifier.fillMaxWidth(buffered).height(barHeight).clip(barCorner).background(Color.White.copy(alpha = 0.45f)))
            Box(Modifier.fillMaxWidth(played).height(barHeight).clip(barCorner).background(AppColors.Accent))
            Box(
                Modifier
                    .offset(x = maxWidth * played - thumbSize / 2)
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(AppColors.Accent)
                    .then(
                        if (activeScrub || lastDraggedMs != null) {
                            Modifier.border(2.dp, Color.White, CircleShape)
                        } else {
                            Modifier
                        },
                    ),
            )
        }
    }
}

@Composable
private fun StatusOverlay(
    title: String,
    message: String,
    loading: Boolean,
    compact: Boolean = false,
    onBack: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (onBack != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .focusProperties { canFocus = false }
                    .clickable(interactionSource = null, indication = null, onClick = onBack),
            ) {
                Icon(
                    imageVector = LineIcons.Close,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (compact) 20.dp else 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    color = Color.White,
                    style = (if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall)
                        .copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(if (compact) 10.dp else 20.dp))
            }
            if (loading) {
                CircularProgressIndicator(
                    color = AppColors.Accent,
                    modifier = Modifier.size(if (compact) 28.dp else 40.dp),
                )
                Spacer(Modifier.height(if (compact) 10.dp else 16.dp))
            }
            Text(
                text = message,
                color = Color.White.copy(alpha = 0.8f),
                style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                maxLines = if (compact) 2 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 640.dp),
            )
            if (!loading) {
                Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
                Text(
                    localizedStringResource(StringsR.string.player_press_back_to_pick_another_source),
                    color = Color(0xFFB3B3B3),
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

